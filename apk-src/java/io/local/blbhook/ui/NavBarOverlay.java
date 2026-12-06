package io.local.blbhook.ui;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.ColorMatrix;
import android.graphics.ColorMatrixColorFilter;
import android.graphics.HardwareRenderer;
import android.graphics.Insets;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.RadialGradient;
import android.graphics.RecordingCanvas;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.media.Image;
import android.media.ImageReader;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextPaint;
import android.util.Log;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewOutlineProvider;
import android.view.ViewParent;
import android.view.Window;
import android.view.WindowInsets;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.widget.AbsListView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.RelativeLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.WeakHashMap;

import io.local.blbhook.SigninService;
import io.local.blbhook.purify.HostIds;
import io.local.blbhook.purify.PurifyConfig;
import io.local.blbhook.purify.TabTransition;

/**
 * Compact, centered "liquid glass" floating capsule bottom navigation bar synced with the host
 * {@code MainActivity}. Captures the live underlying page into an offscreen GPU buffer (excluded
 * self-view to avoid feedback), blurs via cheap 2-pass bilinear downscale/upscale, applies a
 * vivid ColorMatrix + refraction lensing (1.08x pill, 1.22x droplet), asymmetric rim lighting,
 * lens-tracking specular streak with scroll parallax, and strictly stays idle (0 captures/animators)
 * when content is stationary. Falls back cleanly to static translucent gradients if capture fails
 * or exceeds the 6 ms latency budget.
 */
public final class NavBarOverlay {
    private static final String TAG = "BLBHook";

    public static final float CAPSULE_HEIGHT_DP = 62f;
    public static final float CAPSULE_H_PAD_DP = 10f;
    public static final float ITEM_WIDTH_DP = 60f;
    public static final float ITEM_HEIGHT_DP = 56f;
    public static final float ITEM_GAP_DP = 8f;
    public static final float LENS_SIZE_DP = 40f;
    public static final float BOTTOM_OFFSET_DP = 10f;

    // Icon / label geometry. Icons are drawn a little larger and bolder than the host's own
    // tab icons so they stay readable on top of the refracted glass; every label shares one
    // text size and one typeface so the four labels sit on the same baseline in every state.
    private static final float ICON_BOX_DP = 28f;
    private static final float ICON_SIZE_DP = 26f;
    private static final float ICON_STROKE_IDLE = 2.05f;
    private static final float ICON_STROKE_ACTIVE = 2.40f;
    private static final float ICON_DUOTONE_ALPHA = 0x38;
    private static final float LABEL_HEIGHT_DP = 18f;
    private static final float LABEL_TEXT_SP = 11f;
    private static final float LABEL_MIN_SP = 9.5f;
    private static final long SELECT_FADE_MS = 200L;
    private static final long LENS_FADE_IN_MS = 160L;

    private static final int MAX_DEPTH = 24;
    private static final int MAX_NODES = 8000;
    private static final long THROTTLE_MS = 140L; // ~7.1 Hz max while scrolling (6-8 Hz window)
    private static final long SCROLL_SETTLE_DELAY_MS = 150L;
    private static final long LENS_ANIM_MS = 220L;
    private static final float MAX_CAPTURE_COST_MS = 6.0f;
    private static final int BLUR_DIVISOR = 14;

    // Cold-start resilience: retry instead of dropping the capture, and never show a flat
    // fallback pill before the first real backdrop is ready.
    private static final long CAPTURE_RETRY_DELAY_MS = 32L;
    private static final int MAX_CAPTURE_RETRIES = 45; // ~1.4 s of retries per dirty event
    private static final int MAX_TRANSIENT_CAPTURE_FAILURES = 6;
    private static final long REVEAL_FAILSAFE_MS = 400L;
    private static final long CAPSULE_FADE_IN_MS = 140L;
    private static final long[] STARTUP_SETTLE_DELAYS_MS =
            {60L, 140L, 260L, 420L, 620L, 900L, 1300L, 1800L};

    private static final WeakHashMap<Activity, NavBarOverlay> INSTANCES =
            new WeakHashMap<Activity, NavBarOverlay>();

    private static boolean loggedActivePath;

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
        boolean active;
        /** 0 = idle, 1 = selected; drives the icon duotone and the label colour cross-fade. */
        float selectProgress;
        ValueAnimator selectAnimator;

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
    private LiquidGlassPillDrawable pillDrawable;
    private View lensView;
    private LiquidLensDrawable lensDrawable;
    private ValueAnimator lensAnimator;
    private ValueAnimator lensAlphaAnimator;
    private ViewGroup anchorParent;
    private View.OnLayoutChangeListener parentLayoutListener;
    private String tabsSignature = "";
    private boolean lastNight;
    private HostTheme theme;
    private NavBarSpec.TabId selectedTab = NavBarSpec.TabId.SHELF;
    private int lastLensIndex = -1;
    private float lensTopPx;
    private long lastSyncUptimeMs;

    // Live backdrop capture & throttling state
    private BackdropCapturer capturer;
    private boolean backdropDisabled;
    private boolean backdropDirty = true;
    private boolean capturePosted;
    private long lastCaptureUptimeMs;
    private long minScrollCaptureIntervalMs = THROTTLE_MS;
    private int lastCapWinX = Integer.MIN_VALUE;
    private int lastCapWinY = Integer.MIN_VALUE;
    private int lastCapW;
    private int lastCapH;

    // Cold-start retry / reveal state
    private int captureRetryCount;
    private int transientCaptureFailures;
    private boolean retryPosted;
    private Runnable pendingRetryRunnable;
    private boolean startupSettleScheduled;
    private boolean capsuleRevealed;
    private Runnable revealFailsafeRunnable;

    // Lightweight idle vs scroll signature (no idle overhead when list is stationary)
    private WeakReference<View> trackedScrollerRef = new WeakReference<View>(null);
    private int lastFirstChildIdHash;
    private int lastFirstChildTop;
    private int lastScrollerChildCount;
    private int lastScrollerScrollY;
    private int accumulatedParallaxPx;
    private Runnable pendingCaptureRunnable;
    private Runnable pendingSettleRunnable;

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
        if (now - overlay.lastSyncUptimeMs < overlay.minScrollCaptureIntervalMs) {
            return;
        }
        overlay.lastSyncUptimeMs = now;
        syncOverlayFrame(activity, overlay, true);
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
        overlay.backdropDirty = true;
        syncOverlayFrame(activity, overlay, false);
    }

    private static void syncOverlayFrame(Activity activity, NavBarOverlay overlay, boolean throttledTick) {
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor != null) {
            if (HostTheme.isNight(activity) != overlay.lastNight) {
                sync(activity, decor, PurifyConfig.shared());
                return;
            }
            overlay.refreshState(activity, decor, throttledTick);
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
            this.backdropDirty = true;
            buildCapsule(activity, decor, targetParent, tabs);
        }
        refreshState(activity, decor, false);
    }

    private void refreshState(Activity activity, View decor, boolean throttledTick) {
        if (capsuleView == null || anchorParent == null) {
            return;
        }
        NavBarSpec.TabId resolved = detectHostSelectedTab(activity, decor, selectedTab);
        boolean tabChanged = resolved != selectedTab;
        if (tabChanged) {
            selectedTab = resolved;
            backdropDirty = true;
            trackedScrollerRef = new WeakReference<View>(null);
            accumulatedParallaxPx = 0;
            if (pillDrawable != null) {
                pillDrawable.setScrollParallaxPx(0f);
            }
        }
        updateSlotSelectionUi(!throttledTick || tabChanged);

        int bottomInset = computeUnconsumedBottomInset(decor, anchorParent);
        int marginBottom = bottomInset + theme.dp(BOTTOM_OFFSET_DP);
        int barHeight = theme.dp(CAPSULE_HEIGHT_DP);
        boolean marginChanged = updateCapsuleBottomMargin(marginBottom);

        View flContent = HostIds.find(decor, activity, "flContentContainer");
        if (!throttledTick || tabChanged || marginChanged) {
            int desiredContentPad = marginBottom + barHeight + theme.dp(10);
            if (flContent != null) {
                applyContentBottomPadding(flContent, desiredContentPad);
            }
        }

        // Fast idle vs scroll detection
        boolean scrolled = checkAndTrackScrollOffset(flContent);
        if (scrolled) {
            backdropDirty = true;
            scheduleSettleCapture();
        }

        capsuleView.getLocationInWindow(tmpLocA);
        boolean rectMoved = tmpLocA[0] != lastCapWinX || tmpLocA[1] != lastCapWinY
                || capsuleView.getWidth() != lastCapW || capsuleView.getHeight() != lastCapH;
        if (rectMoved) {
            backdropDirty = true;
        }

        if ((backdropDirty || tabChanged || marginChanged) && !backdropDisabled) {
            scheduleBackdropCapture(false);
        }
    }

    private boolean checkAndTrackScrollOffset(View flContent) {
        if (flContent == null) {
            return false;
        }
        View scroller = trackedScrollerRef.get();
        if (scroller == null || !scroller.isAttachedToWindow() || !scroller.isShown()) {
            scroller = findPrimaryScrollable(flContent, flContent.getWidth());
            trackedScrollerRef = new WeakReference<View>(scroller);
            if (scroller == null) {
                return false;
            }
            recordScrollSignature(scroller);
            return false;
        }

        int childCount = scroller instanceof ViewGroup ? ((ViewGroup) scroller).getChildCount() : 0;
        View firstChild = childCount > 0 ? ((ViewGroup) scroller).getChildAt(0) : null;
        int childHash = firstChild != null ? System.identityHashCode(firstChild) : 0;
        int childTop = firstChild != null ? firstChild.getTop() : 0;
        int scrollY = scroller.getScrollY();

        if (childHash == lastFirstChildIdHash
                && childTop == lastFirstChildTop
                && childCount == lastScrollerChildCount
                && scrollY == lastScrollerScrollY) {
            return false;
        }

        int delta = 0;
        if (scrollY != lastScrollerScrollY) {
            delta = lastScrollerScrollY - scrollY;
        } else if (childHash == lastFirstChildIdHash) {
            delta = childTop - lastFirstChildTop;
        }
        lastFirstChildIdHash = childHash;
        lastFirstChildTop = childTop;
        lastScrollerChildCount = childCount;
        lastScrollerScrollY = scrollY;

        if (delta != 0 && pillDrawable != null && theme != null) {
            int maxShift = Math.max(2, theme.dp(3.5f));
            accumulatedParallaxPx += Math.round(delta * 0.06f);
            if (accumulatedParallaxPx > maxShift) {
                accumulatedParallaxPx = maxShift;
            } else if (accumulatedParallaxPx < -maxShift) {
                accumulatedParallaxPx = -maxShift;
            }
            pillDrawable.setScrollParallaxPx((float) accumulatedParallaxPx);
            if (capsuleView != null) {
                capsuleView.invalidate();
            }
        }
        return true;
    }

    private void recordScrollSignature(View scroller) {
        int childCount = scroller instanceof ViewGroup ? ((ViewGroup) scroller).getChildCount() : 0;
        View firstChild = childCount > 0 ? ((ViewGroup) scroller).getChildAt(0) : null;
        lastFirstChildIdHash = firstChild != null ? System.identityHashCode(firstChild) : 0;
        lastFirstChildTop = firstChild != null ? firstChild.getTop() : 0;
        lastScrollerChildCount = childCount;
        lastScrollerScrollY = scroller.getScrollY();
    }

    private View findPrimaryScrollable(View view, int flWidth) {
        if (view == null || view.getVisibility() != View.VISIBLE || !view.isShown()) {
            return null;
        }
        if (isVerticalScrollContainer(view, flWidth)) {
            return view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) view;
            int n = g.getChildCount();
            for (int i = 0; i < n; i++) {
                View found = findPrimaryScrollable(g.getChildAt(i), flWidth);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private void buildCapsule(final Activity activity, final View decor,
                              ViewGroup parent, List<NavBarSpec.TabItem> tabs) {
        int horizPad = theme.dp(CAPSULE_H_PAD_DP);
        int itemWidth = theme.dp(ITEM_WIDTH_DP);
        int itemHeight = theme.dp(ITEM_HEIGHT_DP);
        int itemGap = theme.dp(ITEM_GAP_DP);
        int lensSize = theme.dp(LENS_SIZE_DP);
        int barHeight = theme.dp(CAPSULE_HEIGHT_DP);
        final float radius = barHeight * 0.5f;
        int n = tabs.size();
        int capsuleWidth = horizPad * 2 + n * itemWidth + Math.max(0, n - 1) * itemGap;

        FrameLayout capsule = new FrameLayout(activity);
        capsule.setClickable(true);
        capsule.setElevation(theme.dp(10));
        if (Build.VERSION.SDK_INT >= 28) {
            capsule.setOutlineAmbientShadowColor(theme.night ? 0x60000000 : 0x26000000);
            capsule.setOutlineSpotShadowColor(theme.night ? 0x8C000000 : 0x3A000000);
        }
        float stroke1dp = Math.max(1f, theme.dp(1));
        LiquidGlassPillDrawable bgDrawable = new LiquidGlassPillDrawable(theme.night, radius, stroke1dp);
        capsule.setBackground(bgDrawable);
        capsule.setClipToOutline(true);
        capsule.setOutlineProvider(new ViewOutlineProvider() {
            @Override
            public void getOutline(View view, Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), radius);
            }
        });
        this.pillDrawable = bgDrawable;

        // Sliding circular frosted-droplet lens behind the selected tab's icon
        View lens = new View(activity);
        LiquidLensDrawable dropletDrawable = new LiquidLensDrawable(theme.night, theme.brand, stroke1dp);
        lens.setBackground(dropletDrawable);
        lens.setVisibility(View.GONE);
        lens.setPivotX(lensSize * 0.5f);
        lens.setPivotY(lensSize * 0.5f);
        int lensTop = Math.max(1, theme.dp(2));
        this.lensTopPx = lensTop;
        FrameLayout.LayoutParams lensLp = new FrameLayout.LayoutParams(lensSize, lensSize);
        lensLp.gravity = Gravity.TOP | Gravity.START;
        lensLp.topMargin = lensTop;
        capsule.addView(lens, lensLp);
        this.lensView = lens;
        this.lensDrawable = dropletDrawable;

        LinearLayout itemsRow = new LinearLayout(activity);
        itemsRow.setOrientation(LinearLayout.HORIZONTAL);
        itemsRow.setGravity(Gravity.CENTER_VERTICAL);
        itemsRow.setPadding(horizPad, 0, horizPad, 0);

        final float sharedLabelPx = resolveSharedLabelTextPx(activity, tabs, itemWidth);
        slots.clear();
        for (int i = 0; i < n; i++) {
            final NavBarSpec.TabItem item = tabs.get(i);
            final TabSlot slot = buildTabSlot(activity, item, sharedLabelPx);
            slot.button.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    onTabClicked(item);
                }
            });
            slot.button.setOnTouchListener(new View.OnTouchListener() {
                @Override
                public boolean onTouch(View v, MotionEvent ev) {
                    int action = ev.getActionMasked();
                    if (action == MotionEvent.ACTION_DOWN) {
                        onSlotPressState(true);
                    } else if (action == MotionEvent.ACTION_UP
                            || action == MotionEvent.ACTION_CANCEL) {
                        onSlotPressState(false);
                    }
                    return false;
                }
            });
            if (item.id == NavBarSpec.TabId.MINE) {
                slot.button.setLongClickable(true);
                slot.button.setOnLongClickListener(new View.OnLongClickListener() {
                    @Override
                    public boolean onLongClick(View v) {
                        onSlotPressState(false);
                        Activity host = activityRef.get();
                        if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                            SettingsSheet.show(host, SigninService.get());
                        }
                        return true;
                    }
                });
            }
            LinearLayout.LayoutParams itemLp = new LinearLayout.LayoutParams(itemWidth, itemHeight);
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

        if (!backdropDisabled && Build.VERSION.SDK_INT >= 29 && capturer == null) {
            capturer = new BackdropCapturer();
        }

        if (capsuleRevealed || backdropDisabled || capturer == null) {
            capsule.setAlpha(1f);
            capsuleRevealed = true;
        } else {
            // Stay invisible until the first real backdrop lands so the pill never flashes
            // as a flat white fallback; the failsafe guarantees the bar always appears.
            capsule.setAlpha(0f);
            if (revealFailsafeRunnable == null) {
                revealFailsafeRunnable = new Runnable() {
                    @Override
                    public void run() {
                        revealCapsule();
                    }
                };
            }
            capsule.postDelayed(revealFailsafeRunnable, REVEAL_FAILSAFE_MS);
            scheduleStartupSettle();
        }

        parentLayoutListener = new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int left, int top, int right, int bottom,
                                       int oldLeft, int oldTop, int oldRight, int oldBottom) {
                Activity host = activityRef.get();
                if (host != null && !host.isFinishing() && !host.isDestroyed() && capsuleView != null) {
                    Window w = host.getWindow();
                    View d = w != null ? w.getDecorView() : null;
                    if (d != null) {
                        refreshState(host, d, false);
                    }
                }
            }
        };
        parent.addOnLayoutChangeListener(parentLayoutListener);
        scheduleBackdropCapture(true);
    }

    /**
     * One shared label size for every tab: the widest title must fit the slot width and the glyph
     * run must fit the label box, so no label is clipped and all four labels keep the same
     * baseline whichever tab is selected.
     */
    private float resolveSharedLabelTextPx(Context ctx, List<NavBarSpec.TabItem> tabs, int slotWidthPx) {
        TextPaint probe = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        probe.setTypeface(resolveMediumTypeface());
        float basePx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_TEXT_SP,
                ctx.getResources().getDisplayMetrics());
        probe.setTextSize(basePx);
        Paint.FontMetrics fm = probe.getFontMetrics();
        float textH = fm.descent - fm.ascent;
        float widest = 0f;
        for (NavBarSpec.TabItem item : tabs) {
            if (item != null && item.title != null) {
                widest = Math.max(widest, probe.measureText(item.title));
            }
        }
        float availH = theme.dp(LABEL_HEIGHT_DP) - theme.dp(2);
        float availW = slotWidthPx - theme.dp(6);
        float scale = 1f;
        if (textH > availH && textH > 0f) {
            scale = Math.min(scale, availH / textH);
        }
        if (widest > availW && widest > 0f) {
            scale = Math.min(scale, availW / widest);
        }
        float floorPx = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, LABEL_MIN_SP,
                ctx.getResources().getDisplayMetrics());
        return Math.max(floorPx, basePx * scale);
    }

    private TabSlot buildTabSlot(Context ctx, NavBarSpec.TabItem item, float labelTextPx) {
        LinearLayout btn = new LinearLayout(ctx);
        btn.setOrientation(LinearLayout.VERTICAL);
        btn.setGravity(Gravity.CENTER_HORIZONTAL);
        btn.setClickable(true);
        btn.setContentDescription(item.title);
        btn.setPadding(0, theme.dp(4), 0, theme.dp(4));

        GradientDrawable rippleMask = new GradientDrawable();
        rippleMask.setColor(Color.WHITE);
        rippleMask.setCornerRadius(theme.dp(24));
        int rippleColor = (theme.brand & 0x00FFFFFF) | 0x1E000000;
        btn.setBackground(new RippleDrawable(ColorStateList.valueOf(rippleColor), null, rippleMask));

        TabIconView iconView = new TabIconView(ctx, item.id, theme.dp(ICON_SIZE_DP));
        int iconBoxPx = theme.dp(ICON_BOX_DP);
        iconView.setPivotX(iconBoxPx * 0.5f);
        iconView.setPivotY(iconBoxPx * 0.5f);
        btn.addView(iconView, new LinearLayout.LayoutParams(iconBoxPx, iconBoxPx));

        TextView label = new TextView(ctx);
        label.setText(item.title);
        label.setIncludeFontPadding(false);
        label.setMaxLines(1);
        label.setSingleLine(true);
        label.setEllipsize(null);
        label.setGravity(Gravity.CENTER);
        label.setPadding(0, 0, 0, 0);
        // Same typeface in both states: swapping the weight on selection changed the glyph
        // metrics, which made the label jump and clip inside the fixed-height box.
        label.setTypeface(resolveMediumTypeface());
        label.setTextSize(TypedValue.COMPLEX_UNIT_PX, labelTextPx);
        int labelHeight = theme.dp(LABEL_HEIGHT_DP);
        LinearLayout.LayoutParams labelLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, labelHeight);
        labelLp.topMargin = theme.dp(2);
        btn.addView(label, labelLp);

        return new TabSlot(item, btn, iconView, label);
    }

    private void onSlotPressState(boolean pressed) {
        if (pillDrawable != null) {
            pillDrawable.setPressedBoost(pressed);
        }
        if (lensDrawable != null) {
            lensDrawable.setPressed(pressed);
        }
        if (lensView != null && lensAnimator == null && lensView.getVisibility() == View.VISIBLE) {
            lensView.animate().cancel();
            if (pressed) {
                lensView.animate()
                        .scaleX(0.92f)
                        .scaleY(0.92f)
                        .setDuration(90L)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .start();
            } else {
                lensView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(140L)
                        .setInterpolator(new DecelerateInterpolator(1.5f))
                        .start();
            }
        }
        if (capsuleView != null) {
            capsuleView.invalidate();
        }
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
        boolean switched = item.id != selectedTab;
        selectedTab = item.id;
        backdropDirty = true;
        if (switched && capsuleView != null) {
            try {
                capsuleView.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            } catch (Throwable ignored) {
            }
        }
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
                        backdropDirty = true;
                        refreshState(host, decor, false);
                    }
                }
            }, 64L);
        }
    }

    private void updateSlotSelectionUi(boolean allowAnimate) {
        int idleColor = theme.night ? 0xFFB3B8C4 : 0xFF5B606B;
        int selectedIndex = -1;
        for (int i = 0; i < slots.size(); i++) {
            TabSlot slot = slots.get(i);
            boolean active = slot.item.id == selectedTab;
            boolean newlySelected = active && !slot.active;
            slot.active = active;
            if (active) {
                selectedIndex = i;
            }
            slot.iconView.updateStyle(active, theme.brand, idleColor);
            applySelectProgress(slot, active ? 1f : 0f, allowAnimate);
            if (newlySelected && allowAnimate && lastLensIndex >= 0) {
                slot.iconView.animate().cancel();
                slot.iconView.setScaleX(0.85f);
                slot.iconView.setScaleY(0.85f);
                slot.iconView.animate()
                        .scaleX(1f)
                        .scaleY(1f)
                        .setDuration(LENS_ANIM_MS)
                        .setInterpolator(new OvershootInterpolator(1.1f))
                        .start();
            } else if (!active && (slot.iconView.getScaleX() != 1f || slot.iconView.getScaleY() != 1f)) {
                slot.iconView.animate().cancel();
                slot.iconView.setScaleX(1f);
                slot.iconView.setScaleY(1f);
            }
            slot.button.setSelected(active);
        }
        updateLensPosition(selectedIndex, allowAnimate);
    }

    /**
     * Cross-fades the icon duotone and the label colour instead of snapping between states, so
     * the selection marker never looks like a hard cut.
     */
    private void applySelectProgress(final TabSlot slot, float target, boolean allowAnimate) {
        if (slot.selectAnimator != null) {
            slot.selectAnimator.cancel();
            slot.selectAnimator = null;
        }
        if (!allowAnimate || Math.abs(slot.selectProgress - target) < 0.01f) {
            setSelectProgress(slot, target);
            return;
        }
        ValueAnimator anim = ValueAnimator.ofFloat(slot.selectProgress, target);
        anim.setDuration(SELECT_FADE_MS);
        anim.setInterpolator(new DecelerateInterpolator(1.4f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                setSelectProgress(slot, ((Float) animation.getAnimatedValue()).floatValue());
            }
        });
        slot.selectAnimator = anim;
        anim.start();
    }

    private void setSelectProgress(TabSlot slot, float progress) {
        slot.selectProgress = progress;
        int idleColor = theme.night ? 0xFFB3B8C4 : 0xFF5B606B;
        slot.iconView.setSelectProgress(progress);
        slot.labelView.setTextColor(blendArgb(idleColor, theme.brand, progress));
    }

    private static int blendArgb(int from, int to, float t) {
        float k = t < 0f ? 0f : (t > 1f ? 1f : t);
        int a = Math.round(((from >>> 24) & 0xFF) + (((to >>> 24) & 0xFF) - ((from >>> 24) & 0xFF)) * k);
        int r = Math.round(((from >>> 16) & 0xFF) + (((to >>> 16) & 0xFF) - ((from >>> 16) & 0xFF)) * k);
        int g = Math.round(((from >>> 8) & 0xFF) + (((to >>> 8) & 0xFF) - ((from >>> 8) & 0xFF)) * k);
        int b = Math.round((from & 0xFF) + ((to & 0xFF) - (from & 0xFF)) * k);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static Typeface resolveMediumTypeface() {
        if (Build.VERSION.SDK_INT >= 28) {
            return Typeface.create(Typeface.DEFAULT, 500, false);
        }
        return Typeface.create("sans-serif-medium", Typeface.NORMAL);
    }

    private void updateLensPosition(int nextIndex, boolean allowAnimate) {
        if (lensView == null) {
            return;
        }
        if (nextIndex < 0) {
            cancelLensAnimator();
            cancelLensFadeIn();
            lensView.setVisibility(View.GONE);
            lastLensIndex = -1;
            return;
        }
        final float targetX = lensTargetX(nextIndex);
        final float lensHalfW = theme.dp(LENS_SIZE_DP) * 0.5f;
        final boolean lensWasHidden = lensView.getVisibility() != View.VISIBLE;
        if (lensWasHidden) {
            lensView.setVisibility(View.VISIBLE);
            if (allowAnimate) {
                startLensFadeIn();
            } else {
                setLensAlpha(255);
            }
        }
        if (!allowAnimate || lastLensIndex < 0 || lastLensIndex == nextIndex) {
            cancelLensAnimator();
            lensView.animate().cancel();
            lensView.setTranslationX(targetX);
            lensView.setScaleX(1f);
            lensView.setScaleY(1f);
            if (lensDrawable != null) {
                lensDrawable.setOffsetInPill(targetX, lensTopPx);
            }
            if (pillDrawable != null) {
                pillDrawable.setStreakX(targetX + lensHalfW);
            }
            lastLensIndex = nextIndex;
            return;
        }

        lastLensIndex = nextIndex;
        cancelLensAnimator();
        lensView.animate().cancel();
        final float startX = lensView.getTranslationX();
        if (Math.abs(targetX - startX) < 1f) {
            lensView.setTranslationX(targetX);
            lensView.setScaleX(1f);
            lensView.setScaleY(1f);
            if (lensDrawable != null) {
                lensDrawable.setOffsetInPill(targetX, lensTopPx);
            }
            if (pillDrawable != null) {
                pillDrawable.setStreakX(targetX + lensHalfW);
            }
            return;
        }

        final OvershootInterpolator slideInterp = new OvershootInterpolator(0.85f);
        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(LENS_ANIM_MS);
        anim.setInterpolator(new DecelerateInterpolator(1.25f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator va) {
                if (lensView == null) {
                    return;
                }
                float t = ((Float) va.getAnimatedValue()).floatValue();
                float slideT = slideInterp.getInterpolation(t);
                float curX = startX + (targetX - startX) * slideT;
                lensView.setTranslationX(curX);
                float stretch;
                if (t < 0.16f) {
                    stretch = 1f + 0.35f * (t / 0.16f);
                } else {
                    stretch = 1f + 0.35f * (1f - (t - 0.16f) / 0.84f);
                }
                lensView.setScaleX(stretch);
                lensView.setScaleY(1f - (stretch - 1f) * 0.22f);
                if (lensDrawable != null) {
                    lensDrawable.setOffsetInPill(curX, lensTopPx);
                    lensView.invalidate();
                }
                if (pillDrawable != null) {
                    pillDrawable.setStreakX(curX + lensHalfW);
                    if (capsuleView != null) {
                        capsuleView.invalidate();
                    }
                }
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
                if (lensDrawable != null) {
                    lensDrawable.setOffsetInPill(targetX, lensTopPx);
                }
                if (pillDrawable != null) {
                    pillDrawable.setStreakX(targetX + lensHalfW);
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

    /** Fades the droplet in when it first appears, so the selection marker never pops. */
    private void startLensFadeIn() {
        cancelLensFadeIn();
        if (lensView == null) {
            return;
        }
        setLensAlpha(0);
        ValueAnimator anim = ValueAnimator.ofInt(0, 255);
        anim.setDuration(LENS_FADE_IN_MS);
        anim.setInterpolator(new DecelerateInterpolator(1.2f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                setLensAlpha(((Integer) animation.getAnimatedValue()).intValue());
            }
        });
        lensAlphaAnimator = anim;
        anim.start();
    }

    private void cancelLensFadeIn() {
        if (lensAlphaAnimator != null) {
            ValueAnimator running = lensAlphaAnimator;
            lensAlphaAnimator = null;
            running.cancel();
        }
    }

    private void setLensAlpha(int alpha) {
        if (lensDrawable != null) {
            lensDrawable.setAlpha(alpha);
        }
        if (lensView != null) {
            lensView.invalidate();
        }
    }

    private boolean updateCapsuleBottomMargin(int marginBottom) {
        if (capsuleView == null) {
            return false;
        }
        ViewGroup.LayoutParams rawLp = capsuleView.getLayoutParams();
        if (rawLp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) rawLp;
            if (mlp.bottomMargin != marginBottom) {
                mlp.bottomMargin = marginBottom;
                capsuleView.setLayoutParams(mlp);
                return true;
            }
        }
        return false;
    }

    private void scheduleBackdropCapture(boolean delayOneFrame) {
        if (capsuleView == null || backdropDisabled || capturer == null || Build.VERSION.SDK_INT < 29) {
            return;
        }
        if (capturePosted) {
            return;
        }
        captureRetryCount = 0;
        long now = SystemClock.uptimeMillis();
        long waitMs = delayOneFrame ? 32L : Math.max(0L, minScrollCaptureIntervalMs - (now - lastCaptureUptimeMs));
        capturePosted = true;
        if (pendingCaptureRunnable == null) {
            pendingCaptureRunnable = new Runnable() {
                @Override
                public void run() {
                    capturePosted = false;
                    performBackdropCapture();
                }
            };
        }
        if (waitMs > 0L) {
            capsuleView.postDelayed(pendingCaptureRunnable, waitMs);
        } else {
            capsuleView.post(pendingCaptureRunnable);
        }
    }

    private void scheduleSettleCapture() {
        if (capsuleView == null || backdropDisabled || capturer == null || Build.VERSION.SDK_INT < 29) {
            return;
        }
        if (pendingSettleRunnable == null) {
            pendingSettleRunnable = new Runnable() {
                @Override
                public void run() {
                    backdropDirty = true;
                    scheduleBackdropCapture(false);
                }
            };
        }
        capsuleView.removeCallbacks(pendingSettleRunnable);
        capsuleView.postDelayed(pendingSettleRunnable, SCROLL_SETTLE_DELAY_MS);
    }

    /**
     * Bounded retry for transient capture blockers (no window focus yet, pill not laid out,
     * settings sheet covering the page, empty first frame). Without this a cold start simply
     * dropped the capture and the pill stayed on the flat fallback until the next scroll.
     */
    private void scheduleCaptureRetry() {
        if (capsuleView == null || backdropDisabled || capturer == null) {
            return;
        }
        if (retryPosted || captureRetryCount >= MAX_CAPTURE_RETRIES) {
            return;
        }
        captureRetryCount++;
        retryPosted = true;
        if (pendingRetryRunnable == null) {
            pendingRetryRunnable = new Runnable() {
                @Override
                public void run() {
                    retryPosted = false;
                    performBackdropCapture();
                }
            };
        }
        capsuleView.postDelayed(pendingRetryRunnable, CAPTURE_RETRY_DELAY_MS);
    }

    /**
     * One-shot decaying re-capture schedule right after attach, so the backdrop picks up page
     * content that loads after the pill is first laid out. Stops after ~1.8 s; no steady-state cost.
     */
    private void scheduleStartupSettle() {
        if (startupSettleScheduled || capsuleView == null) {
            return;
        }
        startupSettleScheduled = true;
        final View view = capsuleView;
        for (int i = 0; i < STARTUP_SETTLE_DELAYS_MS.length; i++) {
            final long delay = STARTUP_SETTLE_DELAYS_MS[i];
            view.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (capsuleView != view || backdropDisabled || capturer == null) {
                        return;
                    }
                    backdropDirty = true;
                    scheduleBackdropCapture(false);
                }
            }, delay);
        }
    }

    private void revealCapsule() {
        if (capsuleRevealed || capsuleView == null) {
            return;
        }
        capsuleRevealed = true;
        if (revealFailsafeRunnable != null) {
            capsuleView.removeCallbacks(revealFailsafeRunnable);
        }
        try {
            capsuleView.animate().alpha(1f).setDuration(CAPSULE_FADE_IN_MS).start();
        } catch (Throwable ignored) {
            capsuleView.setAlpha(1f);
        }
    }

    private void performBackdropCapture() {
        Activity host = activityRef.get();
        if (host == null || host.isFinishing() || host.isDestroyed()
                || anchorParent == null || capturer == null || backdropDisabled) {
            return;
        }
        if (capsuleView == null || !capsuleView.isAttachedToWindow()
                || capsuleView.getVisibility() != View.VISIBLE) {
            scheduleCaptureRetry();
            return;
        }
        if (!host.hasWindowFocus() || SettingsSheet.isShowing(host)) {
            scheduleCaptureRetry();
            return;
        }
        // A cross-slide is moving the page underneath; re-shoot as soon as it settles.
        if (TabTransition.isRunning(host)) {
            backdropDirty = true;
            scheduleCaptureRetry();
            return;
        }
        int pw = capsuleView.getWidth();
        int ph = capsuleView.getHeight();
        if (pw <= 0 || ph <= 0) {
            scheduleCaptureRetry();
            return;
        }
        Window w = host.getWindow();
        View decor = w != null ? w.getDecorView() : null;
        if (decor == null) {
            return;
        }
        capsuleView.getLocationInWindow(tmpLocA);
        if (!backdropDirty && tmpLocA[0] == lastCapWinX && tmpLocA[1] == lastCapWinY
                && pw == lastCapW && ph == lastCapH) {
            return;
        }
        backdropDirty = false;
        lastCaptureUptimeMs = SystemClock.uptimeMillis();
        lastCapWinX = tmpLocA[0];
        lastCapWinY = tmpLocA[1];
        lastCapW = pw;
        lastCapH = ph;

        int fallbackBg = theme != null && theme.night ? 0xFF14151A : 0xFFFFFFFF;
        long startNs = SystemClock.elapsedRealtimeNanos();
        Bitmap result = null;
        boolean ok = false;
        try {
            result = capturer.captureAndBlur(decor, anchorParent, capsuleView, pw, ph, fallbackBg);
            ok = result != null && !result.isRecycled();
        } catch (Throwable err) {
            ok = false;
            Log.w(TAG, "Backdrop capture failed: " + err.getClass().getSimpleName());
        }
        float costMs = (SystemClock.elapsedRealtimeNanos() - startNs) / 1_000_000f;

        if (!ok) {
            // Cold start often produces an empty frame; retry a few times before giving up the
            // live backdrop permanently.
            transientCaptureFailures++;
            if (transientCaptureFailures >= MAX_TRANSIENT_CAPTURE_FAILURES) {
                disableLiveBackdrop("capture_failed", costMs);
                revealCapsule();
            } else {
                scheduleCaptureRetry();
            }
            return;
        }
        transientCaptureFailures = 0;
        captureRetryCount = 0;
        int count = capturer.captureCount;
        // Allow 1st-frame HWUI shader warmup up to 24 ms; steady-state must fit inside 6 ms
        if (count >= 2 && costMs > MAX_CAPTURE_COST_MS) {
            capturer.consecutiveSlow++;
            if (capturer.consecutiveSlow >= 2) {
                disableLiveBackdrop("slow_budget", costMs);
                return;
            }
        } else {
            capturer.consecutiveSlow = 0;
        }

        if (!loggedActivePath && count >= 2) {
            loggedActivePath = true;
            float maxHz = 1000f / Math.max(1L, minScrollCaptureIntervalMs);
            Log.i(TAG, String.format(Locale.US,
                    "nav_bar backdrop path=live_gpu costMs=%.2f maxRateHz=%.1f size=%dx%d blur=%dx%d",
                    costMs, maxHz, result.getWidth(), result.getHeight(),
                    capturer.tinyW, capturer.tinyH));
        }

        if (pillDrawable != null) {
            pillDrawable.setBackdropBitmap(result);
            capsuleView.invalidate();
        }
        if (lensDrawable != null) {
            lensDrawable.setBackdropBitmap(result, pw, ph);
            if (lensView != null && lensView.getVisibility() == View.VISIBLE) {
                lensView.invalidate();
            }
        }
        revealCapsule();
    }

    private void disableLiveBackdrop(String reason, float costMs) {
        backdropDisabled = true;
        if (pillDrawable != null) {
            pillDrawable.setBackdropBitmap(null);
        }
        if (lensDrawable != null) {
            lensDrawable.setBackdropBitmap(null, 0, 0);
        }
        if (capturer != null) {
            capturer.release();
            capturer = null;
        }
        if (capsuleView != null) {
            capsuleView.invalidate();
        }
        if (lensView != null) {
            lensView.invalidate();
        }
        revealCapsule();
        if (!loggedActivePath) {
            loggedActivePath = true;
            Log.i(TAG, String.format(Locale.US,
                    "nav_bar backdrop path=static_fallback reason=%s costMs=%.2f", reason, costMs));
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
        cancelLensFadeIn();
        for (int i = 0; i < slots.size(); i++) {
            ValueAnimator sel = slots.get(i).selectAnimator;
            if (sel != null) {
                slots.get(i).selectAnimator = null;
                sel.cancel();
            }
        }
        if (capsuleView != null) {
            if (pendingCaptureRunnable != null) {
                capsuleView.removeCallbacks(pendingCaptureRunnable);
            }
            if (pendingSettleRunnable != null) {
                capsuleView.removeCallbacks(pendingSettleRunnable);
            }
            if (pendingRetryRunnable != null) {
                capsuleView.removeCallbacks(pendingRetryRunnable);
            }
            if (revealFailsafeRunnable != null) {
                capsuleView.removeCallbacks(revealFailsafeRunnable);
            }
        }
        capturePosted = false;
        retryPosted = false;
        captureRetryCount = 0;
        transientCaptureFailures = 0;
        if (anchorParent != null && parentLayoutListener != null) {
            anchorParent.removeOnLayoutChangeListener(parentLayoutListener);
        }
        parentLayoutListener = null;
        if (pillDrawable != null) {
            pillDrawable.setBackdropBitmap(null);
            pillDrawable = null;
        }
        if (lensDrawable != null) {
            lensDrawable.setBackdropBitmap(null, 0, 0);
            lensDrawable = null;
        }
        if (capturer != null) {
            capturer.release();
            capturer = null;
        }
        if (capsuleView != null) {
            for (int i = 0; i < slots.size(); i++) {
                slots.get(i).button.setOnClickListener(null);
                slots.get(i).button.setOnTouchListener(null);
                slots.get(i).button.setOnLongClickListener(null);
                slots.get(i).iconView.animate().cancel();
            }
            ViewParent p = capsuleView.getParent();
            if (p instanceof ViewGroup) {
                ((ViewGroup) p).removeView(capsuleView);
            }
        }
        if (lensView != null) {
            lensView.animate().cancel();
        }
        capsuleView = null;
        lensView = null;
        anchorParent = null;
        trackedScrollerRef = new WeakReference<View>(null);
        slots.clear();
        lastLensIndex = -1;
        lastCapWinX = Integer.MIN_VALUE;
        lastCapWinY = Integer.MIN_VALUE;
        lastCapW = 0;
        lastCapH = 0;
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
     * Offscreen GPU backdrop capturer + 2-pass bilinear downscale/upscale box blur + saturation/brightness
     * boost (API 29+). Renders only views strictly behind {@code capsuleView}, avoiding feedback loops
     * while keeping {@code capsuleView} inside {@code anchorParent} for accessibility & z-ordering.
     */
    private static final class BackdropCapturer {
        private final Paint filterPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final Paint vividPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.DITHER_FLAG);
        private final int[] capLoc = new int[2];
        private final int[] childLoc = new int[2];
        private final ArrayList<View> ancestorChain = new ArrayList<View>(10);

        private HardwareRenderer hwRenderer;
        private RenderNode backdropNode;
        private ImageReader imageReader;

        private int bufW;
        private int bufH;
        private int midW;
        private int midH;
        int tinyW;
        int tinyH;

        private Bitmap captureBmp;
        private Bitmap midBmp;
        private Bitmap tinyBmp;
        private Bitmap blurredBmp;
        private Canvas midCanvas;
        private Canvas tinyCanvas;
        private Canvas blurredCanvas;
        private final Rect srcBufRect = new Rect();
        private final Rect dstMidRect = new Rect();
        private final Rect dstTinyRect = new Rect();
        private final Rect dstBlurredRect = new Rect();
        private byte[] rowScratch;

        int captureCount;
        int consecutiveSlow;

        BackdropCapturer() {
            ColorMatrix cm = new ColorMatrix();
            cm.setSaturation(1.35f);
            float brightness = 0.06f * 255f;
            cm.postConcat(new ColorMatrix(new float[] {
                1f, 0f, 0f, 0f, brightness,
                0f, 1f, 0f, 0f, brightness,
                0f, 0f, 1f, 0f, brightness,
                0f, 0f, 0f, 1f, 0f
            }));
            vividPaint.setColorFilter(new ColorMatrixColorFilter(cm));
        }

        Bitmap captureAndBlur(View decor, ViewGroup anchorParent, View capsuleView,
                              int pillW, int pillH, int fallbackBg) {
            if (Build.VERSION.SDK_INT < 29 || pillW <= 0 || pillH <= 0) {
                return null;
            }
            int nextBufW = Math.max(48, pillW / 2);
            int nextBufH = Math.max(24, pillH / 2);
            ensureBuffers(pillW, pillH, nextBufW, nextBufH);

            capsuleView.getLocationInWindow(capLoc);
            int capX = capLoc[0];
            int capY = capLoc[1];

            Image stale;
            while ((stale = imageReader.acquireLatestImage()) != null) {
                stale.close();
            }

            backdropNode.setPosition(0, 0, bufW, bufH);
            RecordingCanvas rc = backdropNode.beginRecording(bufW, bufH);
            try {
                rc.drawColor(fallbackBg);
                rc.save();
                rc.scale((float) bufW / (float) pillW, (float) bufH / (float) pillH);
                rc.clipRect(0, 0, pillW, pillH);

                // Ancestor backgrounds (decor -> ... -> anchorParent)
                ancestorChain.clear();
                ViewParent cur = anchorParent;
                while (cur instanceof View) {
                    View v = (View) cur;
                    ancestorChain.add(v);
                    if (v == decor) {
                        break;
                    }
                    cur = v.getParent();
                }
                for (int i = ancestorChain.size() - 1; i >= 0; i--) {
                    View anc = ancestorChain.get(i);
                    Drawable bg = anc.getBackground();
                    if (bg != null) {
                        anc.getLocationInWindow(childLoc);
                        rc.save();
                        rc.translate(childLoc[0] - capX, childLoc[1] - capY);
                        bg.draw(rc);
                        rc.restore();
                    }
                }

                // Children strictly beneath capsuleView inside anchorParent (including Item E-2 overlay if active)
                int count = anchorParent.getChildCount();
                for (int i = 0; i < count; i++) {
                    View child = anchorParent.getChildAt(i);
                    if (child == null) {
                        continue;
                    }
                    if (child == capsuleView) {
                        break;
                    }
                    if (child.getVisibility() != View.VISIBLE || child.getAlpha() <= 0f) {
                        continue;
                    }
                    child.getLocationInWindow(childLoc);
                    rc.save();
                    rc.translate(childLoc[0] - capX, childLoc[1] - capY);
                    if (child.getScaleX() != 1f || child.getScaleY() != 1f) {
                        rc.scale(child.getScaleX(), child.getScaleY(), child.getPivotX(), child.getPivotY());
                    }
                    child.draw(rc);
                    rc.restore();
                }
                rc.restore();
            } finally {
                backdropNode.endRecording();
            }

            hwRenderer.createRenderRequest().setWaitForPresent(true).syncAndDraw();
            Image img = imageReader.acquireLatestImage();
            if (img == null) {
                return null;
            }
            try {
                Image.Plane plane = img.getPlanes()[0];
                ByteBuffer buf = plane.getBuffer();
                int rowStride = plane.getRowStride();
                int pixelStride = plane.getPixelStride();
                if (pixelStride != 4) {
                    return null;
                }
                buf.rewind();
                if (rowStride == bufW * 4) {
                    captureBmp.copyPixelsFromBuffer(buf);
                } else {
                    int rowBytes = bufW * 4;
                    int needed = rowBytes * bufH;
                    if (rowScratch == null || rowScratch.length != needed) {
                        rowScratch = new byte[needed];
                    }
                    for (int y = 0; y < bufH; y++) {
                        buf.position(y * rowStride);
                        buf.get(rowScratch, y * rowBytes, rowBytes);
                    }
                    captureBmp.copyPixelsFromBuffer(ByteBuffer.wrap(rowScratch));
                }
            } finally {
                img.close();
            }

            // 2-pass bilinear box blur: downscale (buf -> mid -> tiny) then upscale (tiny -> mid -> blurred + ColorMatrix)
            midCanvas.drawBitmap(captureBmp, srcBufRect, dstMidRect, filterPaint);
            tinyCanvas.drawBitmap(midBmp, dstMidRect, dstTinyRect, filterPaint);
            midCanvas.drawBitmap(tinyBmp, dstTinyRect, dstMidRect, filterPaint);
            blurredCanvas.drawBitmap(midBmp, dstMidRect, dstBlurredRect, vividPaint);

            captureCount++;
            return blurredBmp;
        }

        private void ensureBuffers(int pillW, int pillH, int nextBufW, int nextBufH) {
            if (hwRenderer == null) {
                backdropNode = new RenderNode("blb_capsule_backdrop");
                hwRenderer = new HardwareRenderer();
                hwRenderer.setOpaque(true);
                hwRenderer.setContentRoot(backdropNode);
            }
            if (imageReader != null && bufW == nextBufW && bufH == nextBufH) {
                return;
            }
            if (imageReader != null) {
                imageReader.close();
            }
            recycleBitmaps();

            bufW = nextBufW;
            bufH = nextBufH;

            int longest = Math.max(pillW, pillH);
            int tinyLong = Math.max(16, Math.round((float) longest / BLUR_DIVISOR));
            if (pillW >= pillH) {
                tinyW = tinyLong;
                tinyH = Math.max(8, Math.round(tinyLong * ((float) pillH / (float) pillW)));
            } else {
                tinyH = tinyLong;
                tinyW = Math.max(8, Math.round(tinyLong * ((float) pillW / (float) pillH)));
            }
            midW = Math.max(tinyW, Math.round((bufW + tinyW) * 0.45f));
            midH = Math.max(tinyH, Math.round((bufH + tinyH) * 0.45f));

            imageReader = ImageReader.newInstance(bufW, bufH, PixelFormat.RGBA_8888, 2);
            hwRenderer.setSurface(imageReader.getSurface());

            captureBmp = Bitmap.createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888);
            midBmp = Bitmap.createBitmap(midW, midH, Bitmap.Config.ARGB_8888);
            tinyBmp = Bitmap.createBitmap(tinyW, tinyH, Bitmap.Config.ARGB_8888);
            blurredBmp = Bitmap.createBitmap(bufW, bufH, Bitmap.Config.ARGB_8888);

            midCanvas = new Canvas(midBmp);
            tinyCanvas = new Canvas(tinyBmp);
            blurredCanvas = new Canvas(blurredBmp);

            srcBufRect.set(0, 0, bufW, bufH);
            dstMidRect.set(0, 0, midW, midH);
            dstTinyRect.set(0, 0, tinyW, tinyH);
            dstBlurredRect.set(0, 0, bufW, bufH);
        }

        private void recycleBitmaps() {
            if (captureBmp != null) {
                captureBmp.recycle();
                captureBmp = null;
            }
            if (midBmp != null) {
                midBmp.recycle();
                midBmp = null;
            }
            if (tinyBmp != null) {
                tinyBmp.recycle();
                tinyBmp = null;
            }
            if (blurredBmp != null) {
                blurredBmp.recycle();
                blurredBmp = null;
            }
            midCanvas = null;
            tinyCanvas = null;
            blurredCanvas = null;
            rowScratch = null;
        }

        void release() {
            if (imageReader != null) {
                imageReader.close();
                imageReader = null;
            }
            if (hwRenderer != null) {
                if (Build.VERSION.SDK_INT >= 29) {
                    hwRenderer.destroy();
                }
                hwRenderer = null;
            }
            if (backdropNode != null) {
                if (Build.VERSION.SDK_INT >= 29) {
                    backdropNode.discardDisplayList();
                }
                backdropNode = null;
            }
            recycleBitmaps();
            bufW = 0;
            bufH = 0;
        }
    }

    /**
     * Liquid Glass capsule background: 1.08x refracted blurred backdrop + legibility tint,
     * lens-tracking elliptical specular streak with scroll parallax, bottom inner shadow,
     * and asymmetric top-left specular 2dp rim + bottom-right 1dp reflection + dark 1dp lower lip.
     */
    private static final class LiquidGlassPillDrawable extends Drawable {
        private final boolean night;
        private final float radius;
        private final float strokePx;
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint streakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint innerShadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint bottomEdgePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimThinPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint rimTopLeftPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

        private final RectF pillRect = new RectF();
        private final RectF innerEdgeRect = new RectF();
        private final RectF rim1Rect = new RectF();
        private final RectF rim2Rect = new RectF();
        private final Path pillClipPath = new Path();
        private final Matrix backdropMatrix = new Matrix();
        private final Matrix streakMatrix = new Matrix();
        private Shader streakShaderNormal;
        private Shader streakShaderPressed;

        private Bitmap backdropBmp;
        private float streakX = -1f;
        private float scrollParallaxPx;
        private boolean pressedBoost;

        LiquidGlassPillDrawable(boolean night, float radius, float strokePx) {
            this.night = night;
            this.radius = radius;
            this.strokePx = strokePx;

            tintPaint.setStyle(Paint.Style.FILL);
            streakPaint.setStyle(Paint.Style.FILL);
            innerShadowPaint.setStyle(Paint.Style.FILL);

            bottomEdgePaint.setStyle(Paint.Style.STROKE);
            bottomEdgePaint.setStrokeWidth(strokePx);
            bottomEdgePaint.setColor(night ? 0x22000000 : 0x14000000); // ~8% black light

            rimThinPaint.setStyle(Paint.Style.STROKE);
            rimThinPaint.setStrokeWidth(strokePx);

            rimTopLeftPaint.setStyle(Paint.Style.STROKE);
            rimTopLeftPaint.setStrokeWidth(strokePx * 2f);
        }

        void setBackdropBitmap(Bitmap bmp) {
            this.backdropBmp = bmp;
            rebuildFillTintShader();
        }

        void setStreakX(float x) {
            this.streakX = x;
        }

        void setScrollParallaxPx(float px) {
            this.scrollParallaxPx = px;
        }

        void setPressedBoost(boolean pressed) {
            this.pressedBoost = pressed;
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            float w = bounds.width();
            float h = bounds.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            pillRect.set(0f, 0f, w, h);
            pillClipPath.reset();
            pillClipPath.addRoundRect(pillRect, radius, radius, Path.Direction.CW);

            float half1 = strokePx * 0.5f;
            rim1Rect.set(half1, half1, w - half1, h - half1);

            float half2 = strokePx;
            rim2Rect.set(half2, half2, w - half2, h - half2);

            float innerInset = strokePx * 1.25f;
            innerEdgeRect.set(innerInset, innerInset, w - innerInset, h - innerInset);

            rebuildFillTintShader();

            streakShaderNormal = new RadialGradient(
                    0f, 0f, 1f,
                    new int[] {night ? 0x1BFFFFFF : 0x2EFFFFFF,
                               night ? 0x0AFFFFFF : 0x12FFFFFF,
                               0x00FFFFFF},
                    new float[] {0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);
            streakShaderPressed = new RadialGradient(
                    0f, 0f, 1f,
                    new int[] {night ? 0x2EFFFFFF : 0x52FFFFFF,
                               night ? 0x14FFFFFF : 0x22FFFFFF,
                               0x00FFFFFF},
                    new float[] {0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP);

            float shadowH = Math.min(h * 0.4f, strokePx * 6f);
            innerShadowPaint.setShader(new LinearGradient(
                    0f, h - shadowH, 0f, h,
                    0x00000000, night ? 0x20000000 : 0x10000000, // ~6% black light
                    Shader.TileMode.CLAMP));

            rimThinPaint.setShader(new LinearGradient(
                    0f, 0f, w, h,
                    new int[] {
                        night ? 0x4EFFFFFF : 0x8EFFFFFF,
                        night ? 0x1AFFFFFF : 0x33FFFFFF,
                        night ? 0x2EFFFFFF : 0x59FFFFFF  // ~35% white bottom-right light
                    },
                    new float[] {0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));

            rimTopLeftPaint.setShader(new LinearGradient(
                    0f, 0f, w * 0.65f, h * 0.90f,
                    new int[] {
                        night ? 0x6EFFFFFF : 0xB3FFFFFF, // ~70% white top-left arc
                        night ? 0x28FFFFFF : 0x45FFFFFF,
                        0x00FFFFFF
                    },
                    new float[] {0f, 0.45f, 0.88f},
                    Shader.TileMode.CLAMP));
        }

        private void rebuildFillTintShader() {
            float h = pillRect.height();
            if (h <= 0f) {
                return;
            }
            boolean live = backdropBmp != null && !backdropBmp.isRecycled();
            int topColor;
            int bottomColor;
            if (live) {
                // Light ~24% white tint, Night ~29% black tint: thin enough that the refracted
                // backdrop still reads through the glass.
                topColor = night ? 0x4A12141B : 0x3EFFFFFF;
                bottomColor = night ? 0x54090B10 : 0x36F2F5FA;
            } else {
                // Clean translucent fallback gradient
                topColor = night ? 0xD423252C : 0xD4FFFFFF;
                bottomColor = night ? 0xC413151B : 0xC2EEF1F7;
            }
            tintPaint.setShader(new LinearGradient(0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP));
        }

        @Override
        public void draw(Canvas canvas) {
            float w = pillRect.width();
            float h = pillRect.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            canvas.save();
            canvas.clipPath(pillClipPath);

            if (backdropBmp != null && !backdropBmp.isRecycled()
                    && backdropBmp.getWidth() > 0 && backdropBmp.getHeight() > 0) {
                float sx = w / (float) backdropBmp.getWidth();
                float sy = h / (float) backdropBmp.getHeight();
                backdropMatrix.setScale(sx, sy);
                backdropMatrix.postScale(1.08f, 1.08f, w * 0.5f, h * 0.5f);
                canvas.drawBitmap(backdropBmp, backdropMatrix, bmpPaint);
            }

            canvas.drawRoundRect(pillRect, radius, radius, tintPaint);

            // Moving elliptical specular streak tracking selected lens + vertical scroll parallax
            Shader streakShader = pressedBoost ? streakShaderPressed : streakShaderNormal;
            if (streakShader != null) {
                float sxCenter = streakX >= 0f ? streakX : w * 0.5f;
                float syCenter = h * 0.23f + scrollParallaxPx;
                streakMatrix.reset();
                streakMatrix.setScale(Math.max(40f, w * 0.34f), Math.max(12f, h * 0.23f));
                streakMatrix.postTranslate(sxCenter, syCenter);
                streakShader.setLocalMatrix(streakMatrix);
                streakPaint.setShader(streakShader);
                canvas.drawRect(0f, 0f, w, h * 0.65f, streakPaint);
            }

            // Soft 6dp inner shadow along the bottom
            canvas.drawRect(0f, h - Math.min(h * 0.4f, strokePx * 6f), w, h, innerShadowPaint);
            canvas.restore();

            // Dark 1dp inner edge on the bottom arc (~8% black)
            canvas.save();
            canvas.clipRect(0f, h * 0.58f, w, h);
            float innerR = Math.max(1f, radius - strokePx * 1.25f);
            canvas.drawRoundRect(innerEdgeRect, innerR, innerR, bottomEdgePaint);
            canvas.restore();

            // Continuous 1dp directional rim reflection (stronger bottom-right 35% + top-left fade)
            float r1 = Math.max(1f, radius - strokePx * 0.5f);
            canvas.drawRoundRect(rim1Rect, r1, r1, rimThinPaint);

            // Bright 2dp top-left specular rim fading cleanly
            canvas.save();
            canvas.clipRect(0f, 0f, w, h * 0.72f);
            float r2 = Math.max(1f, radius - strokePx);
            canvas.drawRoundRect(rim2Rect, r2, r2, rimTopLeftPaint);
            canvas.restore();
        }

        @Override
        public void setAlpha(int alpha) {
            bmpPaint.setAlpha(alpha);
            tintPaint.setAlpha(alpha);
            streakPaint.setAlpha(alpha);
            innerShadowPaint.setAlpha(alpha);
            bottomEdgePaint.setAlpha(alpha);
            rimThinPaint.setAlpha(alpha);
            rimTopLeftPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            bmpPaint.setColorFilter(cf);
            tintPaint.setColorFilter(cf);
            streakPaint.setColorFilter(cf);
            innerShadowPaint.setColorFilter(cf);
            bottomEdgePaint.setColorFilter(cf);
            rimThinPaint.setColorFilter(cf);
            rimTopLeftPaint.setColorFilter(cf);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Circular Liquid Glass droplet behind the selected tab icon: 1.22x magnified local backdrop
     * alignment, upper-bright / lower-soft 1dp ring, top-left specular glint dot, and light dome tint.
     */
    private static final class LiquidLensDrawable extends Drawable {
        private final boolean night;
        private final int brand;
        private final float strokePx;
        private final Paint bmpPaint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final Paint tintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sheenPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glintPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path circlePath = new Path();
        private final Matrix lensMatrix = new Matrix();

        private Bitmap backdropBmp;
        private int pillW;
        private int pillH;
        private float offsetX;
        private float offsetY;
        private float glintX;
        private float glintY;
        private float glintRadius;
        private boolean pressed;

        LiquidLensDrawable(boolean night, int brand, float strokePx) {
            this.night = night;
            this.brand = brand;
            this.strokePx = strokePx;
            tintPaint.setStyle(Paint.Style.FILL);
            sheenPaint.setStyle(Paint.Style.FILL);
            glintPaint.setStyle(Paint.Style.FILL);
            ringPaint.setStyle(Paint.Style.STROKE);
            ringPaint.setStrokeWidth(strokePx);
        }

        void setBackdropBitmap(Bitmap bmp, int pillW, int pillH) {
            this.backdropBmp = bmp;
            this.pillW = pillW;
            this.pillH = pillH;
            rebuildDropletTint();
        }

        void setOffsetInPill(float x, float y) {
            this.offsetX = x;
            this.offsetY = y;
        }

        void setPressed(boolean pressed) {
            this.pressed = pressed;
            rebuildDropletTint();
        }

        @Override
        protected void onBoundsChange(Rect bounds) {
            super.onBoundsChange(bounds);
            float w = bounds.width();
            float h = bounds.height();
            if (w <= 0f || h <= 0f) {
                return;
            }
            float cx = w * 0.5f;
            float cy = h * 0.5f;
            float r = Math.min(w, h) * 0.5f;
            circlePath.reset();
            circlePath.addCircle(cx, cy, r, Path.Direction.CW);

            rebuildDropletTint();

            sheenPaint.setShader(new RadialGradient(
                    cx - r * 0.22f, cy - r * 0.28f, r * 1.15f,
                    night ? 0x28FFFFFF : 0x40FFFFFF,
                    0x00FFFFFF,
                    Shader.TileMode.CLAMP));

            glintX = cx - r * 0.43f;
            glintY = cy - r * 0.43f;
            glintRadius = Math.max(strokePx * 1.6f, r * 0.14f);
            glintPaint.setShader(new RadialGradient(
                    glintX, glintY, glintRadius,
                    new int[] {night ? 0xB8FFFFFF : 0xEEFFFFFF,
                               night ? 0x40FFFFFF : 0x68FFFFFF,
                               0x00FFFFFF},
                    new float[] {0f, 0.45f, 1f},
                    Shader.TileMode.CLAMP));

            ringPaint.setShader(new LinearGradient(
                    0f, 0f, 0f, h,
                    night ? 0x5CFFFFFF : 0x8CFFFFFF, // ~55% white upper arc
                    night ? 0x18FFFFFF : 0x26FFFFFF, // ~15% white lower arc
                    Shader.TileMode.CLAMP));
        }

        private void rebuildDropletTint() {
            Rect b = getBounds();
            float h = b.height();
            if (h <= 0f) {
                return;
            }
            boolean live = backdropBmp != null && !backdropBmp.isRecycled();
            int rgb = brand & 0x00FFFFFF;
            if (live) {
                int topAlpha = pressed ? (night ? 0x44 : 0x3C) : (night ? 0x30 : 0x2C);
                int botAlpha = pressed ? (night ? 0x4A : 0x30) : (night ? 0x3A : 0x22);
                int top = (night ? 0x00161822 : 0x00FFFFFF) | (topAlpha << 24);
                int bottom = rgb | (botAlpha << 24);
                tintPaint.setShader(new LinearGradient(0f, 0f, 0f, h, top, bottom, Shader.TileMode.CLAMP));
            } else {
                int topColor = rgb | ((night ? 0x42 : 0x2B) << 24);
                int bottomColor = rgb | ((night ? 0x24 : 0x14) << 24);
                tintPaint.setShader(new LinearGradient(
                        0f, 0f, 0f, h, topColor, bottomColor, Shader.TileMode.CLAMP));
            }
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

            canvas.save();
            canvas.clipPath(circlePath);
            if (backdropBmp != null && !backdropBmp.isRecycled()
                    && backdropBmp.getWidth() > 0 && backdropBmp.getHeight() > 0
                    && pillW > 0 && pillH > 0) {
                float sx = (float) pillW / (float) backdropBmp.getWidth();
                float sy = (float) pillH / (float) backdropBmp.getHeight();
                lensMatrix.setScale(sx, sy);
                lensMatrix.postTranslate(-offsetX, -offsetY);
                lensMatrix.postScale(1.22f, 1.22f, cx, cy);
                canvas.drawBitmap(backdropBmp, lensMatrix, bmpPaint);
            }
            canvas.drawCircle(cx, cy, r, tintPaint);
            canvas.drawCircle(cx, cy, r, sheenPaint);
            canvas.restore();

            canvas.drawCircle(cx, cy, Math.max(1f, r - strokePx * 0.5f), ringPaint);
            if (glintRadius > 0f) {
                canvas.drawCircle(glintX, glintY, glintRadius, glintPaint);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            bmpPaint.setAlpha(alpha);
            tintPaint.setAlpha(alpha);
            sheenPaint.setAlpha(alpha);
            glintPaint.setAlpha(alpha);
            ringPaint.setAlpha(alpha);
        }

        @Override
        public void setColorFilter(ColorFilter cf) {
            bmpPaint.setColorFilter(cf);
            tintPaint.setColorFilter(cf);
            sheenPaint.setColorFilter(cf);
            glintPaint.setColorFilter(cf);
            ringPaint.setColorFilter(cf);
        }

        @Override
        @SuppressWarnings("deprecation")
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    /**
     * Crisp 24 dp duotone vector icons drawn in a 24x24 viewBox: unselected = clean outline,
     * selected = brand translucent duotone fill (~22%) + rounded outline stroke.
     */
    private static final class TabIconView extends View {
        private final NavBarSpec.TabId tabId;
        private final float iconPx;
        private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path duotonePath = new Path();
        private final Path iconPath = new Path();

        private boolean active;
        private int activeColor;
        private int idleColor;
        /** 0 = idle outline, 1 = selected duotone; animated by the slot so selection fades in. */
        private float selectProgress;

        TabIconView(Context ctx, NavBarSpec.TabId tabId, float iconPx) {
            super(ctx);
            this.tabId = tabId;
            this.iconPx = iconPx;
            fillPaint.setStyle(Paint.Style.FILL);
            strokePaint.setStyle(Paint.Style.STROKE);
            strokePaint.setStrokeCap(Paint.Cap.ROUND);
            strokePaint.setStrokeJoin(Paint.Join.ROUND);
        }

        void updateStyle(boolean active, int activeColor, int idleColor) {
            this.active = active;
            if (this.activeColor == activeColor && this.idleColor == idleColor) {
                return;
            }
            this.activeColor = activeColor;
            this.idleColor = idleColor;
            invalidate();
        }

        void setSelectProgress(float progress) {
            float clamped = progress < 0f ? 0f : (progress > 1f ? 1f : progress);
            if (Math.abs(selectProgress - clamped) < 0.004f) {
                return;
            }
            selectProgress = clamped;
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
            float p = selectProgress;
            strokePaint.setColor(blendArgb(idleColor, activeColor, p));
            strokePaint.setStrokeWidth(ICON_STROKE_IDLE + (ICON_STROKE_ACTIVE - ICON_STROKE_IDLE) * p);
            int fillAlpha = Math.round(ICON_DUOTONE_ALPHA * p);
            fillPaint.setColor((activeColor & 0x00FFFFFF) | (fillAlpha << 24));
            boolean showFill = fillAlpha > 2;

            float scale = iconPx / 24f;
            float ox = (w - iconPx) * 0.5f;
            float oy = (h - iconPx) * 0.5f;

            canvas.save();
            canvas.translate(ox, oy);
            canvas.scale(scale, scale);

            iconPath.reset();
            duotonePath.reset();
            if (tabId == NavBarSpec.TabId.SHELF) {
                if (showFill) {
                    duotonePath.addRoundRect(4.5f, 3f, 19.5f, 21f, 2.2f, 2.2f, Path.Direction.CW);
                    canvas.drawPath(duotonePath, fillPaint);
                }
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
                if (showFill) {
                    duotonePath.set(iconPath);
                    duotonePath.close();
                    canvas.drawPath(duotonePath, fillPaint);
                }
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
                if (showFill) {
                    canvas.drawCircle(12f, 12f, 8.8f, fillPaint);
                }
                canvas.drawCircle(12f, 12f, 8.8f, strokePaint);
                iconPath.moveTo(15.5f, 8.5f);
                iconPath.lineTo(13.4f, 13.4f);
                iconPath.lineTo(8.5f, 15.5f);
                iconPath.lineTo(10.6f, 10.6f);
                iconPath.close();
                canvas.drawPath(iconPath, strokePaint);
            } else {
                if (showFill) {
                    canvas.drawCircle(12f, 8.0f, 3.6f, fillPaint);
                    duotonePath.moveTo(4.6f, 20.0f);
                    duotonePath.cubicTo(4.8f, 15.8f, 8.0f, 13.8f, 12f, 13.8f);
                    duotonePath.cubicTo(16.0f, 13.8f, 19.2f, 15.8f, 19.4f, 20.0f);
                    duotonePath.close();
                    canvas.drawPath(duotonePath, fillPaint);
                }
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
