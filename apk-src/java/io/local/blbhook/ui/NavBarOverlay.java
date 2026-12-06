package io.local.blbhook.ui;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Insets;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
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
 * Floating translucent capsule bottom navigation bar synced with the host {@code MainActivity}.
 * Shown only when {@code nav_beautify} is active; detaching restores all host paddings cleanly.
 */
public final class NavBarOverlay {
    private static final int MAX_DEPTH = 24;
    private static final int MAX_NODES = 8000;
    private static final long THROTTLE_MS = 160L;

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

    private LinearLayout capsuleView;
    private ViewGroup anchorParent;
    private View.OnLayoutChangeListener parentLayoutListener;
    private String tabsSignature = "";
    private boolean lastNight;
    private HostTheme theme;
    private NavBarSpec.TabId selectedTab = NavBarSpec.TabId.SHELF;
    private long lastSyncUptimeMs;
    private int lastAppliedBottomPad;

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
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor != null) {
            overlay.refreshState(activity, decor);
        }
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
        updateSlotSelectionUi();

        int bottomInset = computeUnconsumedBottomInset(decor, anchorParent);
        int marginBottom = bottomInset + theme.dp(10);
        int barHeight = theme.dp(62);
        updateCapsuleBottomMargin(marginBottom);

        int desiredContentPad = marginBottom + barHeight + theme.dp(8);
        View flContent = HostIds.find(decor, activity, "flContentContainer");
        if (flContent != null) {
            applyContentBottomPadding(flContent, desiredContentPad);
        }
        if (SettingsSheet.isShowing(activity)) {
            View content = activity.findViewById(android.R.id.content);
            if (content == anchorParent) {
                // Keep full-screen settings panel above capsule when fallback parent is used
                capsuleView.setElevation(theme.dp(10));
            }
        }
    }

    private void buildCapsule(final Activity activity, final View decor,
                              ViewGroup parent, List<NavBarSpec.TabItem> tabs) {
        int horizMargin = theme.dp(12);
        int barHeight = theme.dp(62);
        final float radius = theme.dp(31);

        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(theme.dp(8), 0, theme.dp(8), 0);
        bar.setClickable(true);
        bar.setElevation(theme.dp(10));

        GradientDrawable bg = new GradientDrawable();
        bg.setColor(theme.night ? 0xE8242426 : 0xEEFFFFFF);
        bg.setCornerRadius(radius);
        bg.setStroke(Math.max(1, theme.dp(0.8f)), theme.night ? 0x2AFFFFFF : 0x1E000000);
        bar.setBackground(bg);
        bar.setClipToOutline(true);
        bar.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });

        slots.clear();
        for (int i = 0; i < tabs.size(); i++) {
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
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(
                    0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
            bar.addView(slot.button, itemLp);
            slots.add(slot);
        }

        int screenWidth = activity.getResources().getDisplayMetrics().widthPixels;
        int maxCapsuleWidth = theme.dp(460);
        int widthParam = (screenWidth - 2 * horizMargin > maxCapsuleWidth)
                ? maxCapsuleWidth : ViewGroup.LayoutParams.MATCH_PARENT;
        int initialBottom = computeUnconsumedBottomInset(decor, parent) + theme.dp(10);

        ViewGroup.MarginLayoutParams lp;
        if (parent instanceof RelativeLayout) {
            RelativeLayout.LayoutParams rlp = new RelativeLayout.LayoutParams(widthParam, barHeight);
            rlp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            rlp.addRule(RelativeLayout.CENTER_HORIZONTAL);
            lp = rlp;
        } else {
            FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(
                    widthParam, barHeight, Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp = flp;
        }
        lp.leftMargin = horizMargin;
        lp.rightMargin = horizMargin;
        lp.bottomMargin = initialBottom;

        parent.addView(bar, lp);
        this.capsuleView = bar;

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
        btn.setGravity(Gravity.CENTER);
        btn.setClickable(true);
        btn.setContentDescription(item.title);
        btn.setPadding(theme.dp(2), theme.dp(4), theme.dp(2), theme.dp(3));

        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(Color.WHITE);
        rippleMask.setCornerRadius(theme.dp(24));
        int rippleColor = (theme.brand & 0x00FFFFFF) | 0x20000000;
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), null, rippleMask));

        TabIconView iconView = new TabIconView(ctx, item.id, theme.dp(19));
        btn.addView(iconView, new LinearLayout.LayoutParams(theme.dp(36), theme.dp(31)));

        TextView label = new TextView(ctx);
        label.setText(item.title);
        label.setSingleLine(true);
        label.setGravity(Gravity.CENTER);
        label.setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        labelLp.topMargin = theme.dp(1);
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
        updateSlotSelectionUi();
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

    private void updateSlotSelectionUi() {
        int idleColor = theme.night ? 0xFFA6A6AC : 0xFF6B6B72;
        int washColor = (theme.brand & 0x00FFFFFF) | ((theme.night ? 0x38 : 0x20) << 24);
        for (int i = 0; i < slots.size(); i++) {
            TabSlot slot = slots.get(i);
            boolean active = slot.item.id == selectedTab;
            slot.iconView.updateStyle(active, theme.brand, idleColor, washColor);
            slot.labelView.setTextColor(active ? theme.brand : idleColor);
            slot.labelView.setTypeface(active ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            slot.button.setSelected(active);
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
        lastAppliedBottomPad = desiredBottomPad;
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
        lastAppliedBottomPad = 0;
    }

    private void detach() {
        detachViewsOnly();
        restoreAllPaddings();
    }

    private void detachViewsOnly() {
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
        anchorParent = null;
        slots.clear();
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

    /** Vector icon drawn cleanly with {@link Path} and {@link Canvas} inside a translucent pill. */
    private static final class TabIconView extends View {
        private final NavBarSpec.TabId tabId;
        private final float iconPx;
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path iconPath = new Path();

        private boolean active;
        private int activeColor;
        private int idleColor;
        private int washColor;

        TabIconView(Context ctx, NavBarSpec.TabId tabId, int iconPx) {
            super(ctx);
            this.tabId = tabId;
            this.iconPx = iconPx;
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
            strokePaint.setStrokeWidth(Math.max(2.2f, iconPx / 10.5f));
            fillPaint.setStyle(Paint.Style.FILL);
        }

        void updateStyle(boolean active, int activeColor, int idleColor, int washColor) {
            if (this.active == active && this.activeColor == activeColor
                    && this.idleColor == idleColor && this.washColor == washColor) {
                return;
            }
            this.active = active;
            this.activeColor = activeColor;
            this.idleColor = idleColor;
            this.washColor = washColor;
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
            if (active) {
                fillPaint.setColor(washColor);
                float radius = Math.min(w, h) * 0.48f;
                canvas.drawCircle(w * 0.5f, h * 0.5f, radius, fillPaint);
            }

            int tint = active ? activeColor : idleColor;
            strokePaint.setColor(tint);
            strokePaint.setStrokeWidth(active ? Math.max(2.4f, iconPx / 9.8f) : Math.max(2.1f, iconPx / 10.8f));

            float scale = iconPx / 24f;
            float ox = (w - iconPx) * 0.5f;
            float oy = (h - iconPx) * 0.5f;

            canvas.save();
            canvas.translate(ox, oy);
            canvas.scale(scale, scale);

            iconPath.reset();
            if (tabId == NavBarSpec.TabId.SHELF) {
                // Rounded book cover + spine + top bookmark notch
                iconPath.addRoundRect(4.5f, 3f, 19.5f, 21f, 2.2f, 2.2f, Path.Direction.CW);
                iconPath.moveTo(8.2f, 3.2f);
                iconPath.lineTo(8.2f, 20.8f);
                iconPath.moveTo(12.5f, 3.2f);
                iconPath.lineTo(12.5f, 10.2f);
                iconPath.lineTo(14.5f, 8.6f);
                iconPath.lineTo(16.5f, 10.2f);
                iconPath.lineTo(16.5f, 3.2f);
                canvas.drawPath(iconPath, strokePaint);
            } else if (tabId == NavBarSpec.TabId.LIBRARY) {
                // Open book with two curved pages + spine + subtle lines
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
                iconPath.moveTo(5.4f, 9.6f);
                iconPath.lineTo(9.0f, 10.3f);
                iconPath.moveTo(5.4f, 13.6f);
                iconPath.lineTo(9.0f, 14.3f);
                iconPath.moveTo(15.0f, 10.3f);
                iconPath.lineTo(18.6f, 9.6f);
                iconPath.moveTo(15.0f, 14.3f);
                iconPath.lineTo(18.6f, 13.6f);
                canvas.drawPath(iconPath, strokePaint);
            } else if (tabId == NavBarSpec.TabId.COMMUNITY) {
                // Discover / Community compass
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint);
                iconPath.moveTo(15.5f, 8.5f);
                iconPath.lineTo(13.4f, 13.4f);
                iconPath.lineTo(8.5f, 15.5f);
                iconPath.lineTo(10.6f, 10.6f);
                iconPath.close();
                canvas.drawPath(iconPath, strokePaint);
            } else {
                // Profile head + smooth shoulders arc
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
