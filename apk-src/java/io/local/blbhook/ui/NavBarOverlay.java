package io.local.blbhook.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.os.SystemClock;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import io.local.blbhook.SigninService;
import io.local.blbhook.purify.HostIds;
import io.local.blbhook.purify.PurifyConfig;

/**
 * Compact, centered "liquid glass" floating capsule bottom navigation bar synced with the host
 * {@code MainActivity}. Zero live blur or idle animations: static layered specular drawables +
 * lightweight translation/stretch lens animation only on tab switch.
 */
public final class NavBarOverlay {
    public static final float CAPSULE_HEIGHT_DP = 60f;
    public static final float CAPSULE_H_PAD_DP = 10f;
    public static final float ITEM_WIDTH_DP = 60f;
    public static final float ITEM_GAP_DP = 8f;
    public static final float LENS_SIZE_DP = 40f;
    public static final float BOTTOM_OFFSET_DP = 10f;

    private static final int MAX_DEPTH = 24;
    private static final int MAX_NODES = 8000;
    private static final long THROTTLE_MS = 160L;
    private static final long LENS_ANIM_MS = 190L;

    private static final WeakHashMap<Activity, NavBarOverlay> INSTANCES =
            new WeakHashMap<Activity, NavBarOverlay>();

    private static final class SavedPadding {
        final int left;
        final int top;
        final int right;
        final int bottom;
        final boolean clipToPadding;

        SavedPadding(int left, int top, int right, int bottom, boolean clipToPadding) {
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.clipToPadding = clipToPadding;
        }
    }

    private static final class TabSlot {
        final NavBarSpec.TabItem item;
        final LinearLayout button;
        final TabIconView iconView;
        final TextView labelView;

        TabSlot(NavBarSpec.TabItem item, LinearLayout button,
                TabIconView iconView, TextView labelView) {
            this.item = item;
            this.button = button;
            this.iconView = iconView;
            this.labelView = labelView;
        }
    }

    private final WeakReference<Activity> activityRef;
    private final List<TabSlot> slots = new ArrayList<TabSlot>(4);
    private final WeakHashMap<View, SavedPadding> savedPaddings = new WeakHashMap<View, SavedPadding>();
    private final int[] tmpLocA = new int[2];
    private final int[] tmpLocB = new int[2];

    private FrameLayout capsuleView;
    private View lensView;
    private ValueAnimator lensAnimator;
    private ViewGroup anchorParent;
    private View.OnLayoutChangeListener parentLayoutListener;
    private String tabsSignature = "";
    private boolean lastNight;
    private HostTheme theme;
    private NavBarSpec.TabId selectedTab = NavBarSpec.TabId.SHELF;
    private int lastLensIndex = -1;
    private long lastSyncUptimeMs;

    private NavBarOverlay(Activity activity) {
        this.activityRef = new WeakReference<Activity>(activity);
    }

    public static void sync(Activity activity, View decor, PurifyConfig cfg) {
        if (activity == null || decor == null || cfg == null
                || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!NavBarSpec.shouldShowBeautifyBar(cfg)) {
            removeAndDetach(activity);
            return;
        }
        List<NavBarSpec.TabItem> tabs = NavBarSpec.visibleTabs(cfg);
        if (tabs.isEmpty()) {
            removeAndDetach(activity);
            return;
        }
        NavBarOverlay overlay = INSTANCES.get(activity);
        if (overlay == null) {
            overlay = new NavBarOverlay(activity);
            INSTANCES.put(activity, overlay);
        }
        overlay.attachOrUpdate(activity, decor, tabs);
    }

    public static void syncSelectionThrottled(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        NavBarOverlay overlay = INSTANCES.get(activity);
        if (overlay == null || overlay.capsuleView == null
                || !overlay.capsuleView.isAttachedToWindow()) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (now - overlay.lastSyncUptimeMs < THROTTLE_MS) {
            return;
        }
        overlay.lastSyncUptimeMs = now;
        syncOverlayFrame(activity, overlay);
    }

    public static void syncSelectionNow(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        NavBarOverlay overlay = INSTANCES.get(activity);
        if (overlay == null || overlay.capsuleView == null
                || !overlay.capsuleView.isAttachedToWindow()) {
            return;
        }
        overlay.lastSyncUptimeMs = SystemClock.uptimeMillis();
        syncOverlayFrame(activity, overlay);
    }

    private static void syncOverlayFrame(Activity activity, NavBarOverlay overlay) {
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor != null) {
            if (HostTheme.isNight(activity) != overlay.lastNight) {
                sync(activity, decor, PurifyConfig.shared());
                return;
            }
            overlay.refreshState(activity, decor);
        }
    }

    public static boolean isTouchInsideCapsule(Activity activity, float rawX, float rawY) {
        if (activity == null) {
            return false;
        }
        NavBarOverlay overlay = INSTANCES.get(activity);
        if (overlay == null || overlay.capsuleView == null
                || !overlay.capsuleView.isAttachedToWindow()
                || overlay.capsuleView.getVisibility() != View.VISIBLE) {
            return false;
        }
        overlay.capsuleView.getLocationOnScreen(overlay.tmpLocA);
        int left = overlay.tmpLocA[0];
        int top = overlay.tmpLocA[1];
        return rawX >= left && rawX < left + overlay.capsuleView.getWidth()
                && rawY >= top && rawY < top + overlay.capsuleView.getHeight();
    }

    public static NavBarSpec.TabId detectActiveTab(Activity activity, View decor,
                                                   NavBarSpec.TabId fallback) {
        if (activity == null || decor == null) {
            return fallback;
        }
        return detectHostSelectedTab(activity, decor, fallback);
    }

    public static void onActivityDestroyed(Activity activity) {
        if (activity != null) {
            removeAndDetach(activity);
        }
    }

    private static void removeAndDetach(Activity activity) {
        NavBarOverlay overlay = INSTANCES.remove(activity);
        if (overlay != null) {
            overlay.detach();
        }
    }

    private void attachOrUpdate(final Activity activity, View decor, List<NavBarSpec.TabItem> tabs) {
        ViewGroup targetParent = findAnchorParent(activity, decor);
        if (targetParent == null) {
            return;
        }
        HostTheme currentTheme = HostTheme.resolve(activity);
        String nextSig = signatureOf(tabs);
        boolean rebuild = capsuleView == null
                || anchorParent != targetParent
                || !nextSig.equals(tabsSignature)
                || currentTheme.night != lastNight;

        if (rebuild) {
            detachViewsOnly();
            this.theme = currentTheme;
            this.lastNight = currentTheme.night;
            this.tabsSignature = nextSig;
            this.anchorParent = targetParent;
            this.lastLensIndex = -1;
            buildCapsule(activity, decor, targetParent, tabs);
        }
        refreshState(activity, decor);
    }

    private void refreshState(Activity activity, View decor) {
        if (capsuleView == null || anchorParent == null) {
            return;
        }
        NavBarSpec.TabId resolved = detectHostSelectedTab(activity, decor, selectedTab);
        if (resolved != selectedTab) {
            selectedTab = resolved;
        }
        updateSlotSelectionUi(true);

        int bottomInset = computeUnconsumedBottomInset(decor, anchorParent);
        int marginBottom = bottomInset + theme.dp(BOTTOM_OFFSET_DP);
        int barHeight = theme.dp(CAPSULE_HEIGHT_DP);
        updateCapsuleBottomMargin(marginBottom);

        int desiredContentPad = marginBottom + barHeight + theme.dp(10);
        View flContent = HostIds.find(decor, activity, "flContentContainer");
        if (flContent != null) {
            applyContentBottomPadding(flContent, desiredContentPad);
        }
    }

    private void buildCapsule(final Activity activity, final View decor,
                              ViewGroup parent, List<NavBarSpec.TabItem> tabs) {
        int horizPad = theme.dp(CAPSULE_H_PAD_DP);
        int itemWidth = theme.dp(ITEM_WIDTH_DP);
        int itemGap = theme.dp(ITEM_GAP_DP);
        int lensSize = theme.dp(LENS_SIZE_DP);
        int barHeight = theme.dp(CAPSULE_HEIGHT_DP);
        final float radius = barHeight * 0.5f;
        int n = tabs.size();
        int capsuleWidth = horizPad * 2 + n * itemWidth + Math.max(0, n - 1) * itemGap;

        FrameLayout capsule = new FrameLayout(activity);
        capsule.setClickable(true);
        capsule.setElevation(theme.dp(8));
        capsule.setBackground(new LiquidGlassPillDrawable(theme.night, radius, Math.max(1f, theme.dp(1))));
        capsule.setClipToOutline(true);
        capsule.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });

        // Sliding circular "lens" layer behind the selected tab's icon
        View lens = new View(activity);
        lens.setBackground(new LiquidLensDrawable(theme.night, theme.brand, theme.dp(1)));
        lens.setVisibility(View.GONE);
        FrameLayout.LayoutParams lensLp = new FrameLayout.LayoutParams(lensSize, lensSize);
        lensLp.gravity = Gravity.TOP | Gravity.START;
        lensLp.topMargin = theme.dp(4);
        capsule.addView(lens, lensLp);
        this.lensView = lens;

        LinearLayout itemsRow = new LinearLayout(activity);
        itemsRow.setOrientation(LinearLayout.HORIZONTAL);
        itemsRow.setGravity(Gravity.CENTER_VERTICAL);
        itemsRow.setPadding(horizPad, 0, horizPad, 0);

        slots.clear();
        for (int i = 0; i < n; i++) {
            final NavBarSpec.TabItem item = tabs.get(i);
            TabSlot slot = buildTabSlot(activity, item);
            slot.button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onTabClicked(item);
                }
            });
            if (item.id == NavBarSpec.TabId.MINE) {
                slot.button.setLongClickable(true);
                slot.button.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        Activity host = activityRef.get();
                        if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                            SettingsSheet.show(host, SigninService.get());
                        }
                        return true;
                    }
                });
            }
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(itemWidth, barHeight);
            if (i > 0) {
                itemLp.leftMargin = itemGap;
            }
            itemsRow.addView(slot.button, itemLp);
            slots.add(slot);
        }

        capsule.addView(itemsRow, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        int initialBottom = computeUnconsumedBottomInset(decor, parent) + theme.dp(BOTTOM_OFFSET_DP);
        ViewGroup.MarginLayoutParams lp;
        if (parent instanceof RelativeLayout) {
            RelativeLayout.LayoutParams rlp = new RelativeLayout.LayoutParams(capsuleWidth, barHeight);
            rlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            rlp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            lp = rlp;
        } else {
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    capsuleWidth, barHeight, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp = flp;
        }
        lp.bottomMargin = initialBottom;

        parent.addView(capsule, lp);
        this.capsuleView = capsule;

        parentLayoutListener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                Activity host = activityRef.get();
                if (host != null && !host.isFinishing() && !host.isDestroyed() && capsuleView != null) {
                    Window w = host.getWindow();
                    View d = w != null ? w.getDecorView() : null;
                    if (d != null) {
                        refreshState(host, d);
                    }
                }
            }
        };
        parent.addOnLayoutChangeListener(parentLayoutListener);
    }

    private TabSlot buildTabSlot(Context ctx, NavBarSpec.TabItem item) {
        LinearLayout btn = new LinearLayout(ctx);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER_HORIZONTAL);
        btn.setClickable(true);
        btn.setContentDescription(item.title);
        btn.setPadding(theme.dp(2), theme.dp(9), theme.dp(2), theme.dp(4));

        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(Color.WHITE);
        rippleMask.setCornerRadius(theme.dp(24));
        int rippleColor = (theme.brand & 0x00FFFFFF) | 0x1E000000;
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), null, rippleMask));

        TabIconView iconView = new TabIconView(ctx, item.id, theme.dp(19.5f));
        btn.addView(iconView, new LinearLayout.LayoutParams(theme.dp(32), theme.dp(30)));

        TextView label = new TextView(ctx);
        label.setText(item.title);
        label.setIncludeFontPadding(false);
        label.setMaxLines(1);
        label.setSingleLine(true);
        label.setEllipsize(null);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = theme.dp(2);
        btn.addView(label, labelLp);

        return new TabSlot(item, btn, iconView, label);
    }

    private void onTabClicked(NavBarSpec.TabItem item) {
        final Activity host = activityRef.get();
        if (host == null || host.isFinishing() || host.isDestroyed()) {
            return;
        }
        Window window = host.getWindow();
        final View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return;
        }
        selectedTab = item.id;
        updateSlotSelectionUi(true);
        View target = HostIds.find(decor, host, item.containerIdName);
        if (target != null) {
            try {
                target.performClick();
            } catch (RuntimeException ignored) {
            }
        }
        if (capsuleView != null) {
            capsuleView.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!host.isFinishing() && !host.isDestroyed()) {
                        refreshState(host, decor);
                    }
                }
            }, 48L);
        }
    }

    private void updateSlotSelectionUi(boolean allowAnimate) {
        int idleColor = theme.night ? 0xFFC4C5CC : 0xFF3E3E44;
        int selectedIndex = -1;
        for (int i = 0; i < slots.size(); i++) {
            TabSlot slot = slots.get(i);
            boolean active = slot.item.id == selectedTab;
            if (active) {
                selectedIndex = i;
            }
            slot.iconView.updateStyle(active, theme.brand, idleColor);
            slot.labelView.setTextColor(active ? theme.brand : idleColor);
            slot.labelView.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            slot.button.setSelected(active);
        }
        updateLensPosition(selectedIndex, allowAnimate);
    }

    private void updateLensPosition(int nextIndex, boolean allowAnimate) {
        if (lensView == null) {
            return;
        }
        if (nextIndex < 0) {
            cancelLensAnimator();
            lensView.setVisibility(View.GONE);
            lastLensIndex = -1;
            return;
        }
        final float targetX = lensTargetX(nextIndex);
        if (lensView.getVisibility() != View.VISIBLE) {
            lensView.setVisibility(View.VISIBLE);
        }
        if (!allowAnimate || lastLensIndex < 0 || lastLensIndex == nextIndex) {
            cancelLensAnimator();
            lensView.setTranslationX(targetX);
            lensView.setScaleX(1f);
            lensView.setScaleY(1f);
            lastLensIndex = nextIndex;
            return;
        }

        lastLensIndex = nextIndex;
        cancelLensAnimator();
        final float startX = lensView.getTranslationX();
        if (Math.abs(targetX - startX) < 1f) {
            lensView.setTranslationX(targetX);
            lensView.setScaleX(1f);
            lensView.setScaleY(1f);
            return;
        }

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(LENS_ANIM_MS);
        anim.setInterpolator(new DecelerateInterpolator(1.6f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                if (lensView == null) {
                    return;
                }
                float t = ((Float) va.getAnimatedValue()).floatValue();
                lensView.setTranslationX(startX + (targetX - startX) * t);
                float bulge = (float) Math.sin(Math.PI * t);
                lensView.setScaleX(1f + 0.25f * bulge);
                lensView.setScaleY(1f - 0.06f * bulge);
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (lensView != null) {
                    lensView.setTranslationX(targetX);
                    lensView.setScaleX(1f);
                    lensView.setScaleY(1f);
                }
                if (lensAnimator == animation) {
                    lensAnimator = null;
                }
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                if (lensView != null) {
                    lensView.setScaleX(1f);
                    lensView.setScaleY(1f);
                }
                if (lensAnimator == animation) {
                    lensAnimator = null;
                }
            }
        });
        lensAnimator = anim;
        anim.start();
    }

    private float lensTargetX(int index) {
        int horizPad = theme.dp(CAPSULE_H_PAD_DP);
        int itemWidth = theme.dp(ITEM_WIDTH_DP);
        int itemGap = theme.dp(ITEM_GAP_DP);
        int lensSize = theme.dp(LENS_SIZE_DP);
        return horizPad + index * (itemWidth + itemGap) + (itemWidth - lensSize) * 0.5f;
    }

    private void cancelLensAnimator() {
        if (lensAnimator != null) {
            ValueAnimator running = lensAnimator;
            lensAnimator = null;
            running.cancel();
        }
    }

    private void updateCapsuleBottomMargin(int marginBottom) {
        if (capsuleView == null) {
            return;
        }
        ViewGroup.LayoutParams rawLp = capsuleView.getLayoutParams();
        if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            if (mlp.bottomMargin != marginBottom) {
                mlp.bottomMargin = marginBottom;
                capsuleView.setLayoutParams(mlp);
            }
        }
    }

    private void applyContentBottomPadding(View flContent, int desiredBottomPad) {
        int flWidth = flContent.getWidth();
        int[] count = new int[] {0};
        walkScrollables(flContent, flWidth, desiredBottomPad, 0, count);
    }

    private void walkScrollables(View view, int flWidth, int desiredBottomPad,
                                 int depth, int[] visited) {
        if (view == null || depth > MAX_DEPTH || visited[0] >= MAX_NODES) {
            return;
        }
        visited[0]++;
        if (view.getVisibility() == View.GONE) {
            return;
        }
        if (isVerticalScrollContainer(view, flWidth)) {
            SavedPadding saved = savedPaddings.get(view);
            if (saved == null) {
                boolean clip = true;
                if (view instanceof ViewGroup) {
                    clip = ((ViewGroup) view).getClipToPadding();
                }
                saved = new SavedPadding(
                        view.getPaddingLeft(), view.getPaddingTop(),
                        view.getPaddingRight(), view.getPaddingBottom(), clip);
                savedPaddings.put(view, saved);
            }
            int nextBottom = Math.max(saved.bottom, desiredBottomPad);
            if (view instanceof ViewGroup && ((ViewGroup) view).getClipToPadding()) {
                ((ViewGroup) view).setClipToPadding(false);
            }
            if (view.getPaddingBottom() != nextBottom) {
                view.setPadding(saved.left, saved.top, saved.right, nextBottom);
            }
            return;
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            int n = g.getChildCount();
            for (int i = 0; i < n && visited[0] < MAX_NODES; i++) {
                walkScrollables(g.getChildAt(i), flWidth, desiredBottomPad, depth + 1, visited);
            }
        }
    }

    private static boolean isVerticalScrollContainer(View v, int flWidth) {
        if (v instanceof ScrollView || v instanceof AbsListView) {
            return true;
        }
        String cls = v.getClass().getName();
        if (cls.contains("NestedScrollView")) {
            return true;
        }
        if (cls.contains("RecyclerView")) {
            if (flWidth > 0 && v.getWidth() > 0 && v.getWidth() < (flWidth * 6) / 10) {
                return false;
            }
            try {
                Method getLm = v.getClass().getMethod("getLayoutManager");
                Object lm = getLm.invoke(v);
                if (lm != null) {
                    Method canVert = lm.getClass().getMethod("canScrollVertically");
                    Object res = canVert.invoke(lm);
                    if (res instanceof Boolean) {
                        return ((Boolean) res).booleanValue();
                    }
                }
            } catch (Throwable ignored) {
            }
            return v.canScrollVertically(1) || v.canScrollVertically(-1)
                    || (v.getHeight() > 0 && v.getHeight() >= v.getWidth());
        }
        return false;
    }

    private void restoreAllPaddings() {
        for (Map.Entry<View, SavedPadding> entry : savedPaddings.entrySet()) {
            View v = entry.getKey();
            SavedPadding sp = entry.getValue();
            if (v == null || sp == null) {
                continue;
            }
            if (v.getPaddingBottom() != sp.bottom
                    || v.getPaddingTop() != sp.top
                    || v.getPaddingLeft() != sp.left
                    || v.getPaddingRight() != sp.right) {
                v.setPadding(sp.left, sp.top, sp.right, sp.bottom);
            }
            if (v instanceof ViewGroup && ((ViewGroup) v).getClipToPadding() != sp.clipToPadding) {
                ((ViewGroup) v).setClipToPadding(sp.clipToPadding);
            }
        }
        savedPaddings.clear();
    }

    private void detach() {
        detachViewsOnly();
        restoreAllPaddings();
    }

    private void detachViewsOnly() {
        cancelLensAnimator();
        if (anchorParent != null && parentLayoutListener != null) {
            anchorParent.removeOnLayoutChangeListener(parentLayoutListener);
        }
        parentLayoutListener = null;
        if (capsuleView != null) {
            for (int i = 0; i < slots.size(); i++) {
                slots.get(i).button.setOnClickListener(null);
                slots.get(i).button.setOnLongClickListener(null);
            }
            ViewParent p = capsuleView.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).removeView(capsuleView);
            }
        }
        capsuleView = null;
        lensView = null;
        anchorParent = null;
        slots.clear();
        lastLensIndex = -1;
    }

    private ViewGroup findAnchorParent(Activity activity, View decor) {
        View tabBar = HostIds.find(decor, activity, "main_tab_layout");
        if (tabBar == null) {
            tabBar = HostIds.find(decor, activity, "diy_main_tab_layout");
        }
        if (tabBar != null) {
            ViewParent p = tabBar.getParent();
            if (p instanceof RelativeLayout || p instanceof FrameLayout) {
                return (ViewGroup) p;
            }
        }
        View content = activity.findViewById(android.R.id.content);
        if (content instanceof ViewGroup) {
            return (ViewGroup) content;
        }
        return decor instanceof ViewGroup ? (ViewGroup) decor : null;
    }

    @SuppressWarnings("deprecation")
    private int computeUnconsumedBottomInset(View decor, ViewGroup parent) {
        if (decor == null || parent == null) {
            return 0;
        }
        WindowInsets wi = decor.getRootWindowInsets();
        if (wi == null) {
            return 0;
        }
        int sysNavBottom;
        if (Build.VERSION.SDK_INT >= 30) {
            Insets nav = wi.getInsets(WindowInsets.Type.navigationBars());
            sysNavBottom = nav.bottom;
        } else {
            sysNavBottom = wi.getSystemWindowInsetBottom();
        }
        if (sysNavBottom <= 0) {
            return 0;
        }
        if (decor.getHeight() <= 0 || parent.getHeight() <= 0) {
            return Math.max(0, sysNavBottom - parent.getPaddingBottom());
        }
        decor.getLocationInWindow(tmpLocA);
        parent.getLocationInWindow(tmpLocB);
        int decorBottom = tmpLocA[1] + decor.getHeight();
        int parentBottom = tmpLocB[1] + parent.getHeight();
        int overlap = parentBottom - (decorBottom - sysNavBottom);
        if (overlap <= 0) {
            return 0;
        }
        return Math.max(0, Math.min(sysNavBottom, overlap) - parent.getPaddingBottom());
    }

    private static NavBarSpec.TabId detectHostSelectedTab(Activity activity, View decor,
                                                          NavBarSpec.TabId fallback) {
        View fl = HostIds.find(decor, activity, "flContentContainer");
        View contentScope = fl != null ? fl : decor;

        boolean shelfShown = isShownAny(contentScope, activity, "shelf_title_view", "sheetListView");
        boolean libraryShown = isShownAny(contentScope, activity, "rlt_top_layout_wrap", "vp_content");
        boolean communityShown = isShownAny(contentScope, activity, "dynamics_write", "pager_tabstrip");
        boolean mineShown = isShownAny(contentScope, activity, "my_setting_layout", "day_night_layout");

        boolean c1Sel = isSelectedId(decor, activity, "main_tab_container1");
        boolean c2Sel = isSelectedId(decor, activity, "main_tab_container2");
        boolean c3Sel = isSelectedId(decor, activity, "main_tab_container3");
        boolean c5Sel = isSelectedId(decor, activity, "main_tab_container5")
                || isShownAny(decor, activity, "diy_mine_selected_frame");

        int color1 = labelColor(decor, activity, "main_tab_tv1");
        int color2 = labelColor(decor, activity, "main_tab_tv2");
        int color3 = labelColor(decor, activity, "main_tab_tv3");
        int color5 = labelColor(decor, activity, "main_tab_tv5");

        return NavBarSpec.resolveSelectedTab(
                shelfShown, libraryShown, communityShown, mineShown,
                c1Sel, c2Sel, c3Sel, c5Sel,
                color1, color2, color3, color5,
                fallback);
    }

    private static boolean isShownAny(View root, Context ctx, String... idNames) {
        for (int i = 0; i < idNames.length; i++) {
            View v = HostIds.find(root, ctx, idNames[i]);
            if (v != null && v.isShown()) {
                return true;
            }
        }
        return false;
    }

    private static boolean isSelectedId(View root, Context ctx, String idName) {
        View v = HostIds.find(root, ctx, idName);
        return v != null && v.isSelected();
    }

    private static int labelColor(View root, Context ctx, String idName) {
        View v = HostIds.find(root, ctx, idName);
        if (v instanceof TextView) {
            return ((TextView) v).getCurrentTextColor();
        }
        return 0;
    }

    private static String signatureOf(List<NavBarSpec.TabItem> tabs) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < tabs.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            sb.append(tabs.get(i).id.name());
        }
        return sb.toString();
    }

    /**
     * Static layered "liquid glass" pill drawable: ~60-65% translucent vertical gradient tint,
     * glass border rim, and a 1dp top inner specular highlight fading cleanly to the sides.
     */
    private static final class LiquidGlassPillDrawable extends Drawable {
        private final boolean night;
        private final float radius;
        private final float strokePx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF fillRect = new RectF();
        private final RectF rimRect = new RectF();
        private final RectF sheenRect = new RectF();

        LiquidGlassPillDrawable(boolean night, float radius, float strokePx) {
            this.night = night;
            this.radius = radius;
            this.strokePx = strokePx;
            fillPaint.setStyle(Paint.Style.FILL);
            rimPaint.setStyle(Paint.Style.STROKE);
            rimPaint.setStrokeWidth(strokePx);
            sheenPaint.setStyle(Paint.Style.STROKE);
            sheenPaint.setStrokeWidth(strokePx);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            float w = bounds.width();
            float h = bounds.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            fillRect.set(0f, 0f, w, h);
            float half = strokePx * 0.5f;
            rimRect.set(half, half, w - half, h - half);
            float inset = strokePx * 1.5f;
            sheenRect.set(inset, inset, w - inset, h - inset);

            fillPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    night ? 0xDC26272E : 0xDBFFFFFF,
                    night ? 0xCC16171C : 0xCCF0F2F7,
                    Shader.TileMode.CLAMP));

            rimPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    night ? 0x4CFFFFFF : 0x9EFFFFFF,
                    night ? 0x1C000000 : 0x34000000,
                    Shader.TileMode.CLAMP));

            int peak = night ? 0x54FFFFFF : 0x85FFFFFF;
            sheenPaint.setShader(new LinearGradient(
                    0f, 0f, w, 0f,
                    new int[] {0x00FFFFFF, peak, 0x00FFFFFF},
                    new float[] {0.06f, 0.50f, 0.94f},
                    Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            float w = fillRect.width();
            float h = fillRect.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            canvas.drawRoundRect(fillRect, radius, radius, fillPaint);
            canvas.drawRoundRect(rimRect, Math.max(1f, radius - strokePx * 0.5f),
                    Math.max(1f, radius - strokePx * 0.5f), rimPaint);
            canvas.save();
            canvas.clipRect(0f, 0f, w, h * 0.42f);
            float innerR = Math.max(1f, radius - strokePx * 1.5f);
            canvas.drawRoundRect(sheenRect, innerR, innerR, sheenPaint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            fillPaint.setAlpha(alpha);
            rimPaint.setAlpha(alpha);
            sheenPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            fillPaint.setColorFilter(cf);
            rimPaint.setColorFilter(cf);
            sheenPaint.setColorFilter(cf);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Circular translucent glass lens drawable behind the selected tab icon: brighter top sheen,
     * subtle brand-tinted body, and a faint inner bottom shadow.
     */
    private static final class LiquidLensDrawable extends Drawable {
        private final boolean night;
        private final int brand;
        private final float strokePx;
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        LiquidLensDrawable(boolean night, int brand, float strokePx) {
            this.night = night;
            this.brand = brand;
            this.strokePx = strokePx;
            tintPaint.setStyle(Paint.Style.FILL);
            sheenPaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(strokePx);
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            float w = bounds.width();
            float h = bounds.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            int rgb = brand & 0x00FFFFFF;
            int topColor = rgb | ((night ? 0x48 : 0x30) << 24);
            int bottomColor = rgb | ((night ? 0x26 : 0x18) << 24);
            tintPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP));

            float cx = w * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            sheenPaint.setShader(new RadialGradient(
                    cx, h * 0.16f, r * 1.1f,
                    night ? 0x46FFFFFF : 0x78FFFFFF,
                    0x00FFFFFF,
                    Shader.TileMode.CLAMP));

            ringPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    night ? 0x54FFFFFF : 0x96FFFFFF,
                    night ? 0x2C000000 : 0x22000000,
                    Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            Rect b = getBounds();
            float w = b.width();
            float h = b.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            canvas.drawCircle(cx, cy, r, tintPaint);
            canvas.drawCircle(cx, cy, r, sheenPaint);
            canvas.drawCircle(cx, cy, Math.max(1f, r - strokePx * 0.5f), ringPaint);
        }

        @Override
        public void setAlpha(int alpha) {
            tintPaint.setAlpha(alpha);
            sheenPaint.setAlpha(alpha);
            ringPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            tintPaint.setColorFilter(cf);
            sheenPaint.setColorFilter(cf);
            ringPaint.setColorFilter(cf);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /** Crisp Path/Canvas vector icons drawn in a 24x24 viewBox with properly scaled stroke widths. */
    private static final class TabIconView extends View {
        private final NavBarSpec.TabId tabId;
        private final float iconPx;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();

        private boolean active;
        private int activeColor;
        private int idleColor;

        TabIconView(Context ctx, NavBarSpec.TabId tabId, float iconPx) {
            super(ctx);
            this.tabId = tabId;
            this.iconPx = iconPx;
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
        }

        void updateStyle(boolean active, int activeColor, int idleColor) {
            if (this.active == active && this.activeColor == activeColor && this.idleColor == idleColor) {
                return;
            }
            this.active = active;
            this.activeColor = activeColor;
            this.idleColor = idleColor;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            if (w <= 0f || h <= 0f) {
                return;
            }
            // Width is in 24x24 viewBox units because canvas scales by (iconPx / 24f).
            strokePaint.setColor(active ? activeColor : idleColor);
            strokePaint.setStrokeWidth(active ? 2.05f : 1.80f);

            float scale = iconPx / 24f;
            float ox = (w - iconPx) * 0.5f;
            float oy = (h - iconPx) * 0.5f;

            canvas.save();
            canvas.translate(ox, oy);
            canvas.scale(scale, scale);

            iconPath.reset();
            if (tabId == NavBarSpec.TabId.SHELF) {
                // Rounded book cover + spine + bookmark notch
                iconPath.addRoundRect(4.5f, 3f, 19.5f, 21f, 2.2f, 2.2f, Path.Direction.CW);
                iconPath.moveTo(8.3f, 3.2f);
                iconPath.lineTo(8.3f, 20.8f);
                iconPath.moveTo(12.5f, 3.2f);
                iconPath.lineTo(12.5f, 10.2f);
                iconPath.lineTo(14.5f, 8.6f);
                iconPath.lineTo(16.5f, 10.2f);
                iconPath.lineTo(16.5f, 3.2f);
                canvas.drawPath(iconPath, strokePaint);
            } else if (tabId == NavBarSpec.TabId.LIBRARY) {
                // Classic open two-page book + center spine + subtle page lines
                iconPath.moveTo(12f, 6.2f);
                iconPath.cubicTo(9.8f, 4.4f, 6.8f, 3.8f, 3.4f, 4.2f);
                iconPath.cubicTo(2.8f, 4.3f, 2.4f, 4.8f, 2.4f, 5.4f);
                iconPath.lineTo(2.4f, 18.2f);
                iconPath.cubicTo(2.4f, 18.9f, 3.0f, 19.5f, 3.7f, 19.5f);
                iconPath.cubicTo(7.1f, 19.4f, 9.8f, 20.1f, 12f, 21.4f);
                iconPath.cubicTo(14.2f, 20.1f, 16.9f, 19.4f, 20.3f, 19.5f);
                iconPath.cubicTo(21.0f, 19.5f, 21.6f, 18.9f, 21.6f, 18.2f);
                iconPath.lineTo(21.6f, 5.4f);
                iconPath.cubicTo(21.6f, 4.8f, 21.2f, 4.3f, 20.6f, 4.2f);
                iconPath.cubicTo(17.2f, 3.8f, 14.2f, 4.4f, 12f, 6.2f);
                iconPath.moveTo(12f, 6.2f);
                iconPath.lineTo(12f, 21.2f);
                iconPath.moveTo(5.4f, 9.8f);
                iconPath.lineTo(9.0f, 10.4f);
                iconPath.moveTo(5.4f, 13.8f);
                iconPath.lineTo(9.0f, 14.4f);
                iconPath.moveTo(15.0f, 10.4f);
                iconPath.lineTo(18.6f, 9.8f);
                iconPath.moveTo(15.0f, 14.4f);
                iconPath.lineTo(18.6f, 13.8f);
                canvas.drawPath(iconPath, strokePaint);
            } else if (tabId == NavBarSpec.TabId.COMMUNITY) {
                // Discover compass circle + diamond needle
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint);
                iconPath.moveTo(15.5f, 8.5f);
                iconPath.lineTo(13.4f, 13.4f);
                iconPath.lineTo(8.5f, 15.5f);
                iconPath.lineTo(10.6f, 10.6f);
                iconPath.close();
                canvas.drawPath(iconPath, strokePaint);
            } else {
                // Profile head circle + smooth shoulder arc
                canvas.drawCircle(12f, 8.0f, 3.6f, strokePaint);
                iconPath.moveTo(4.6f, 20.0f);
                iconPath.cubicTo(4.8f, 15.8f, 8.0f, 13.8f, 12f, 13.8f);
                iconPath.cubicTo(16.0f, 13.8f, 19.2f, 15.8f, 19.4f, 20.0f);
                canvas.drawPath(iconPath, strokePaint);
            }
            canvas.restore();
        }
    }
}
