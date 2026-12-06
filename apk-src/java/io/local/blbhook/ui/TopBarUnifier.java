package io.local.blbhook.ui;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.FrameLayout;
import android.widget.RelativeLayout;

import java.util.WeakHashMap;

import io.local.blbhook.purify.HostIds;

/**
 * Unifies the top bars of the three main pages (书架 / 书库 / 我的) on one look.
 *
 * <p>The library header already uses the brand vertical gradient once the carousel is hidden, so
 * this brings the shelf header and both 「我的」 headers (the tall one at rest and the pinned bar
 * that appears on scroll) onto exactly that gradient, and fades the pinned bar's bottom edge into
 * the page so it no longer ends in a hard line.
 *
 * <p>Header artwork is covered with a non-interactive overlay instead of being cleared: the host
 * loads those images asynchronously and would simply draw them back. The overlay is inserted
 * directly above the artwork and below everything the host draws on top of it, so the title bar,
 * the filter chips and the profile block keep their own content and stay interactive. Every change
 * is saved first, so switching the rule off puts the host's own look back.
 */
public final class TopBarUnifier {
    private static final String TAG = "BLBHook";
    private static final String SHELF_OVERLAY_TAG = "blbhook:shelf_topbar_overlay";
    private static final String MINE_OVERLAY_TAG = "blbhook:mine_topbar_overlay";
    private static final String FADE_TAG = "blbhook:topbar_fade";
    private static final float FADE_HEIGHT_DP = 6f;

    /**
     * The shelf's filter card stops a few pixels above the bottom of its own app bar, so the header
     * shows through that sliver as a thin line (purple in the host, brand red once unified). The
     * shelf overlay therefore dissolves into the page colour above the app bar's bottom edge.
     */
    private static final float SHELF_MASK_START_DP = 40f;
    private static final float SHELF_MASK_END_DP = 20f;

    /** Same colours the library header backdrop already uses. */
    private static final int[] LIGHT = {0xFFFF684A, 0xFFFF403A};
    private static final int[] NIGHT = {0xFF262626, 0xFF181818};

    private static final WeakHashMap<View, Drawable> SAVED_BACKGROUNDS =
            new WeakHashMap<View, Drawable>();
    private static final WeakHashMap<View, Drawable> APPLIED_BACKGROUNDS =
            new WeakHashMap<View, Drawable>();
    private static final WeakHashMap<View, String> OVERLAY_KEYS =
            new WeakHashMap<View, String>();

    private TopBarUnifier() {
    }

    public static void apply(View decor, Context ctx, boolean enabled) {
        if (decor == null || ctx == null) {
            return;
        }
        try {
            boolean night = HostTheme.isNight(ctx);
            int[] colors = night ? NIGHT : LIGHT;
            int pageBackground = HostTheme.resolve(ctx).pageBackground;

            // 书架: cover the decorative header image. The title bar itself is transparent and
            // lets this gradient through, so it is only tinted as a fallback — two gradients of
            // different heights stacked on each other would show a visible band.
            boolean shelfCovered = coverSibling(decor, ctx, "top_action_bg_image_view",
                    SHELF_OVERLAY_TAG, colors, enabled, false, "appbar", pageBackground);
            tint(decor, ctx, "shelf_title_view", colors, enabled && !shelfCovered);

            // 我的: cover the header artwork at rest, keeping the host's own spine container on
            // top of it, then recolour the pinned bar and fade its bottom edge into the page.
            coverSibling(decor, ctx, "top_menu_image", MINE_OVERLAY_TAG, colors, enabled, true,
                    null, 0);
            tint(decor, ctx, "mine_top_menu_layout", colors, enabled);
            fade(decor, ctx, "mine_top_menu_layout", pageBackground, enabled);
        } catch (Throwable error) {
            Log.w(TAG, "Top bar unify failed: " + error.getClass().getSimpleName());
        }
    }

    /** Recolours {@code idName}'s own background, remembering the host's drawable first. */
    private static void tint(View root, Context ctx, String idName, int[] colors, boolean enabled) {
        View view = HostIds.find(root, ctx, idName);
        if (view == null) {
            return;
        }
        if (!enabled) {
            Drawable saved = SAVED_BACKGROUNDS.remove(view);
            APPLIED_BACKGROUNDS.remove(view);
            if (saved != null) {
                view.setBackground(saved);
            }
            return;
        }
        Drawable applied = APPLIED_BACKGROUNDS.get(view);
        if (applied != null && view.getBackground() == applied) {
            return;
        }
        if (!SAVED_BACKGROUNDS.containsKey(view)) {
            SAVED_BACKGROUNDS.put(view, view.getBackground());
        }
        GradientDrawable gradient =
                new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        view.setBackground(gradient);
        APPLIED_BACKGROUNDS.put(view, gradient);
    }

    /**
     * Covers {@code idName} with a sibling drawn directly above it.
     *
     * @param parentHeightFallback measure the parent instead of the target when the target has no
     *                             usable height yet, for wrap_content artwork that has not loaded.
     * @param maskBelowId          id whose bottom edge anchors a fade into the page colour, or
     *                             {@code null} for a plain gradient.
     * @return whether an overlay is in place.
     */
    private static boolean coverSibling(View root, Context ctx, String idName, String tag,
                                        int[] colors, boolean enabled, boolean parentHeightFallback,
                                        String maskBelowId, int pageBackground) {
        View target = HostIds.find(root, ctx, idName);
        if (target == null || !(target.getParent() instanceof ViewGroup)) {
            return false;
        }
        ViewGroup parent = (ViewGroup) target.getParent();
        View existing = parent.findViewWithTag(tag);
        if (!enabled) {
            if (existing != null) {
                OVERLAY_KEYS.remove(existing);
                parent.removeView(existing);
            }
            return false;
        }
        int height = target.getHeight();
        if (height <= 0) {
            ViewGroup.LayoutParams lp = target.getLayoutParams();
            if (lp != null && lp.height > 0) {
                height = lp.height;
            }
        }
        if (height <= 0 && parentHeightFallback) {
            height = parent.getHeight();
        }
        if (height <= 0) {
            return false;
        }

        int maskStart = -1;
        int maskEnd = -1;
        if (maskBelowId != null) {
            View anchor = HostIds.find(parent, ctx, maskBelowId);
            if (anchor != null) {
                int bottom = bottomWithin(anchor, parent);
                float density = ctx.getResources().getDisplayMetrics().density;
                int start = bottom - Math.round(density * SHELF_MASK_START_DP);
                int end = bottom - Math.round(density * SHELF_MASK_END_DP);
                if (bottom > 0 && start >= 0 && end > start && end <= height) {
                    maskStart = start;
                    maskEnd = end;
                }
            }
        }

        String key = height + "/" + maskStart + "/" + maskEnd + "/" + colors[0];
        if (existing != null) {
            resize(existing, height);
            if (key.equals(OVERLAY_KEYS.get(existing))) {
                return true;
            }
            existing.setBackground(overlayDrawable(colors, pageBackground, height, maskStart, maskEnd));
            OVERLAY_KEYS.put(existing, key);
            return true;
        }
        View next = new View(ctx);
        prepare(next);
        next.setTag(tag);
        next.setBackground(overlayDrawable(colors, pageBackground, height, maskStart, maskEnd));
        OVERLAY_KEYS.put(next, key);
        parent.addView(next, parent.indexOfChild(target) + 1, topAligned(parent, height));
        return true;
    }

    private static Drawable overlayDrawable(int[] colors, int pageBackground, int height,
                                            int maskStart, int maskEnd) {
        GradientDrawable gradient =
                new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colors);
        if (maskStart < 0) {
            return gradient;
        }
        GradientDrawable mask = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {pageBackground, pageBackground, pageBackground});
        mask.setColors(
                new int[] {pageBackground & 0x00FFFFFF, pageBackground, pageBackground},
                new float[] {maskStart / (float) height, maskEnd / (float) height, 1f});
        return new LayerDrawable(new Drawable[] {gradient, mask});
    }

    /** {@code view}'s bottom edge expressed in {@code ancestor}'s coordinate space, or -1. */
    private static int bottomWithin(View view, ViewGroup ancestor) {
        int bottom = view.getBottom();
        ViewParent parent = view.getParent();
        while (parent != null && parent != ancestor) {
            if (!(parent instanceof View)) {
                return -1;
            }
            View step = (View) parent;
            bottom += step.getTop() - step.getScrollY();
            parent = step.getParent();
        }
        return parent == ancestor ? bottom : -1;
    }

    private static void fade(View root, Context ctx, String idName, int pageBackground, boolean enabled) {
        View found = HostIds.find(root, ctx, idName);
        if (!(found instanceof ViewGroup)) {
            return;
        }
        ViewGroup group = (ViewGroup) found;
        View existing = group.findViewWithTag(FADE_TAG);
        if (!enabled) {
            if (existing != null) {
                group.removeView(existing);
            }
            return;
        }
        if (existing != null) {
            return;
        }
        View next = new View(ctx);
        prepare(next);
        next.setTag(FADE_TAG);
        next.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[] {pageBackground & 0x00FFFFFF, pageBackground}));
        int height = Math.max(1, Math.round(
                ctx.getResources().getDisplayMetrics().density * FADE_HEIGHT_DP));
        group.addView(next, bottomAligned(group, height));
    }

    private static void resize(View view, int heightPx) {
        ViewGroup.LayoutParams lp = view.getLayoutParams();
        if (lp != null && lp.height != heightPx) {
            lp.height = heightPx;
            view.setLayoutParams(lp);
        }
    }

    private static ViewGroup.LayoutParams topAligned(ViewGroup parent, int heightPx) {
        if (parent instanceof RelativeLayout) {
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
            lp.addRule(RelativeLayout.ALIGN_PARENT_TOP);
            return lp;
        }
        if (parent instanceof FrameLayout) {
            return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx,
                    Gravity.TOP);
        }
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
    }

    private static ViewGroup.LayoutParams bottomAligned(ViewGroup parent, int heightPx) {
        if (parent instanceof RelativeLayout) {
            RelativeLayout.LayoutParams lp = new RelativeLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
            lp.addRule(RelativeLayout.ALIGN_PARENT_BOTTOM);
            return lp;
        }
        if (parent instanceof FrameLayout) {
            return new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx,
                    Gravity.BOTTOM);
        }
        return new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, heightPx);
    }

    private static void prepare(View view) {
        view.setClickable(false);
        view.setFocusable(false);
        view.setFocusableInTouchMode(false);
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }
}
