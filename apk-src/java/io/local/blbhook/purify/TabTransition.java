package io.local.blbhook.purify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.LayoutTransition;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.animation.DecelerateInterpolator;
import android.widget.AdapterView;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * Snapshot cross-slide for the host main-tab container.
 *
 * <p>Call {@link #start} on the main thread before the host swaps the page.
 * {@code switchAction} performs that swap. A {@code false} return means the
 * action was not run, so the caller keeps its instant switch.
 */
public final class TabTransition {
    private static final String TAG = "BLBHook";

    /** Longest edge after a snapshot is judged too large to keep 1:1. */
    private static final int MAX_EDGE_PX = 1440;
    /**
     * Pixel ceiling for a 1:1 snapshot (~18MB of ARGB_8888, a 1440x3120 frame).
     * Larger pages are scaled so the long edge is {@link #MAX_EDGE_PX}.
     */
    private static final int MAX_PIXELS = 1440 * 3120;

    private static final float OUT_ALPHA = 0.55f;
    private static final long BASE_MS = 250L;
    private static final long MIN_MS = 140L;
    private static final long MAX_MS = 280L;
    /** At or below this px/ms the slide uses {@link #MAX_MS}. */
    private static final float SLOW_VELOCITY = 0.8f;
    /** At or above this px/ms the slide uses {@link #MIN_MS}. */
    private static final float FAST_VELOCITY = 6.0f;

    /** Host work that has not landed by now starts anyway, unless the slot is empty. */
    private static final long WAIT_NUDGE_MS = 320L;
    /** Empty slot past this is uncovered rather than leaving the snapshot up. */
    private static final long WAIT_GIVE_UP_MS = 800L;

    private static final DecelerateInterpolator INTERPOLATOR = new DecelerateInterpolator();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Object LOCK = new Object();
    private static final Map<Activity, Session> RUNNING = new WeakHashMap<Activity, Session>();

    private TabTransition() {
    }

    /**
     * Start a cross-slide transition. Must be called on the main thread, BEFORE the tab switch happens.
     *
     * @param forwardNext true if the user swiped left: the old page leaves left and the new one enters from the right
     * @return false when a safe cross-slide cannot be started; {@code switchAction} is not run in that case
     */
    public static boolean start(Activity activity, View pageContainer, boolean forwardNext,
                                long gestureDurationMs, float swipeDistancePx, Runnable switchAction) {
        Session session = null;
        boolean switched = false;
        try {
            if (!canStart(activity, pageContainer, switchAction)) {
                return false;
            }
            cancel(activity);
            session = open(activity, pageContainer, forwardNext, gestureDurationMs, swipeDistancePx);
            if (session == null) {
                return false;
            }
            publish(session);
            try {
                switchAction.run();
            } catch (Throwable thrown) {
                Log.w(TAG, "tab switch threw");
            }
            switched = true;
            if (session.ended || peek(activity) != session) {
                return true;
            }
            if (isActivityDead(activity) || !pageContainer.isAttachedToWindow()) {
                finish(session);
                return true;
            }
            arm(session);
            return true;
        } catch (Throwable thrown) {
            Log.w(TAG, "tab transition failed");
            if (session != null && !session.ended) {
                try {
                    finish(session);
                } catch (Throwable ignored) {
                }
            }
            return switched;
        }
    }

    /** True while a transition started from this activity is still running. */
    public static boolean isRunning(Activity activity) {
        try {
            if (activity == null) {
                return false;
            }
            Session session = peek(activity);
            return session != null && !session.ended;
        } catch (Throwable thrown) {
            return false;
        }
    }

    /** Cancel any running transition for this activity and restore the view state. */
    public static void cancel(Activity activity) {
        try {
            if (activity == null) {
                return;
            }
            Session session = take(activity);
            if (session != null) {
                finish(session);
            }
        } catch (Throwable thrown) {
            Log.w(TAG, "tab transition cancel failed");
        }
    }

    private static boolean canStart(Activity activity, View pageContainer, Runnable switchAction) {
        if (activity == null || pageContainer == null || switchAction == null) {
            return false;
        }
        if (Looper.myLooper() != Looper.getMainLooper()) {
            return false;
        }
        if (isActivityDead(activity)) {
            return false;
        }
        if (!pageContainer.isAttachedToWindow()) {
            return false;
        }
        return pageContainer.getWidth() > 0 && pageContainer.getHeight() > 0;
    }

    private static boolean isActivityDead(Activity activity) {
        return activity == null || activity.isFinishing() || activity.isDestroyed();
    }

    private static Session open(Activity activity, View page, boolean forwardNext,
                                long gestureDurationMs, float swipeDistancePx) {
        Bitmap bitmap = capture(page);
        if (bitmap == null) {
            return null;
        }
        PassThroughImage overlay = new PassThroughImage(activity);
        overlay.setScaleType(ImageView.ScaleType.FIT_XY);
        overlay.setImageBitmap(bitmap);
        copyDepth(page, overlay);
        if (!attachOverlay(activity, page, overlay)) {
            overlay.setImageDrawable(null);
            bitmap.recycle();
            return null;
        }
        // Cover the slot before switchAction, even if that path draws synchronously.
        snapOverlayToPage(page, overlay);
        Session session = new Session(activity, page, overlay, bitmap, forwardNext,
                durationFor(gestureDurationMs, swipeDistancePx), contentToken(page));
        overlay.addOnAttachStateChangeListener(session.overlayDetach);
        page.addOnAttachStateChangeListener(session.pageDetach);
        return session;
    }

    /**
     * Velocity is px/ms: {@code abs(swipeDistancePx) / max(gestureDurationMs, 1)}.
     * Duration falls linearly from 280 ms at 0.8 px/ms to 140 ms at 6 px/ms.
     * A typical swipe of about 1.9 px/ms (~380 px in 200 ms) lands on the 250 ms base.
     * Non-finite distance keeps 250 ms. Direction is carried by {@code forwardNext}, so the
     * distance is a magnitude.
     */
    private static long durationFor(long gestureDurationMs, float swipeDistancePx) {
        if (!Float.isFinite(swipeDistancePx)) {
            return BASE_MS;
        }
        long denom = gestureDurationMs > 1L ? gestureDurationMs : 1L;
        float velocity = Math.abs(swipeDistancePx) / (float) denom;
        if (velocity <= SLOW_VELOCITY) {
            return MAX_MS;
        }
        if (velocity >= FAST_VELOCITY) {
            return MIN_MS;
        }
        float t = (velocity - SLOW_VELOCITY) / (FAST_VELOCITY - SLOW_VELOCITY);
        return Math.round(MAX_MS - t * (MAX_MS - MIN_MS));
    }

    private static void arm(final Session session) {
        final View page = session.page.get();
        if (page == null) {
            finish(session);
            return;
        }
        // Runs after any main-thread post the host queued inside switchAction.
        session.drain = new Runnable() {
            @Override
            public void run() {
                session.queueDrained = true;
            }
        };
        session.nudge = new Runnable() {
            @Override
            public void run() {
                if (session.ended || session.slideStarted) {
                    return;
                }
                session.waitExpired = true;
                View live = session.page.get();
                if (live != null) {
                    live.invalidate();
                }
            }
        };
        session.giveUp = new Runnable() {
            @Override
            public void run() {
                if (!session.ended && !session.slideStarted) {
                    finish(session);
                }
            }
        };
        MAIN.post(session.drain);
        MAIN.postDelayed(session.nudge, WAIT_NUDGE_MS);
        MAIN.postDelayed(session.giveUp, WAIT_GIVE_UP_MS);

        ViewTreeObserver observer = page.getViewTreeObserver();
        session.observer = observer;
        session.preDraw = new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                try {
                    return onBeforeDraw(session);
                } catch (Throwable thrown) {
                    finish(session);
                    return true;
                }
            }
        };
        observer.addOnPreDrawListener(session.preDraw);
    }

    /**
     * The overlay is already opaque over the slot, so waiting frames cannot show the
     * container background. The slide itself starts inside this callback, after layout
     * and before draw, so the new page's first frame is already off to the side.
     * An empty container is never slid: that would uncover the background colour.
     */
    private static boolean onBeforeDraw(Session session) {
        if (session.ended) {
            removePreDraw(session);
            return true;
        }
        if (session.inPreDraw) {
            return true;
        }
        session.inPreDraw = true;
        try {
            return onBeforeDrawInner(session);
        } finally {
            session.inPreDraw = false;
        }
    }

    private static boolean onBeforeDrawInner(Session session) {
        if (session.ended) {
            removePreDraw(session);
            return true;
        }
        Activity activity = session.activity.get();
        View page = session.page.get();
        ImageView overlay = session.overlay;
        if (isActivityDead(activity) || page == null || overlay == null
                || !page.isAttachedToWindow() || overlay.getParent() == null) {
            finish(session);
            return true;
        }
        // After layout, before draw: keep the snapshot on the page's slot for every
        // frame of the slide. A layout pass between frames must not leave a gap.
        snapOverlayToPage(page, overlay);
        if (session.slideStarted) {
            return true;
        }
        if (overlay.getWidth() <= 0 || overlay.getHeight() <= 0 || page.getWidth() <= 0) {
            return true;
        }
        if (awaitingContent(page, session.token)) {
            return true;
        }
        boolean changed = contentToken(page) != session.token;
        if (!changed && !session.waitExpired) {
            if (!session.queueDrained) {
                return true;
            }
            if (!session.sawDrainedFrame) {
                session.sawDrainedFrame = true;
                return true;
            }
        }
        beginSlide(session);
        return true;
    }

    private static void beginSlide(final Session session) {
        if (session.ended || session.slideStarted) {
            return;
        }
        session.slideStarted = true;
        removeWaitCallbacks(session);
        Activity activity = session.activity.get();
        final View page = session.page.get();
        final ImageView overlay = session.overlay;
        if (isActivityDead(activity) || page == null || overlay == null
                || !page.isAttachedToWindow() || overlay.getParent() == null) {
            finish(session);
            return;
        }
        float travel = page.getWidth();
        if (travel <= 0f) {
            finish(session);
            return;
        }
        session.travelPx = travel;
        try {
            page.animate().cancel();
        } catch (Throwable ignored) {
        }
        snapOverlayToPage(page, overlay);
        applyPose(session, page, overlay, 0f);

        ValueAnimator anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(session.durationMs);
        anim.setInterpolator(INTERPOLATOR);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator animation) {
                try {
                    if (session.ended) {
                        return;
                    }
                    View live = session.page.get();
                    ImageView cover = session.overlay;
                    Activity host = session.activity.get();
                    if (live == null || cover == null || isActivityDead(host)
                            || !live.isAttachedToWindow() || cover.getParent() == null) {
                        finish(session);
                        return;
                    }
                    // ofFloat(0,1) through the interpolator: this is the shared decelerated fraction.
                    Object raw = animation.getAnimatedValue();
                    float t = raw instanceof Float ? ((Float) raw).floatValue() : 0f;
                    applyPose(session, live, cover, t);
                } catch (Throwable thrown) {
                    finish(session);
                }
            }
        });
        anim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                if (session.ended) {
                    return;
                }
                session.endingFromAnimator = true;
                try {
                    finish(session);
                } finally {
                    session.endingFromAnimator = false;
                }
            }
        });
        session.animator = anim;
        anim.start();
    }

    /** {@code t} is the decelerated fraction, shared by both views so their edges stay together. */
    private static void applyPose(Session session, View page, View overlay, float t) {
        if (t < 0f) {
            t = 0f;
        } else if (t > 1f) {
            t = 1f;
        }
        float offset = session.travelPx * t;
        float incoming = session.travelPx - offset;
        if (session.forwardNext) {
            overlay.setTranslationX(-offset);
            page.setTranslationX(incoming);
        } else {
            overlay.setTranslationX(offset);
            page.setTranslationX(-incoming);
        }
        overlay.setAlpha(1f - (1f - OUT_ALPHA) * t);
        page.setAlpha(1f);
    }

    private static void finish(Session session) {
        if (session == null || session.ended) {
            return;
        }
        session.ended = true;
        forget(session);
        removePreDraw(session);
        removeWaitCallbacks(session);
        clearAttachListeners(session);
        Animator animator = session.animator;
        session.animator = null;
        if (animator != null && !session.endingFromAnimator) {
            try {
                animator.cancel();
            } catch (Throwable ignored) {
            }
        }
        restorePage(session);
        dropOverlay(session);
    }

    private static void restorePage(Session session) {
        View page = session.page.get();
        if (page == null) {
            return;
        }
        Activity activity = session.activity.get();
        try {
            if (activity == null || peek(activity) == null) {
                page.setTranslationX(0f);
            }
            if (activity == null || peek(activity) == null) {
                page.setAlpha(1f);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void dropOverlay(Session session) {
        Bitmap bitmap = session.bitmap;
        session.bitmap = null;
        ImageView overlay = session.overlay;
        session.overlay = null;
        if (overlay != null) {
            try {
                overlay.setImageDrawable(null);
            } catch (Throwable ignored) {
            }
            detachQuietly(overlay);
        }
        if (bitmap != null && !bitmap.isRecycled()) {
            try {
                bitmap.recycle();
            } catch (Throwable ignored) {
            }
        }
    }

    private static Bitmap capture(View page) {
        int width = page.getWidth();
        int height = page.getHeight();
        if (width <= 0 || height <= 0) {
            return null;
        }
        long pixels = (long) width * (long) height;
        if (pixels > MAX_PIXELS) {
            int[] capped = cappedSize(width, height);
            return captureDownscaled(page, width, height, capped[0], capped[1]);
        }
        Bitmap full = null;
        try {
            full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            page.draw(new Canvas(full));
            stampDensity(page, full);
            return full;
        } catch (Throwable fullFailed) {
            if (full != null && !full.isRecycled()) {
                full.recycle();
            }
            try {
                int[] capped = cappedSize(width, height);
                return captureDownscaled(page, width, height, capped[0], capped[1]);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }

    /**
     * Spec path: draw the full frame, then {@link Bitmap#createScaledBitmap} and recycle it.
     * If the full frame cannot be allocated, draw once into the already-small bitmap.
     */
    private static Bitmap captureDownscaled(View page, int width, int height, int nw, int nh) {
        Bitmap full = null;
        try {
            full = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
            page.draw(new Canvas(full));
            if (nw == width && nh == height) {
                stampDensity(page, full);
                return full;
            }
            Bitmap scaled = Bitmap.createScaledBitmap(full, nw, nh, true);
            if (scaled != full) {
                full.recycle();
                full = null;
            }
            stampDensity(page, scaled);
            return scaled;
        } catch (Throwable ignored) {
            if (full != null && !full.isRecycled()) {
                full.recycle();
            }
            Bitmap small = null;
            try {
                small = Bitmap.createBitmap(nw, nh, Bitmap.Config.ARGB_8888);
                Canvas canvas = new Canvas(small);
                float sx = nw / (float) width;
                float sy = nh / (float) height;
                canvas.scale(sx, sy);
                page.draw(canvas);
                stampDensity(page, small);
                return small;
            } catch (Throwable drawFailed) {
                if (small != null && !small.isRecycled()) {
                    small.recycle();
                }
                return null;
            }
        }
    }

    private static int[] cappedSize(int width, int height) {
        int longEdge = Math.max(width, height);
        float scale = MAX_EDGE_PX / (float) longEdge;
        if (scale > 1f) {
            scale = 1f;
        }
        int nw = Math.max(1, Math.round(width * scale));
        int nh = Math.max(1, Math.round(height * scale));
        while ((long) nw * (long) nh > MAX_PIXELS && (nw > 1 || nh > 1)) {
            nw = Math.max(1, nw / 2);
            nh = Math.max(1, nh / 2);
        }
        return new int[] {nw, nh};
    }

    private static void stampDensity(View page, Bitmap bitmap) {
        try {
            bitmap.setDensity(page.getResources().getDisplayMetrics().densityDpi);
        } catch (Throwable ignored) {
        }
    }

    private static void copyDepth(View page, ImageView overlay) {
        overlay.setElevation(page.getElevation());
        overlay.setTranslationZ(page.getTranslationZ());
    }

    /**
     * Sibling just above the page so later siblings (host bottom bar, module nav) stay on top.
     * A sequential parent cannot stack, and {@link AdapterView} rejects {@code addView};
     * those fall through to the decor, positioned with window coordinates.
     */
    private static boolean attachOverlay(Activity activity, View page, ImageView overlay) {
        ViewParent parent = page.getParent();
        if (parent instanceof ViewGroup && stacks((ViewGroup) parent)) {
            ViewGroup group = (ViewGroup) parent;
            int index = group.indexOfChild(page);
            if (index >= 0) {
                try {
                    addChild(group, overlay, index + 1, cloneLayoutParams(page.getLayoutParams()));
                    if (overlay.getParent() == group) {
                        return true;
                    }
                } catch (Throwable ignored) {
                    detachQuietly(overlay);
                }
            }
        }
        return attachToDecor(activity, page, overlay);
    }

    private static boolean stacks(ViewGroup parent) {
        return !(parent instanceof LinearLayout) && !(parent instanceof AdapterView);
    }

    private static boolean attachToDecor(Activity activity, View page, ImageView overlay) {
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (!(decor instanceof ViewGroup)) {
            return false;
        }
        detachQuietly(overlay);
        int[] pageLoc = new int[2];
        int[] decorLoc = new int[2];
        page.getLocationInWindow(pageLoc);
        decor.getLocationInWindow(decorLoc);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(page.getWidth(), page.getHeight());
        // LEFT, not START: the margin is already in window pixels and must not flip in RTL.
        lp.gravity = Gravity.TOP | Gravity.LEFT;
        lp.leftMargin = pageLoc[0] - decorLoc[0];
        lp.topMargin = pageLoc[1] - decorLoc[1];
        try {
            addChild((ViewGroup) decor, overlay, -1, lp);
        } catch (Throwable ignored) {
            detachQuietly(overlay);
            return false;
        }
        return overlay.getParent() == decor;
    }

    private static void addChild(ViewGroup parent, View child, int index, ViewGroup.LayoutParams lp) {
        LayoutTransition transition = parent.getLayoutTransition();
        if (transition != null) {
            parent.setLayoutTransition(null);
        }
        try {
            if (index < 0 || index > parent.getChildCount()) {
                parent.addView(child, lp);
            } else {
                parent.addView(child, index, lp);
            }
        } finally {
            if (transition != null) {
                parent.setLayoutTransition(transition);
            }
        }
    }

    private static void snapOverlayToPage(View page, ImageView overlay) {
        ViewParent overlayParent = overlay.getParent();
        if (!(overlayParent instanceof View)) {
            return;
        }
        int width = page.getWidth();
        int height = page.getHeight();
        if (width <= 0 || height <= 0) {
            return;
        }
        int left;
        int top;
        if (overlayParent == page.getParent()) {
            left = page.getLeft();
            top = page.getTop();
        } else {
            int[] pageLoc = new int[2];
            int[] parentLoc = new int[2];
            page.getLocationInWindow(pageLoc);
            ((View) overlayParent).getLocationInWindow(parentLoc);
            left = pageLoc[0] - parentLoc[0];
            top = pageLoc[1] - parentLoc[1];
        }
        if (overlay.getLeft() != left || overlay.getTop() != top
                || overlay.getWidth() != width || overlay.getHeight() != height) {
            overlay.layout(left, top, left + width, top + height);
        }
    }

    private static ViewGroup.LayoutParams cloneLayoutParams(ViewGroup.LayoutParams src) {
        if (src == null) {
            return new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT);
        }
        ViewGroup.LayoutParams copy = invokeCopy(src, src.getClass());
        if (copy == null) {
            copy = invokeCopy(src, ViewGroup.LayoutParams.class);
        }
        if (copy == null) {
            copy = invokeCopy(src, ViewGroup.MarginLayoutParams.class);
        }
        if (copy != null) {
            return copy;
        }
        if (src instanceof ViewGroup.MarginLayoutParams) {
            return new ViewGroup.MarginLayoutParams((ViewGroup.MarginLayoutParams) src);
        }
        return new ViewGroup.LayoutParams(src.width, src.height);
    }

    private static ViewGroup.LayoutParams invokeCopy(ViewGroup.LayoutParams src, Class<?> argType) {
        try {
            Constructor<?> ctor = src.getClass().getConstructor(argType);
            Object value = ctor.newInstance(src);
            if (value instanceof ViewGroup.LayoutParams) {
                return (ViewGroup.LayoutParams) value;
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** Direct children plus one nested level, so a stable fragment wrapper still reports the swap. */
    private static long contentToken(View page) {
        long token = 17L;
        if (!(page instanceof ViewGroup)) {
            return mixView(token, page);
        }
        ViewGroup group = (ViewGroup) page;
        int count = group.getChildCount();
        token = token * 31L + count;
        int limit = Math.min(count, 6);
        for (int i = 0; i < limit; i++) {
            View child = group.getChildAt(i);
            token = mixView(token, child);
            if (child instanceof ViewGroup) {
                ViewGroup nested = (ViewGroup) child;
                int nestedCount = nested.getChildCount();
                token = token * 31L + nestedCount;
                int inner = Math.min(nestedCount, 6);
                for (int j = 0; j < inner; j++) {
                    token = mixView(token, nested.getChildAt(j));
                }
            }
        }
        return token;
    }

    private static long mixView(long token, View view) {
        if (view == null) {
            return token * 31L;
        }
        token = token * 31L + System.identityHashCode(view);
        return token * 31L + view.getVisibility();
    }

    private static boolean awaitingContent(View page, long beforeToken) {
        if (!(page instanceof ViewGroup)) {
            return false;
        }
        ViewGroup group = (ViewGroup) page;
        if (group.getChildCount() == 0) {
            return true;
        }
        if (group.getChildCount() == 1 && group.getChildAt(0) instanceof ViewGroup) {
            ViewGroup only = (ViewGroup) group.getChildAt(0);
            if (only.getChildCount() == 0 && contentToken(page) != beforeToken) {
                return true;
            }
        }
        return false;
    }

    private static void removePreDraw(Session session) {
        ViewTreeObserver.OnPreDrawListener listener = session.preDraw;
        session.preDraw = null;
        if (listener == null) {
            return;
        }
        try {
            ViewTreeObserver observer = session.observer;
            if (observer != null && observer.isAlive()) {
                observer.removeOnPreDrawListener(listener);
            } else {
                View page = session.page.get();
                if (page != null) {
                    ViewTreeObserver current = page.getViewTreeObserver();
                    if (current.isAlive()) {
                        current.removeOnPreDrawListener(listener);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        session.observer = null;
    }

    private static void removeWaitCallbacks(Session session) {
        if (session.drain != null) {
            MAIN.removeCallbacks(session.drain);
            session.drain = null;
        }
        if (session.nudge != null) {
            MAIN.removeCallbacks(session.nudge);
            session.nudge = null;
        }
        if (session.giveUp != null) {
            MAIN.removeCallbacks(session.giveUp);
            session.giveUp = null;
        }
    }

    private static void clearAttachListeners(Session session) {
        ImageView overlay = session.overlay;
        if (overlay != null && session.overlayDetach != null) {
            overlay.removeOnAttachStateChangeListener(session.overlayDetach);
        }
        session.overlayDetach = null;
        View page = session.page.get();
        if (page != null && session.pageDetach != null) {
            page.removeOnAttachStateChangeListener(session.pageDetach);
        }
        session.pageDetach = null;
    }

    private static void detachQuietly(View view) {
        if (view == null) {
            return;
        }
        ViewParent parent = view.getParent();
        if (!(parent instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) parent;
        LayoutTransition transition = group.getLayoutTransition();
        if (transition != null) {
            group.setLayoutTransition(null);
        }
        try {
            group.removeView(view);
        } catch (Throwable ignored) {
        } finally {
            if (transition != null) {
                group.setLayoutTransition(transition);
            }
        }
    }

    private static void publish(Session session) {
        Activity activity = session.activity.get();
        if (activity == null) {
            return;
        }
        synchronized (LOCK) {
            RUNNING.put(activity, session);
        }
    }

    private static Session peek(Activity activity) {
        synchronized (LOCK) {
            return RUNNING.get(activity);
        }
    }

    private static Session take(Activity activity) {
        synchronized (LOCK) {
            return RUNNING.remove(activity);
        }
    }

    private static void forget(Session session) {
        Activity activity = session.activity.get();
        if (activity == null) {
            return;
        }
        synchronized (LOCK) {
            if (RUNNING.get(activity) == session) {
                RUNNING.remove(activity);
            }
        }
    }

    private static final class Session {
        final WeakReference<Activity> activity;
        final WeakReference<View> page;
        final boolean forwardNext;
        final long durationMs;
        final long token;

        ImageView overlay;
        Bitmap bitmap;
        float travelPx;
        Animator animator;
        ViewTreeObserver observer;
        ViewTreeObserver.OnPreDrawListener preDraw;
        View.OnAttachStateChangeListener overlayDetach;
        View.OnAttachStateChangeListener pageDetach;
        Runnable drain;
        Runnable nudge;
        Runnable giveUp;

        boolean ended;
        boolean slideStarted;
        boolean inPreDraw;
        boolean queueDrained;
        boolean sawDrainedFrame;
        boolean waitExpired;
        boolean endingFromAnimator;

        Session(Activity activity, View page, ImageView overlay, Bitmap bitmap,
                boolean forwardNext, long durationMs, long token) {
            this.activity = new WeakReference<Activity>(activity);
            this.page = new WeakReference<View>(page);
            this.overlay = overlay;
            this.bitmap = bitmap;
            this.forwardNext = forwardNext;
            this.durationMs = durationMs;
            this.token = token;
            final Session self = this;
            this.overlayDetach = new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (!self.ended) {
                        finish(self);
                    }
                }
            };
            this.pageDetach = new View.OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View v) {
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                    if (!self.ended) {
                        finish(self);
                    }
                }
            };
        }
    }

    /** Touches fall through to the page underneath. Not clickable and not focusable. */
    private static final class PassThroughImage extends ImageView {
        PassThroughImage(Context context) {
            super(context);
            setClickable(false);
            setLongClickable(false);
            setFocusable(false);
            setFocusableInTouchMode(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            setSaveEnabled(false);
            setSaveFromParentEnabled(false);
        }

        @Override
        public boolean dispatchTouchEvent(MotionEvent event) {
            return false;
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            return false;
        }
    }
}
