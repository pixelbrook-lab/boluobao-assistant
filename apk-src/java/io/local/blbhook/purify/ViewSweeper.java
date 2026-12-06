package io.local.blbhook.purify;

import android.app.Activity;
import android.content.Context;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Reversible, page-scoped view purifier for {@code com.sfacg}.
 * Every mutated view's original visibility / layout height / margin / background is preserved
 * so toggling any switch off immediately restores the host UI without restarting the app.
 */
public final class ViewSweeper {
    private static final String TAG = "BLBHook";
    private static final int MAX_DEPTH = 32;
    private static final int MAX_NODES = 16000;
    private static final long DEBOUNCE_MS = 32L;

    private static final String ACT_MAIN = "com.sf.ui.main.MainActivity";
    private static final String ACT_MAIN_DY = "com.dy.sf.ui.main.MainActivity";
    private static final String ACT_DETAIL = "com.sf.ui.novel.detail.NovelDetailListActivity";
    private static final String ACT_DETAIL_CHAT = "com.dy.sf.ui.chat.novel.detail.ChatNovelDetailActivity";
    private static final String ACT_READER = "com.sf.ui.novel.reader.ReaderActivity";
    private static final String ACT_READER_MAIN = "com.sf.view.activity.ReaderMainActivity";
    private static final String ACT_READER_CHAT = "com.dy.sf.ui.chat.novel.reader.ChatNovelReaderActivity";
    private static final String ACT_SEARCH = "com.sf.ui.search.SearchActivity";
    private static final String ACT_SEARCH_BOOKLIST = "com.sf.ui.search.SearchBookListActivity";
    private static final String ACT_SEARCH_DY = "com.dy.sf.ui.search.SearchActivity";

    private enum Mode {
        GONE,
        INVISIBLE,
        COLLAPSE_HEIGHT
    }

    private static final class SpacerOverride {
        final int heightPx;
        final boolean night;
        final float elevationPx;

        SpacerOverride(int heightPx, boolean night, float elevationPx) {
            this.heightPx = heightPx;
            this.night = night;
            this.elevationPx = elevationPx;
        }
    }

    private static final class HideEntry {
        final Mode mode;
        final String ruleKey;

        HideEntry(Mode mode, String ruleKey) {
            this.mode = mode;
            this.ruleKey = ruleKey;
        }
    }

    private static final class SavedState {
        final boolean visSaved;
        final int visibility;
        final boolean heightSaved;
        final int height;
        final boolean topMarginSaved;
        final int topMargin;
        final boolean marginSaved;
        final int bottomMargin;
        final boolean bgSaved;
        final Drawable background;
        final boolean alphaSaved;
        final float alpha;

        SavedState(boolean visSaved, int visibility, boolean heightSaved, int height,
                   boolean topMarginSaved, int topMargin,
                   boolean marginSaved, int bottomMargin,
                   boolean bgSaved, Drawable background,
                   boolean alphaSaved, float alpha) {
            this.visSaved = visSaved;
            this.visibility = visibility;
            this.heightSaved = heightSaved;
            this.height = height;
            this.topMarginSaved = topMarginSaved;
            this.topMargin = topMargin;
            this.marginSaved = marginSaved;
            this.bottomMargin = bottomMargin;
            this.bgSaved = bgSaved;
            this.background = background;
            this.alphaSaved = alphaSaved;
            this.alpha = alpha;
        }
    }

    private static final class Plan {
        final IdentityHashMap<View, HideEntry> hides = new IdentityHashMap<View, HideEntry>();
        final IdentityHashMap<View, Integer> bottomMargins = new IdentityHashMap<View, Integer>();
        final IdentityHashMap<View, SpacerOverride> headerSpacers = new IdentityHashMap<View, SpacerOverride>();
        final IdentityHashMap<View, Integer> heightOverrides = new IdentityHashMap<View, Integer>();
        final IdentityHashMap<View, Float> headerElevations = new IdentityHashMap<View, Float>();
        final Set<View> headerForegrounds = Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());
        final Set<View> headerBackgrounds = Collections.newSetFromMap(new IdentityHashMap<View, Boolean>());

        void hide(View v, Mode mode) {
            hide(v, mode, null);
        }

        void hide(View v, Mode mode, String ruleKey) {
            if (v == null) {
                return;
            }
            HideEntry existing = hides.get(v);
            if (existing == null || mode == Mode.COLLAPSE_HEIGHT
                    || (existing.mode == Mode.INVISIBLE && mode == Mode.GONE)) {
                hides.put(v, new HideEntry(mode, ruleKey != null ? ruleKey
                        : (existing != null ? existing.ruleKey : null)));
            } else if (existing.ruleKey == null && ruleKey != null) {
                hides.put(v, new HideEntry(existing.mode, ruleKey));
            }
        }

        void zeroBottomMargin(View v) {
            if (v != null && v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                bottomMargins.put(v, Integer.valueOf(0));
            }
        }

        void headerSpacer(View v, int heightPx, boolean night, float elevationPx) {
            if (v != null && heightPx > 0) {
                headerSpacers.put(v, new SpacerOverride(heightPx, night, elevationPx));
            }
        }

        void headerElevation(View v, float elevationPx) {
            if (v != null) {
                headerElevations.put(v, Float.valueOf(elevationPx));
            }
        }

        void headerForeground(View v) {
            if (v != null) {
                headerForegrounds.add(v);
            }
        }

        void headerBackground(View v) {
            if (v != null) {
                headerBackgrounds.add(v);
            }
        }

        void matchHeight(View v, int heightPx) {
            if (v != null && heightPx > 0) {
                heightOverrides.put(v, Integer.valueOf(heightPx));
            }
        }
    }

    private static final ViewSweeper INSTANCE = new ViewSweeper();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, SavedState> savedStates = new WeakHashMap<View, SavedState>();
    private final WeakHashMap<View, String> hiddenRuleKeys = new WeakHashMap<View, String>();
    private final WeakHashMap<View, HideEntry> inflatedHidden = new WeakHashMap<View, HideEntry>();
    private final WeakHashMap<Activity, Set<View>> touchedByActivity = new WeakHashMap<Activity, Set<View>>();
    private final WeakHashMap<Activity, IdentityHashMap<View, HideEntry>> activeHides =
            new WeakHashMap<Activity, IdentityHashMap<View, HideEntry>>();
    private final WeakHashMap<Activity, IdentityHashMap<View, SpacerOverride>> activeHeaderSpacers =
            new WeakHashMap<Activity, IdentityHashMap<View, SpacerOverride>>();
    private final WeakHashMap<Activity, IdentityHashMap<View, Integer>> activeHeightOverrides =
            new WeakHashMap<Activity, IdentityHashMap<View, Integer>>();
    private final WeakHashMap<Activity, IdentityHashMap<View, Float>> activeHeaderElevations =
            new WeakHashMap<Activity, IdentityHashMap<View, Float>>();
    private final WeakHashMap<Activity, Set<View>> activeHeaderForegrounds =
            new WeakHashMap<Activity, Set<View>>();
    private final WeakHashMap<Activity, Set<View>> activeHeaderBackgrounds =
            new WeakHashMap<Activity, Set<View>>();
    private final WeakHashMap<View, Float> savedHeaderElevations = new WeakHashMap<View, Float>();
    private final WeakHashMap<TextView, ColorStateList> savedHeaderTextColors =
            new WeakHashMap<TextView, ColorStateList>();
    private final WeakHashMap<ImageView, ColorStateList> savedHeaderImageTints =
            new WeakHashMap<ImageView, ColorStateList>();
    private final WeakHashMap<View, Integer> savedHeaderCustomTextColors =
            new WeakHashMap<View, Integer>();
    private final WeakHashMap<View, Method> headerCustomTextSetters = new WeakHashMap<View, Method>();
    private final WeakHashMap<Activity, Set<ViewGroup>> trackedRecyclers =
            new WeakHashMap<Activity, Set<ViewGroup>>();
    private final WeakHashMap<View, Boolean> cleanRecyclerChildren = new WeakHashMap<View, Boolean>();
    private final WeakHashMap<View, Integer> preDrawCancels = new WeakHashMap<View, Integer>();
    private final WeakHashMap<View, Long> lastTabSwitchAt = new WeakHashMap<View, Long>();
    private final WeakHashMap<View, Boolean> attachedObservers = new WeakHashMap<View, Boolean>();
    private final WeakHashMap<Activity, Runnable> pendingDebounced = new WeakHashMap<Activity, Runnable>();

    private volatile WeakReference<Activity> activeActivityRef = new WeakReference<Activity>(null);

    private ViewSweeper() {
    }

    public static ViewSweeper get() {
        return INSTANCE;
    }

    public void onActivityVisible(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!isSupportedActivity(activity.getClass().getName())) {
            return;
        }
        PopupBlocker.ensureReaderGuideIds(activity);
        activeActivityRef = new WeakReference<Activity>(activity);
        ensureObservers(activity);
        sweep(activity);
        scheduleDelayedSweeps(activity);
    }

    public void reapplyActive() {
        final Activity activity = activeActivityRef.get();
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    sweep(activity);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            task.run();
        } else {
            main.post(task);
        }
    }

    /**
     * Called synchronously from {@link LayoutTracker} as soon as a watched layout finishes inflating.
     * Collapses whole-item ad/promo RecyclerView roots before RecyclerView's first measure pass so
     * they never flash for even 1 frame or distort scroll offsets.
     */
    public void onWatchedLayoutInflated(View view, String layoutName) {
        if (view == null || layoutName == null || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        PurifyConfig cfg = PurifyConfig.shared();
        if (!cfg.isMasterEnabled()) {
            return;
        }
        String collapseRule = PurifySpec.collapseRuleForWatchedLayout(layoutName);
        if (collapseRule != null) {
            if (cfg.isEffective(collapseRule)) {
                applyImmediateHide(null, view, Mode.COLLAPSE_HEIGHT, collapseRule);
            }
            return;
        }
        if ("sf_item_recommend_hot_push".equals(layoutName)) {
            Context ctx = view.getContext();
            if (ctx == null) {
                return;
            }
            boolean hideTips = cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE);
            boolean hideWantLook = cfg.isEffective(PurifySpec.KEY_LIB_WANT_LOOK);
            if (hideTips || hideWantLook) {
                View tips = HostIds.find(view, ctx, "tips_cancel");
                if (tips != null) {
                    applyImmediateHide(null, tips, Mode.GONE,
                            hideTips ? PurifySpec.KEY_LIB_TIPS_BUBBLE : PurifySpec.KEY_LIB_WANT_LOOK);
                }
            }
            if (hideWantLook) {
                View titleRow = HostIds.find(view, ctx, "hot_push_title_layout");
                if (titleRow instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) titleRow;
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (isWantLookView(c)) {
                            applyImmediateHide(null, c, Mode.GONE, PurifySpec.KEY_LIB_WANT_LOOK);
                        }
                    }
                }
            }
        }
    }

    public static boolean isSupportedActivity(String name) {
        return ACT_MAIN.equals(name)
                || ACT_MAIN_DY.equals(name)
                || ACT_DETAIL.equals(name)
                || ACT_DETAIL_CHAT.equals(name)
                || ACT_READER.equals(name)
                || ACT_READER_MAIN.equals(name)
                || ACT_READER_CHAT.equals(name)
                || ACT_SEARCH.equals(name)
                || ACT_SEARCH_BOOKLIST.equals(name)
                || ACT_SEARCH_DY.equals(name);
    }

    private void scheduleDelayedSweeps(final Activity activity) {
        long[] delays = new long[] {120L, 450L, 1100L};
        for (int i = 0; i < delays.length; i++) {
            main.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!activity.isFinishing() && !activity.isDestroyed()) {
                        sweep(activity);
                    }
                }
            }, delays[i]);
        }
    }

    private void ensureObservers(final Activity activity) {
        Window window = activity.getWindow();
        final View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return;
        }
        if (Boolean.TRUE.equals(attachedObservers.get(decor))) {
            return;
        }
        attachedObservers.put(decor, Boolean.TRUE);
        final WeakReference<Activity> ref = new WeakReference<Activity>(activity);
        ViewTreeObserver vto = decor.getViewTreeObserver();
        vto.addOnGlobalLayoutListener(new ViewTreeObserver.OnGlobalLayoutListener() {
            @Override
            public void onGlobalLayout() {
                Activity host = ref.get();
                if (host == null || host.isFinishing() || host.isDestroyed()) {
                    return;
                }
                scheduleDebouncedSweep(host);
            }
        });
        // Zero-flash pre-draw enforcer: enforces hidden views AND synchronously catches newly
        // attached/rebound RecyclerView promo items before Canvas draw, cancelling a dirty frame
        // (bounded to 2 retries) so scrolling never flashes collapsed banners or tooltips.
        vto.addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
            @Override
            public boolean onPreDraw() {
                Activity host = ref.get();
                if (host != null && !host.isFinishing() && !host.isDestroyed()) {
                    boolean changed = enforceActiveHides(host);
                    changed |= enforceTrackedRecyclers(host);
                    enforceActiveHeaderSpacers(host);
                    enforceActiveHeightOverrides(host);
                    enforceActiveHeaderElevations(host);
                    enforceActiveHeaderForegrounds(host);
                    enforceActiveHeaderBackgrounds(host);
                    enforceLibraryStatusBar(host);
                    if (changed) {
                        Integer c = preDrawCancels.get(decor);
                        int count = c != null ? c.intValue() : 0;
                        if (count < 2) {
                            preDrawCancels.put(decor, Integer.valueOf(count + 1));
                            return false;
                        }
                    }
                    preDrawCancels.put(decor, Integer.valueOf(0));
                }
                return true;
            }
        });
    }

    private void enforceActiveHeightOverrides(Activity activity) {
        IdentityHashMap<View, Integer> heights = activeHeightOverrides.get(activity);
        if (heights == null || heights.isEmpty()) {
            return;
        }
        for (Map.Entry<View, Integer> entry : heights.entrySet()) {
            View v = entry.getKey();
            Integer target = entry.getValue();
            if (v == null || target == null) {
                continue;
            }
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != target.intValue()) {
                lp.height = target.intValue();
                v.setLayoutParams(lp);
            }
        }
    }

    private void enforceActiveHeaderSpacers(Activity activity) {
        IdentityHashMap<View, SpacerOverride> spacers = activeHeaderSpacers.get(activity);
        if (spacers == null || spacers.isEmpty()) {
            return;
        }
        for (Map.Entry<View, SpacerOverride> entry : spacers.entrySet()) {
            View v = entry.getKey();
            SpacerOverride spec = entry.getValue();
            if (v == null || spec == null) {
                continue;
            }
            if (v.getVisibility() != View.VISIBLE) {
                v.setVisibility(View.VISIBLE);
            }
            if (v.getAlpha() != 1f) {
                v.setAlpha(1f);
            }
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != spec.heightPx) {
                lp.height = spec.heightPx;
                v.setLayoutParams(lp);
            }
            Drawable bg = v.getBackground();
            if (!(bg instanceof HeaderBackdropDrawable)
                    || ((HeaderBackdropDrawable) bg).night != spec.night) {
                v.setBackground(new HeaderBackdropDrawable(spec.night));
            }
            if (v.getElevation() != spec.elevationPx) {
                v.setElevation(spec.elevationPx);
            }
        }
    }

    private void enforceActiveHeaderElevations(Activity activity) {
        IdentityHashMap<View, Float> elevations = activeHeaderElevations.get(activity);
        if (elevations == null) {
            return;
        }
        for (Map.Entry<View, Float> entry : elevations.entrySet()) {
            View v = entry.getKey();
            Float target = entry.getValue();
            if (v != null && target != null && v.getElevation() != target.floatValue()) {
                v.setElevation(target.floatValue());
            }
        }
    }

    private void enforceActiveHeaderForegrounds(Activity activity) {
        Set<View> views = activeHeaderForegrounds.get(activity);
        if (views == null) {
            return;
        }
        for (View v : views) {
            enforceHeaderForeground(v);
        }
    }

    private void enforceHeaderForeground(View v) {
        if (v instanceof TextView) {
            TextView text = (TextView) v;
            if (!savedHeaderTextColors.containsKey(text)) {
                savedHeaderTextColors.put(text, text.getTextColors());
            }
            if (text.getCurrentTextColor() != Color.WHITE) {
                text.setTextColor(Color.WHITE);
            }
            return;
        }
        if (v instanceof ImageView) {
            ImageView image = (ImageView) v;
            if (!savedHeaderImageTints.containsKey(image)) {
                savedHeaderImageTints.put(image, image.getImageTintList());
            }
            image.setImageTintList(ColorStateList.valueOf(Color.WHITE));
            return;
        }
        try {
            Method setter = headerCustomTextSetters.get(v);
            if (setter == null) {
                setter = v.getClass().getMethod("setTextColor", int.class);
                headerCustomTextSetters.put(v, setter);
            }
            if (!savedHeaderCustomTextColors.containsKey(v)) {
                int original = HostIds.color(v.getContext(), "index_search_tip");
                try {
                    Method getter = v.getClass().getMethod("getTextColor");
                    Object value = getter.invoke(v);
                    if (value instanceof Integer) {
                        original = ((Integer) value).intValue();
                    }
                } catch (Throwable ignored) {
                }
                savedHeaderCustomTextColors.put(v, Integer.valueOf(original));
            }
            setter.invoke(v, Integer.valueOf(Color.WHITE));
        } catch (Throwable ignored) {
        }
    }

    private void enforceActiveHeaderBackgrounds(Activity activity) {
        Set<View> views = activeHeaderBackgrounds.get(activity);
        if (views == null) {
            return;
        }
        for (View v : views) {
            SavedState state = savedStates.get(v);
            if (state != null && state.bgSaved && v.getBackground() != state.background) {
                v.setBackground(state.background);
            }
        }
    }

    private void enforceLibraryStatusBar(Activity activity) {
        IdentityHashMap<View, SpacerOverride> spacers = activeHeaderSpacers.get(activity);
        if (spacers == null || spacers.isEmpty()) {
            return;
        }
        boolean visible = false;
        for (View v : spacers.keySet()) {
            if (v != null && v.isShown()) {
                visible = true;
                break;
            }
        }
        if (!visible) {
            return;
        }
        Window window = activity.getWindow();
        if (window == null) {
            return;
        }
        if (window.getStatusBarColor() != Color.TRANSPARENT) {
            window.setStatusBarColor(Color.TRANSPARENT);
        }
        if (Build.VERSION.SDK_INT >= 30) {
            android.view.WindowInsetsController controller = window.getInsetsController();
            if (controller != null) {
                controller.setSystemBarsAppearance(0,
                        android.view.WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS);
            }
        } else {
            View decor = window.getDecorView();
            int flags = decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            if (flags != decor.getSystemUiVisibility()) {
                decor.setSystemUiVisibility(flags);
            }
        }
    }

    private boolean enforceActiveHides(Activity activity) {
        IdentityHashMap<View, HideEntry> hides = activeHides.get(activity);
        if (hides == null || hides.isEmpty()) {
            return false;
        }
        boolean changedAttached = false;
        for (Map.Entry<View, HideEntry> entry : hides.entrySet()) {
            View v = entry.getKey();
            HideEntry he = entry.getValue();
            if (v == null || he == null) {
                continue;
            }
            if (enforceSingleHide(v, he.mode) && v.isAttachedToWindow()) {
                changedAttached = true;
            }
        }
        return changedAttached;
    }

    private boolean enforceSingleHide(View v, Mode mode) {
        boolean changed = false;
        int targetVis = (mode == Mode.INVISIBLE) ? View.INVISIBLE : View.GONE;
        if (v.getVisibility() != targetVis) {
            v.setVisibility(targetVis);
            changed = true;
        }
        if (mode == Mode.COLLAPSE_HEIGHT) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null) {
                boolean lpChanged = false;
                if (lp.height != 0) {
                    lp.height = 0;
                    lpChanged = true;
                }
                if (lp instanceof ViewGroup.MarginLayoutParams) {
                    ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
                    if (mlp.topMargin != 0) {
                        mlp.topMargin = 0;
                        lpChanged = true;
                    }
                    if (mlp.bottomMargin != 0) {
                        mlp.bottomMargin = 0;
                        lpChanged = true;
                    }
                }
                if (lpChanged) {
                    v.setLayoutParams(lp);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private boolean applyImmediateHide(Activity activity, View v, Mode mode, String ruleKey) {
        if (v == null) {
            return false;
        }
        boolean collapse = (mode == Mode.COLLAPSE_HEIGHT);
        saveIfNeeded(v, true, collapse, collapse, collapse, false, false);
        if (ruleKey != null) {
            hiddenRuleKeys.put(v, ruleKey);
        }
        HideEntry entry = new HideEntry(mode, ruleKey);
        if (activity != null) {
            Set<View> touched = touchedByActivity.get(activity);
            if (touched == null) {
                touched = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
                touchedByActivity.put(activity, touched);
            }
            touched.add(v);
            IdentityHashMap<View, HideEntry> hides = activeHides.get(activity);
            if (hides == null) {
                hides = new IdentityHashMap<View, HideEntry>();
                activeHides.put(activity, hides);
            }
            hides.put(v, entry);
        } else {
            inflatedHidden.put(v, entry);
        }
        return enforceSingleHide(v, mode);
    }

    private void registerRecycler(Activity activity, ViewGroup rv) {
        if (activity == null || rv == null) {
            return;
        }
        Set<ViewGroup> set = trackedRecyclers.get(activity);
        if (set == null) {
            set = Collections.newSetFromMap(new WeakHashMap<ViewGroup, Boolean>());
            trackedRecyclers.put(activity, set);
        }
        set.add(rv);
    }

    private boolean enforceTrackedRecyclers(Activity activity) {
        Set<ViewGroup> recyclers = trackedRecyclers.get(activity);
        if (recyclers == null || recyclers.isEmpty()) {
            return false;
        }
        PurifyConfig cfg = PurifyConfig.shared();
        if (!cfg.isMasterEnabled()) {
            return false;
        }
        boolean hideCarousel = cfg.isEffective(PurifySpec.KEY_LIB_CAROUSEL);
        boolean hideAct = cfg.isEffective(PurifySpec.KEY_LIB_ACT_BANNER);
        boolean hideTags = cfg.isEffective(PurifySpec.KEY_LIB_HOT_TAGS);
        boolean hideTips = cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE);
        boolean hideWantLook = cfg.isEffective(PurifySpec.KEY_LIB_WANT_LOOK);
        boolean hideFeedPromo = cfg.isEffective(PurifySpec.KEY_FEED_PROMO_CARDS);
        boolean hideTicker = cfg.isEffective(PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);

        int idAdView = HostIds.id(activity, "ad_view");
        int idActImageList = HostIds.id(activity, "actImageList");
        int idContestsTitle = HostIds.id(activity, "contests_title");
        int idSysTagsSec = HostIds.id(activity, "systags_layout_section");
        int idTipsCancel = HostIds.id(activity, "tips_cancel");
        int idHotPushTitle = HostIds.id(activity, "hot_push_title_layout");
        int idLuckyDraw = HostIds.id(activity, "layoutLuckyDraw");
        int idDanmaku = HostIds.id(activity, "danmuku_item");

        boolean changed = false;
        for (ViewGroup rv : recyclers) {
            if (rv == null || !rv.isAttachedToWindow() || rv.getVisibility() != View.VISIBLE) {
                continue;
            }
            int count = rv.getChildCount();
            for (int i = 0; i < count; i++) {
                View child = rv.getChildAt(i);
                if (child == null || Boolean.TRUE.equals(cleanRecyclerChildren.get(child))) {
                    continue;
                }
                String layout = LayoutTracker.layoutOf(child);
                if (layout != null) {
                    String collapseRule = PurifySpec.collapseRuleForWatchedLayout(layout);
                    if (collapseRule != null) {
                        if (cfg.isEffective(collapseRule)) {
                            if (applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT, collapseRule)) {
                                changed = true;
                            }
                        }
                        continue;
                    }
                    if ("sf_item_recommend_hot_push".equals(layout)) {
                        if (enforceHotPushChild(activity, child, idTipsCancel, idHotPushTitle,
                                hideTips, hideWantLook)) {
                            changed = true;
                        }
                        continue;
                    }
                }

                // Fallback for items inflated before LayoutTracker attached or custom ViewHolders.
                boolean hasKnownPromo = false;
                if (idAdView != 0 && child.findViewById(idAdView) != null) {
                    hasKnownPromo = true;
                    if (hideCarousel && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_LIB_CAROUSEL)) {
                        changed = true;
                    }
                } else if ((idActImageList != 0 && child.findViewById(idActImageList) != null)
                        || (idContestsTitle != 0 && child.findViewById(idContestsTitle) != null)) {
                    hasKnownPromo = true;
                    if (hideAct && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_LIB_ACT_BANNER)) {
                        changed = true;
                    }
                } else if (idSysTagsSec != 0 && child.findViewById(idSysTagsSec) != null) {
                    hasKnownPromo = true;
                    if (hideTags && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_LIB_HOT_TAGS)) {
                        changed = true;
                    }
                } else if (idLuckyDraw != 0 && child.findViewById(idLuckyDraw) != null) {
                    hasKnownPromo = true;
                    if (hideFeedPromo && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_FEED_PROMO_CARDS)) {
                        changed = true;
                    }
                } else if (idDanmaku != 0 && child.findViewById(idDanmaku) != null) {
                    hasKnownPromo = true;
                    if (hideTicker && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_DETAIL_SUPPORTER_TICKER)) {
                        changed = true;
                    }
                } else if ((idTipsCancel != 0 && child.findViewById(idTipsCancel) != null)
                        || (idHotPushTitle != 0 && child.findViewById(idHotPushTitle) != null)) {
                    hasKnownPromo = true;
                    if (enforceHotPushChild(activity, child, idTipsCancel, idHotPushTitle,
                            hideTips, hideWantLook)) {
                        changed = true;
                    }
                }
                if (!hasKnownPromo) {
                    cleanRecyclerChildren.put(child, Boolean.TRUE);
                }
            }
        }
        return changed;
    }

    private boolean enforceHotPushChild(Activity activity, View child, int idTipsCancel,
                                        int idHotPushTitle, boolean hideTips, boolean hideWantLook) {
        boolean changed = false;
        if (hideTips || hideWantLook) {
            View tips = (idTipsCancel != 0) ? child.findViewById(idTipsCancel) : null;
            if (tips != null) {
                String rk = hideTips ? PurifySpec.KEY_LIB_TIPS_BUBBLE : PurifySpec.KEY_LIB_WANT_LOOK;
                if (applyImmediateHide(activity, tips, Mode.GONE, rk)) {
                    changed = true;
                }
            }
        }
        if (hideWantLook) {
            View titleRow = (idHotPushTitle != 0) ? child.findViewById(idHotPushTitle) : null;
            if (titleRow instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) titleRow;
                for (int j = 0; j < g.getChildCount(); j++) {
                    View c = g.getChildAt(j);
                    if (isWantLookView(c)) {
                        if (applyImmediateHide(activity, c, Mode.GONE, PurifySpec.KEY_LIB_WANT_LOOK)) {
                            changed = true;
                        }
                    }
                }
            }
        }
        return changed;
    }

    private static boolean isWantLookView(View view) {
        if (view == null) {
            return false;
        }
        String cls = view.getClass().getName();
        if (cls.endsWith(".RecommendEntryView")) {
            return true;
        }
        CharSequence desc = view.getContentDescription();
        return desc != null && "为我推荐".equals(desc.toString().trim());
    }

    private void scheduleDebouncedSweep(final Activity activity) {
        Runnable existing = pendingDebounced.get(activity);
        if (existing != null) {
            main.removeCallbacks(existing);
        }
        Runnable task = new Runnable() {
            @Override
            public void run() {
                pendingDebounced.remove(activity);
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    sweep(activity);
                }
            }
        };
        pendingDebounced.put(activity, task);
        main.postDelayed(task, DEBOUNCE_MS);
    }

    public void sweep(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return;
        }
        try {
            Plan plan = new Plan();
            PurifyConfig cfg = PurifyConfig.shared();
            if (cfg.isMasterEnabled()) {
                String name = activity.getClass().getName();
                if (ACT_MAIN.equals(name) || ACT_MAIN_DY.equals(name)) {
                    planMainActivity(activity, decor, cfg, plan);
                } else if (ACT_DETAIL.equals(name) || ACT_DETAIL_CHAT.equals(name)) {
                    planDetailActivity(activity, decor, cfg, plan);
                } else if (ACT_READER.equals(name) || ACT_READER_MAIN.equals(name) || ACT_READER_CHAT.equals(name)) {
                    planReaderActivity(activity, decor, cfg, plan);
                } else if (ACT_SEARCH.equals(name) || ACT_SEARCH_BOOKLIST.equals(name) || ACT_SEARCH_DY.equals(name)) {
                    planSearchActivity(activity, decor, cfg, plan);
                }
            }
            applyPlan(activity, plan, cfg);
        } catch (Throwable error) {
            Log.w(TAG, "View sweep failed: " + error.getClass().getSimpleName());
        }
    }

    private void planMainActivity(Activity ctx, View decor, PurifyConfig cfg, Plan plan) {
        // 1. Bottom navigation bar & bottom floating promo bars & overlay host
        if (cfg.isEffective(PurifySpec.KEY_POPUP_BOTTOM_BAR)) {
            plan.hide(HostIds.find(decor, ctx, "pushContainer"), Mode.GONE);
            plan.hide(HostIds.find(decor, ctx, "shelfPushContainer"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
            plan.hide(HostIds.find(decor, ctx, "pop_container"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_NAV_ENTIRE_BAR)) {
            plan.hide(HostIds.find(decor, ctx, "main_tab_layout"), Mode.GONE);
            plan.hide(HostIds.find(decor, ctx, "diy_main_tab_layout"), Mode.GONE);
            plan.zeroBottomMargin(HostIds.find(decor, ctx, "flContentContainer"));
        } else {
            if (cfg.isEffective(PurifySpec.KEY_NAV_CENTER_ACT)) {
                plan.hide(HostIds.find(decor, ctx, "main_center_image"), Mode.GONE);
                plan.hide(HostIds.find(decor, ctx, "main_tab_center"), Mode.GONE);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_SHELF)) {
                plan.hide(HostIds.find(decor, ctx, "main_tab_container1"), Mode.GONE);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_LIBRARY)) {
                plan.hide(HostIds.find(decor, ctx, "main_tab_container2"), Mode.GONE);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_COMMUNITY)) {
                plan.hide(HostIds.find(decor, ctx, "main_tab_container3"), Mode.GONE);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_MINE)) {
                plan.hide(HostIds.find(decor, ctx, "main_tab_container5"), Mode.GONE);
            }
        }

        // 2. Shelf fragment
        View shelfRoot = findSubtreeByLayoutOrId(decor, ctx, "sf_fragment_shelf", "shelf_title_view");
        if (shelfRoot != null) {
            planShelf(ctx, shelfRoot, cfg, plan);
        }

        // 3. Library fragment
        View libRoot = findSubtreeByLayoutOrId(decor, ctx, "sf_fragment_library", "rlt_top_layout_wrap");
        if (libRoot != null) {
            planLibrary(ctx, libRoot, cfg, plan);
        }

        // 4. Mine fragment (prefer scroll_content / sf_fragment_mine so top & list are both covered)
        View mineRoot = findMineRoot(decor, ctx);
        if (mineRoot != null) {
            planMine(ctx, mineRoot, cfg, plan);
        }

        // 5. Community / 菠萝圈 fragment
        View feedRoot = findSubtreeByLayoutOrId(decor, ctx, "sf_fragment_feed_view_page", "dynamics_write");
        if (feedRoot != null) {
            planFeed(ctx, feedRoot, cfg, plan);
        }
    }

    private View findMineRoot(View decor, Context ctx) {
        View byLayout = findSubtreeByLayoutOrId(decor, ctx, "sf_fragment_mine", "scroll_content");
        if (byLayout != null && HostIds.find(byLayout, ctx, "my_setting_layout") != null) {
            return byLayout;
        }
        View setting = HostIds.find(decor, ctx, "my_setting_layout");
        if (setting == null) {
            setting = HostIds.find(decor, ctx, "day_night_layout");
        }
        if (setting == null) {
            return null;
        }
        int scrollId = HostIds.id(ctx, "scroll_content");
        View cur = setting;
        for (int i = 0; i < 8 && cur.getParent() instanceof View; i++) {
            cur = (View) cur.getParent();
            if (scrollId != 0 && cur.getId() == scrollId) {
                return cur;
            }
        }
        return cur;
    }

    private void planShelf(Context ctx, View shelfRoot, PurifyConfig cfg, Plan plan) {
        boolean hideEdit = cfg.isEffective(PurifySpec.KEY_SHELF_EDIT_PUSH);
        boolean hideWant = cfg.isEffective(PurifySpec.KEY_SHELF_WANT_LOOK);
        boolean hideSign = cfg.isEffective(PurifySpec.KEY_SHELF_SIGN_BTN);

        View cover = HostIds.find(shelfRoot, ctx, "top_recommend_cover");
        View want = HostIds.find(shelfRoot, ctx, "wantlookLayout");
        View sign = HostIds.find(shelfRoot, ctx, "sign_container");
        View sticky = HostIds.find(shelfRoot, ctx, "stickyMarginView");

        if (hideEdit && hideWant && hideSign) {
            View promoRel = (cover != null && cover.getParent() instanceof View)
                    ? (View) cover.getParent() : null;
            if (promoRel != null) {
                plan.hide(promoRel, Mode.COLLAPSE_HEIGHT);
                View promoWrap = (promoRel.getParent() instanceof View)
                        ? (View) promoRel.getParent() : null;
                if (promoWrap != null
                        && HostIds.find(promoWrap, ctx, "stickyMarginView") == null
                        && HostIds.find(promoWrap, ctx, "pocket_scroll_layout") == null) {
                    plan.hide(promoWrap, Mode.COLLAPSE_HEIGHT);
                }
            }
            hideIds(ctx, shelfRoot, plan, Mode.GONE,
                    "top_recommend_cover", "tvPush", "push_edit_cmt", "push_editor_cmt_content",
                    "push_novel_name", "push_novel_name2", "wantlookLayout", "sign_container");
            plan.hide(want, Mode.GONE);
            plan.hide(sign, Mode.GONE);
            plan.hide(sticky, Mode.COLLAPSE_HEIGHT);
        } else {
            if (hideEdit) {
                plan.hide(cover, hideSign ? Mode.GONE : Mode.INVISIBLE);
                hideIds(ctx, shelfRoot, plan, Mode.GONE,
                        "tvPush", "push_edit_cmt", "push_editor_cmt_content",
                        "push_novel_name", "push_novel_name2");
            }
            if (hideWant) {
                plan.hide(want, Mode.GONE);
            }
            if (hideSign) {
                plan.hide(sign, Mode.GONE);
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_TIPS_BAR)) {
            plan.hide(HostIds.find(shelfRoot, ctx, "layoutTips"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_TOP_BG)) {
            plan.hide(HostIds.find(shelfRoot, ctx, "top_action_bg_image_view"), Mode.INVISIBLE);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_POCKETS)) {
            plan.hide(HostIds.find(shelfRoot, ctx, "pocket_scroll_layout"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_FILTER)) {
            plan.hide(HostIds.find(shelfRoot, ctx, "shelfFilter"), Mode.GONE);
        }
    }

    private void planLibrary(final Activity ctx, View libRoot, final PurifyConfig cfg, final Plan plan) {
        final boolean hideTabsAll = cfg.isEffective(PurifySpec.KEY_LIB_TABS);
        final boolean hideTabNovel = cfg.isEffective(PurifySpec.KEY_LIB_TAB_NOVEL);
        final boolean hideTabComic = cfg.isEffective(PurifySpec.KEY_LIB_TAB_COMIC);
        final boolean hideTabAudio = cfg.isEffective(PurifySpec.KEY_LIB_TAB_AUDIO);
        final boolean hideTabShort = cfg.isEffective(PurifySpec.KEY_LIB_TAB_SHORT);
        final boolean hideDianya = cfg.isEffective(PurifySpec.KEY_LIB_DIANYA);
        final boolean hideSearch = cfg.isEffective(PurifySpec.KEY_LIB_SEARCH);
        final boolean hideHistory = cfg.isEffective(PurifySpec.KEY_LIB_HISTORY);

        boolean effectiveHideTabs = hideTabsAll;
        View tlTab = HostIds.find(libRoot, ctx, "tl_tab");
        if (!hideTabsAll && tlTab instanceof ViewGroup
                && (hideTabNovel || hideTabComic || hideTabAudio || hideTabShort)) {
            ViewGroup tabGroup = (ViewGroup) tlTab;
            if (tabGroup.getChildCount() > 0 && tabGroup.getChildAt(0) instanceof ViewGroup) {
                ViewGroup strip = (ViewGroup) tabGroup.getChildAt(0);
                int totalTabs = strip.getChildCount();
                int hiddenTabs = 0;
                boolean selectedWasHidden = false;
                View firstVisibleTab = null;
                for (int i = 0; i < totalTabs; i++) {
                    View tabView = strip.getChildAt(i);
                    if (tabView == null) {
                        continue;
                    }
                    String label = extractFirstText(tabView);
                    boolean shouldHide = ("轻小说".equals(label) && hideTabNovel)
                            || ("漫画".equals(label) && hideTabComic)
                            || ("有声".equals(label) && hideTabAudio)
                            || ("短篇".equals(label) && hideTabShort);
                    if (shouldHide) {
                        plan.hide(tabView, Mode.GONE);
                        hiddenTabs++;
                        if (tabView.isSelected()) {
                            selectedWasHidden = true;
                        }
                    } else if (firstVisibleTab == null) {
                        firstVisibleTab = tabView;
                    }
                }
                if (totalTabs > 0 && hiddenTabs >= totalTabs) {
                    effectiveHideTabs = true;
                } else if (selectedWasHidden && firstVisibleTab != null) {
                    scheduleSafeTabSwitch(tlTab, firstVisibleTab);
                }
            }
        }

        final boolean hideAllTop = effectiveHideTabs && hideDianya && hideSearch && hideHistory;

        if (effectiveHideTabs && hideDianya) {
            plan.hide(HostIds.find(libRoot, ctx, "rlt_top_layout_wrap"), Mode.GONE);
        } else {
            if (effectiveHideTabs) {
                plan.hide(tlTab, Mode.GONE);
            }
            if (hideDianya) {
                plan.hide(HostIds.find(libRoot, ctx, "dianya_enter"), Mode.GONE);
            }
        }
        if (hideSearch) {
            plan.hide(HostIds.find(libRoot, ctx, "search_layout"), Mode.GONE);
        }
        if (hideHistory) {
            plan.hide(HostIds.find(libRoot, ctx, "reader_history_icon"), Mode.GONE);
        }
        if (hideAllTop) {
            hideIds(ctx, libRoot, plan, Mode.GONE,
                    "rlt_title", "viewSpace", "rlt_space_layout1", "diy_main_bg", "white_margin_layout");
        }

        if (cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE)) {
            hideIds(ctx, libRoot, plan, Mode.GONE, "announcementView", "guild_shuku_chat_tip");
        }
        if (cfg.isEffective(PurifySpec.KEY_LIB_FIRST_REG)) {
            plan.hide(HostIds.find(libRoot, ctx, "firstRegRewardFlower"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_LIB_QUICK_NAV)) {
            hideIds(ctx, libRoot, plan, Mode.GONE, "action_to_list_content", "llt_info_head_action_layout");
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
            plan.hide(HostIds.find(libRoot, ctx, "pop_container"), Mode.GONE);
        }

        final boolean hideCarousel = cfg.isEffective(PurifySpec.KEY_LIB_CAROUSEL);
        if (hideCarousel && !hideAllTop) {
            View rltSpace = HostIds.find(libRoot, ctx, "rlt_space_layout");
            if (rltSpace != null) {
                int headerHeight = computeLibraryHeaderHeight(ctx, libRoot);
                boolean night = isNight(ctx);
                float density = ctx.getResources().getDisplayMetrics().density;
                float backdropElevation = density * 4f;
                plan.headerSpacer(rltSpace, headerHeight, night, backdropElevation);
                hideIds(ctx, libRoot, plan, Mode.GONE,
                        "nomal_status_bar", "viewSpace", "diy_main_bg", "white_margin_layout");
                View scrollBackdrop = HostIds.find(libRoot, ctx, "rlt_space_layout1");
                plan.headerSpacer(scrollBackdrop, headerHeight, night, backdropElevation);

                View titleLayout = HostIds.find(libRoot, ctx, "title_layout");
                plan.headerElevation(titleLayout, density * 6f);
                if (titleLayout != null) {
                    walkTree(titleLayout, new NodeVisitor() {
                        @Override
                        public void visit(View view) {
                            if (view instanceof TextView) {
                                plan.headerForeground(view);
                            }
                        }
                    });
                }
                plan.headerForeground(HostIds.find(libRoot, ctx, "search_marquee_view"));
                plan.headerForeground(HostIds.find(libRoot, ctx, "search_img"));
                plan.headerForeground(HostIds.find(libRoot, ctx, "iv_stackroom_history"));
                plan.headerBackground(HostIds.find(libRoot, ctx, "search_layout"));
                plan.headerBackground(HostIds.find(libRoot, ctx, "reader_history_icon"));
            }
        }

        final int idAdView = HostIds.id(ctx, "ad_view");
        final int idActImageList = HostIds.id(ctx, "actImageList");
        final int idSysTagsSec = HostIds.id(ctx, "systags_layout_section");
        final int idTipsCancel = HostIds.id(ctx, "tips_cancel");
        final int idContestsTitle = HostIds.id(ctx, "contests_title");
        final boolean hideAct = cfg.isEffective(PurifySpec.KEY_LIB_ACT_BANNER);
        final boolean hideTags = cfg.isEffective(PurifySpec.KEY_LIB_HOT_TAGS);
        final boolean hideTips = cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE);
        final boolean hideWantLook = cfg.isEffective(PurifySpec.KEY_LIB_WANT_LOOK);

        walkTree(libRoot, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (layout != null) {
                    String collapseRule = PurifySpec.collapseRuleForWatchedLayout(layout);
                    if (collapseRule != null && cfg.isEffective(collapseRule)) {
                        plan.hide(view, Mode.COLLAPSE_HEIGHT, collapseRule);
                        return;
                    }
                }
                if (hideWantLook && isWantLookView(view)) {
                    plan.hide(view, Mode.GONE, PurifySpec.KEY_LIB_WANT_LOOK);
                    return;
                }
                int vid = view.getId();
                if (vid != View.NO_ID) {
                    if (hideCarousel && vid == idAdView) {
                        plan.hide(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_LIB_CAROUSEL);
                    } else if (hideAct && (vid == idActImageList || vid == idContestsTitle)) {
                        plan.hide(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_LIB_ACT_BANNER);
                    } else if (hideTags && vid == idSysTagsSec) {
                        plan.hide(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_LIB_HOT_TAGS);
                    } else if ((hideTips || hideWantLook) && vid == idTipsCancel) {
                        plan.hide(view, Mode.GONE,
                                hideTips ? PurifySpec.KEY_LIB_TIPS_BUBBLE : PurifySpec.KEY_LIB_WANT_LOOK);
                    }
                }
            }
        });
    }

    private int computeLibraryHeaderHeight(Context ctx, View libRoot) {
        float density = ctx.getResources().getDisplayMetrics().density;
        int padPx = Math.round(density * 10f);
        View statusBar = HostIds.find(libRoot, ctx, "action_mystatebar");
        View rltTitle = HostIds.find(libRoot, ctx, "rlt_title");
        View whiteMargin = HostIds.find(libRoot, ctx, "white_margin_layout");
        View titleLayout = HostIds.find(libRoot, ctx, "title_layout");

        int statusH = statusBar != null ? statusBar.getHeight() : 0;
        int titleH = rltTitle != null ? rltTitle.getHeight() : 0;
        if (titleH > 0 && whiteMargin != null && whiteMargin.getVisibility() == View.VISIBLE) {
            int wmH = whiteMargin.getHeight();
            if (wmH > 0 && titleH > wmH) {
                titleH -= wmH;
            }
        }
        if (statusH > 0 && titleH > 0) {
            return statusH + titleH + padPx;
        }
        if (titleH > 0) {
            return getStatusBarHeight(ctx) + titleH + padPx;
        }
        if (titleLayout != null && titleLayout.getHeight() > 0) {
            int h = titleLayout.getHeight();
            View quickNav = HostIds.find(titleLayout, ctx, "action_to_list_content");
            if (quickNav != null && quickNav.getVisibility() == View.VISIBLE && h > quickNav.getHeight()) {
                h -= quickNav.getHeight();
            }
            View ann = HostIds.find(titleLayout, ctx, "announcementView");
            if (ann != null && ann.getVisibility() == View.VISIBLE && h > ann.getHeight()) {
                h -= ann.getHeight();
            }
            return h + padPx;
        }
        return getStatusBarHeight(ctx) + Math.round(density * 102f) + padPx;
    }

    private static int getStatusBarHeight(Context ctx) {
        try {
            int resId = ctx.getResources().getIdentifier("status_bar_height", "dimen", "android");
            if (resId != 0) {
                int px = ctx.getResources().getDimensionPixelSize(resId);
                if (px > 0) {
                    return px;
                }
            }
        } catch (Throwable ignored) {
        }
        return Math.round(ctx.getResources().getDisplayMetrics().density * 32f);
    }

    private static String extractFirstText(View root) {
        if (root == null) {
            return "";
        }
        if (root instanceof TextView) {
            CharSequence cs = ((TextView) root).getText();
            return cs != null ? cs.toString().trim() : "";
        }
        if (root instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) root;
            for (int i = 0; i < g.getChildCount(); i++) {
                String text = extractFirstText(g.getChildAt(i));
                if (!text.isEmpty()) {
                    return text;
                }
            }
        }
        return "";
    }

    private void scheduleSafeTabSwitch(View tlTab, final View targetTab) {
        long now = SystemClock.uptimeMillis();
        Long last = lastTabSwitchAt.get(tlTab);
        if (last != null && now - last.longValue() < 250L) {
            return;
        }
        lastTabSwitchAt.put(tlTab, Long.valueOf(now));
        main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    if (targetTab.isAttachedToWindow()
                            && targetTab.getVisibility() == View.VISIBLE
                            && !targetTab.isSelected()) {
                        targetTab.performClick();
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private void planMine(Context ctx, View mineRoot, PurifyConfig cfg, Plan plan) {
        if (cfg.isEffective(PurifySpec.KEY_MINE_AD_BANNER)) {
            plan.hide(HostIds.find(mineRoot, ctx, "adView"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_MEMBER_BANNER)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, "memberBenefitsLayout", "layout_member_banner");
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_LOTTERY)) {
            plan.hide(HostIds.find(mineRoot, ctx, "my_lottery_layout"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_TIPS_ART)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, "prop_list_tips_img", "gold_mall_tips_img",
                    "mall_has_new_tips_icon");
            // Anonymous direct ImageView child of top_menu_login_layout is ic_growup_intro (全新等级体系气泡)
            View loginHeader = HostIds.find(mineRoot, ctx, "top_menu_login_layout");
            if (loginHeader instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) loginHeader;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View child = g.getChildAt(i);
                    if (child != null && child.getId() == View.NO_ID
                            && child instanceof ImageView) {
                        plan.hide(child, Mode.GONE);
                    }
                }
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_AWARD_ROW)) {
            plan.hide(HostIds.find(mineRoot, ctx, "award_layout"), Mode.GONE);
            plan.hide(HostIds.find(mineRoot, ctx, "fuli_line"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_CHANGE_BTN)) {
            plan.hide(HostIds.find(mineRoot, ctx, "my_change_btn"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_PROMO_ROWS)) {
            plan.hide(HostIds.find(mineRoot, ctx, "llt_expand_menu"), Mode.GONE);
            plan.hide(HostIds.find(mineRoot, ctx, "my_expand_layout"), Mode.GONE);
            View awardLayout = HostIds.find(mineRoot, ctx, "award_layout");
            if (awardLayout != null && subtreeContainsAnyText(awardLayout, "无限冒险大陆", "萌神大赛")) {
                plan.hide(awardLayout, Mode.GONE);
            }
        }
    }

    private void planFeed(final Activity ctx, View feedRoot, PurifyConfig cfg, final Plan plan) {
        if (cfg.isEffective(PurifySpec.KEY_FEED_AUTHOR_REDPACKET)) {
            plan.hide(HostIds.find(feedRoot, ctx, "imgAuthorRedPacket"), Mode.GONE,
                    PurifySpec.KEY_FEED_AUTHOR_REDPACKET);
        }
        final boolean hidePromo = cfg.isEffective(PurifySpec.KEY_FEED_PROMO_CARDS);
        final boolean hideHotTopics = cfg.isEffective(PurifySpec.KEY_FEED_HOT_TOPICS);
        final int idBanner = HostIds.id(ctx, "banner");
        final int idBigReward = HostIds.id(ctx, "bigrewardLayout");
        final int idLuckyDraw = HostIds.id(ctx, "layoutLuckyDraw");
        final int idHotTopic = HostIds.id(ctx, "layoutHotTopic");

        walkTree(feedRoot, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (hidePromo && ("sf_feed_lucky_draw_item".equals(layout)
                        || "sf_item_feed_big_reward".equals(layout))) {
                    plan.hide(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_FEED_PROMO_CARDS);
                    return;
                }
                int vid = view.getId();
                if (vid != View.NO_ID) {
                    if (hidePromo && (vid == idBanner || vid == idBigReward)) {
                        plan.hide(view, Mode.GONE, PurifySpec.KEY_FEED_PROMO_CARDS);
                    } else if (hidePromo && vid == idLuckyDraw) {
                        plan.hide(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_FEED_PROMO_CARDS);
                    } else if (hideHotTopics && vid == idHotTopic) {
                        plan.hide(view, Mode.GONE, PurifySpec.KEY_FEED_HOT_TOPICS);
                    }
                }
            }
        });
    }

    private void planDetailActivity(Activity ctx, View decor, PurifyConfig cfg, final Plan plan) {
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_FLOAT_MASCOT)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "viewSwitcher", "layoutPushFlower", "webPushFlower", "webFlower");
        }
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_TIP)) {
            plan.hide(HostIds.find(decor, ctx, "guild_yuepiao"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_ACT_BANNERS)) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT,
                    "act_pushes_layout", "welfareProgressView", "memberFreeLayout");
        }
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_CARD_REWARD)) {
            hideIds(ctx, decor, plan, Mode.GONE, "card_reward_layout", "tv_discount_tip");
        }
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_HONOR_MARQUEE)) {
            plan.hide(HostIds.find(decor, ctx, "marqueeViewBox"), Mode.GONE);
        }
        if (cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "systags_layout", "tags_layout", "llt_bookdetail_noveltag");
        }

        final boolean hideRewardCard = cfg.isEffective(PurifySpec.KEY_DETAIL_REWARD_CARD);
        final boolean hideTicketCard = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_CARD);
        final boolean hideTicker = cfg.isEffective(PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
        final int idDanmaku = HostIds.id(ctx, "danmuku_item");

        walkTree(decor, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (hideTicker && "sf_detail_danmaku_item_layout".equals(layout)) {
                    plan.hide(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                    return;
                }
                if (hideTicker && view.getId() != View.NO_ID && view.getId() == idDanmaku) {
                    plan.hide(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                    return;
                }
                if ((hideRewardCard || hideTicketCard) && "sf_noveldetail_base_menu_layout".equals(layout)) {
                    handleDetailRewardTicketBlock(view, hideRewardCard, hideTicketCard, plan);
                    return;
                }
                if ((hideRewardCard || hideTicketCard) && view instanceof TextView) {
                    CharSequence cs = ((TextView) view).getText();
                    if (cs != null) {
                        String text = cs.toString().trim();
                        if ("去打赏".equals(text) || "去投票".equals(text)) {
                            View card = (view.getParent() instanceof View) ? (View) view.getParent() : null;
                            View row = findDetailBaseMenuRoot(card);
                            if (row != null) {
                                handleDetailRewardTicketBlock(row, hideRewardCard, hideTicketCard, plan);
                            } else if (card != null) {
                                if ("去打赏".equals(text) && hideRewardCard) {
                                    plan.hide(card, Mode.GONE);
                                } else if ("去投票".equals(text) && hideTicketCard) {
                                    plan.hide(card, Mode.GONE);
                                }
                            }
                        }
                    }
                }
            }
        });
    }

    private void handleDetailRewardTicketBlock(View root, boolean hideReward, boolean hideTicket, Plan plan) {
        if (hideReward && hideTicket) {
            plan.hide(root, Mode.COLLAPSE_HEIGHT);
            return;
        }
        if (hideReward) {
            View card = findCardByText(root, "去打赏");
            if (card != null) {
                plan.hide(card, Mode.GONE);
            }
        }
        if (hideTicket) {
            View card = findCardByText(root, "去投票");
            if (card != null) {
                plan.hide(card, Mode.GONE);
            }
        }
    }

    private View findDetailBaseMenuRoot(View card) {
        if (card == null) {
            return null;
        }
        ViewParent p1 = card.getParent();
        ViewParent p2 = p1 != null ? p1.getParent() : null;
        ViewParent p3 = p2 != null ? p2.getParent() : null;
        if (p3 instanceof View && p3.getParent() != null
                && p3.getParent().getClass().getName().contains("RecyclerView")) {
            return (View) p3;
        }
        if (p2 instanceof View) {
            return (View) p2;
        }
        return null;
    }

    private View findCardByText(View root, final String target) {
        final View[] found = new View[] {null};
        walkTree(root, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (found[0] != null) {
                    return;
                }
                if (view instanceof TextView) {
                    CharSequence cs = ((TextView) view).getText();
                    if (cs != null && target.equals(cs.toString().trim())) {
                        if (view.getParent() instanceof View) {
                            found[0] = (View) view.getParent();
                        }
                    }
                }
            }
        });
        return found[0];
    }

    private void planReaderActivity(Activity ctx, final View decor, PurifyConfig cfg, final Plan plan) {
        if (cfg.isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "reader_mark_layout", "rltShareGuide", "rltLongClickGuide", "rltDaShangGuide");
            final int idMaskFrame = HostIds.id(ctx, "reader_mask_frame");
            final int idReaderContainer = HostIds.id(ctx, "reader_container");
            final int idLayoutFrame = HostIds.id(ctx, "reader_layout_frame");
            final int idSinglePager = HostIds.id(ctx, "single_pager");
            final int idReaderRv = HostIds.id(ctx, "reader_recycler_view");
            walkTree(decor, new NodeVisitor() {
                @Override
                public void visit(View view) {
                    if ("blb_reader_fragment_menu_click_tips".equals(LayoutTracker.layoutOf(view))) {
                        plan.hide(view, Mode.GONE);
                        return;
                    }
                    if (PopupBlocker.isReaderGuideView(view)) {
                        View container = findReaderGuideOverlayContainer(
                                view, decor, idMaskFrame, idReaderContainer,
                                idLayoutFrame, idSinglePager, idReaderRv);
                        plan.hide(container != null ? container : view, Mode.GONE);
                    }
                }
            });
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_FLOAT_OP)) {
            hideIds(ctx, decor, plan, Mode.GONE, "layoutFunction", "imgFunction", "imgBadge");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_CARD_REWARD)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "card_reward_btn", "card_reward_gif", "card_reward_layout");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_ACT)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "act_push_layout", "webFlower", "cutFightFrameLayout");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_GOODS)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "hotGoodsListView", "hotGoodsListView2",
                    "hotGoodBanner", "hotGoodBanner2",
                    "iv_bottom_author_entry", "iv_bottom_author_entry1");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_RECS)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "guess_you_like", "guess_you_like2",
                    "fresh_new_list", "fresh_new_list2",
                    "baseListView", "baseListView2",
                    "bookListItem", "bookListItem2");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_SOCIAL)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "reader_share_tips", "reader_share_tips2",
                    "last_page_tips_image2", "last_page_tips_image2_2",
                    "social_recycler", "social_recycler_2");
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_ACTIONS)) {
            hideIds(ctx, decor, plan, Mode.GONE,
                    "ticket_btn", "ticket_btn2",
                    "pay_btn", "pay_btn2",
                    "cmt_btn", "cmt_btn2");
        }
    }

    private View findReaderGuideOverlayContainer(View guideView, View decor,
                                                 int idMaskFrame, int idReaderContainer,
                                                 int idLayoutFrame, int idSinglePager, int idReaderRv) {
        View best = guideView;
        View cur = guideView;
        for (int i = 0; i < 10 && cur != null; i++) {
            ViewParent p = cur.getParent();
            if (!(p instanceof View)) {
                break;
            }
            View parent = (View) p;
            int pid = parent.getId();
            if (parent == decor || pid == android.R.id.content
                    || (idReaderContainer != 0 && pid == idReaderContainer)) {
                break;
            }
            if (subtreeHasAnyId(parent, idLayoutFrame, idSinglePager, idReaderRv)) {
                break;
            }
            if (idMaskFrame != 0 && pid == idMaskFrame) {
                if (parent instanceof ViewGroup
                        && (((ViewGroup) parent).getChildCount() <= 1 || parent.hasOnClickListeners())) {
                    best = parent;
                } else {
                    best = cur;
                }
                break;
            }
            best = parent;
            cur = parent;
        }
        return best;
    }

    private static boolean subtreeHasAnyId(View root, int id1, int id2, int id3) {
        if (root == null) {
            return false;
        }
        if (id1 != 0 && root.findViewById(id1) != null) {
            return true;
        }
        if (id2 != 0 && root.findViewById(id2) != null) {
            return true;
        }
        return id3 != 0 && root.findViewById(id3) != null;
    }

    private void planSearchActivity(Activity ctx, View decor, PurifyConfig cfg, final Plan plan) {
        final boolean hideHotKeys = cfg.isEffective(PurifySpec.KEY_SEARCH_HOT_KEYS);
        final boolean hideHotRanks = cfg.isEffective(PurifySpec.KEY_SEARCH_HOT_RANKS);
        final boolean hideBanners = cfg.isEffective(PurifySpec.KEY_SEARCH_BANNERS_RECS);

        if (hideHotKeys) {
            plan.hide(HostIds.find(decor, ctx, "search_hot_layout_section"), Mode.COLLAPSE_HEIGHT);
        }
        if (hideHotRanks) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT,
                    "hot_novel_layout", "hot_comic_layout", "hot_album_layout", "hot_chat_novel_layout");
        }
        if (hideBanners) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT,
                    "adView", "search_book_list_hot_layout_section",
                    "flowLayoutRecommendBookList", "flowLayoutHotBookList");
        }

        walkTree(decor, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (layout == null) {
                    return;
                }
                if (hideHotKeys && "search_hot_key_header".equals(layout)) {
                    plan.hide(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_KEYS);
                } else if (hideHotRanks && "search_hot_word_header".equals(layout)) {
                    plan.hide(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_RANKS);
                } else if (hideBanners && ("item_search_book_list_banner".equals(layout)
                        || "item_search_book_list_recommend".equals(layout)
                        || "item_search_book_list_hot".equals(layout)
                        || "item_search_guess_like_layout".equals(layout))) {
                    plan.hide(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_BANNERS_RECS);
                }
            }
        });
    }

    private void applyPlan(Activity activity, Plan plan, PurifyConfig cfg) {
        Set<View> previous = touchedByActivity.get(activity);
        IdentityHashMap<View, HideEntry> prevHides = activeHides.get(activity);
        Set<View> nextTouched = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());

        // 0. Reconcile views collapsed at inflation time before any sweep saw them:
        // restore immediately if their rule or master switch was turned OFF.
        if (!inflatedHidden.isEmpty()) {
            List<View> inflatedSnapshot = new ArrayList<View>(inflatedHidden.keySet());
            for (int i = 0; i < inflatedSnapshot.size(); i++) {
                View v = inflatedSnapshot.get(i);
                if (v == null) {
                    continue;
                }
                HideEntry he = inflatedHidden.get(v);
                if (he == null) {
                    continue;
                }
                if (plan.hides.containsKey(v)) {
                    inflatedHidden.remove(v);
                    continue;
                }
                if (!cfg.isMasterEnabled()
                        || (he.ruleKey != null && !cfg.isEffective(he.ruleKey))) {
                    inflatedHidden.remove(v);
                    restore(v);
                }
            }
        }

        // 1. Apply hides
        for (Map.Entry<View, HideEntry> entry : plan.hides.entrySet()) {
            View v = entry.getKey();
            HideEntry he = entry.getValue();
            if (v == null || he == null) {
                continue;
            }
            nextTouched.add(v);
            boolean collapse = (he.mode == Mode.COLLAPSE_HEIGHT);
            saveIfNeeded(v, true, collapse, collapse, collapse, false, false);
            if (he.ruleKey != null) {
                hiddenRuleKeys.put(v, he.ruleKey);
            }
            enforceSingleHide(v, he.mode);
        }

        // 2. Apply branded header spacers (e.g. Library header backdrop when carousel hidden)
        for (Map.Entry<View, SpacerOverride> entry : plan.headerSpacers.entrySet()) {
            View v = entry.getKey();
            SpacerOverride spec = entry.getValue();
            if (v == null || spec == null) {
                continue;
            }
            nextTouched.add(v);
            saveIfNeeded(v, true, true, false, false, true, true);
            if (!savedHeaderElevations.containsKey(v)) {
                savedHeaderElevations.put(v, Float.valueOf(v.getElevation()));
            }
            if (v.getVisibility() != View.VISIBLE) {
                v.setVisibility(View.VISIBLE);
            }
            if (v.getAlpha() != 1f) {
                v.setAlpha(1f);
            }
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != spec.heightPx) {
                lp.height = spec.heightPx;
                v.setLayoutParams(lp);
            }
            Drawable bg = v.getBackground();
            if (!(bg instanceof HeaderBackdropDrawable)
                    || ((HeaderBackdropDrawable) bg).night != spec.night) {
                v.setBackground(new HeaderBackdropDrawable(spec.night));
            }
            if (v.getElevation() != spec.elevationPx) {
                v.setElevation(spec.elevationPx);
            }
        }

        for (Map.Entry<View, Float> entry : plan.headerElevations.entrySet()) {
            View v = entry.getKey();
            Float target = entry.getValue();
            if (v == null || target == null) {
                continue;
            }
            nextTouched.add(v);
            if (!savedHeaderElevations.containsKey(v)) {
                savedHeaderElevations.put(v, Float.valueOf(v.getElevation()));
            }
            if (v.getElevation() != target.floatValue()) {
                v.setElevation(target.floatValue());
            }
        }

        for (View v : plan.headerForegrounds) {
            if (v != null) {
                nextTouched.add(v);
                enforceHeaderForeground(v);
            }
        }

        for (View v : plan.headerBackgrounds) {
            if (v != null) {
                nextTouched.add(v);
                saveIfNeeded(v, false, false, false, false, true, false);
                SavedState state = savedStates.get(v);
                if (state != null && state.bgSaved && v.getBackground() != state.background) {
                    v.setBackground(state.background);
                }
            }
        }

        // 3. Apply height-only overrides
        for (Map.Entry<View, Integer> entry : plan.heightOverrides.entrySet()) {
            View v = entry.getKey();
            int targetHeight = entry.getValue().intValue();
            if (v == null) {
                continue;
            }
            nextTouched.add(v);
            saveIfNeeded(v, false, true, false, false, false, false);
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height != targetHeight) {
                lp.height = targetHeight;
                v.setLayoutParams(lp);
            }
        }

        // 4. Apply margin overrides
        for (Map.Entry<View, Integer> entry : plan.bottomMargins.entrySet()) {
            View v = entry.getKey();
            int targetMargin = entry.getValue().intValue();
            if (v == null || !(v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams)) {
                continue;
            }
            nextTouched.add(v);
            saveIfNeeded(v, false, false, false, true, false, false);
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
            if (mlp.bottomMargin != targetMargin) {
                mlp.bottomMargin = targetMargin;
                v.setLayoutParams(mlp);
            }
        }

        // 5. Restore previously mutated views no longer in the plan — EXCEPT detached/recycled
        // RecyclerView items whose owning rule is STILL enabled, so scrolling off-screen never
        // restores promo ViewHolders inside RecycledViewPool.
        if (previous != null) {
            for (View v : previous) {
                if (v == null) {
                    continue;
                }
                boolean stillHidden = plan.hides.containsKey(v);
                boolean stillSpacer = plan.headerSpacers.containsKey(v);
                boolean stillHeight = plan.heightOverrides.containsKey(v);
                boolean stillMargin = plan.bottomMargins.containsKey(v);
                boolean stillElevation = plan.headerElevations.containsKey(v);
                boolean stillForeground = plan.headerForegrounds.contains(v);
                boolean stillBackground = plan.headerBackgrounds.contains(v);
                if (!stillHidden && !stillSpacer && !stillHeight && !stillMargin
                        && !stillElevation && !stillForeground && !stillBackground) {
                    if (!v.isAttachedToWindow() && cfg.isMasterEnabled()) {
                        String rk = hiddenRuleKeys.get(v);
                        if (rk != null && cfg.isEffective(rk)) {
                            nextTouched.add(v);
                            HideEntry prevHe = prevHides != null ? prevHides.get(v) : null;
                            if (prevHe != null) {
                                plan.hides.put(v, prevHe);
                            }
                            continue;
                        }
                    }
                    restore(v);
                } else {
                    SavedState st = savedStates.get(v);
                    if (st != null) {
                        if (!stillHidden && !stillSpacer && st.visSaved) {
                            v.setVisibility(st.visibility);
                        }
                        if (!stillHidden && !stillSpacer && !stillHeight
                                && st.heightSaved && v.getLayoutParams() != null) {
                            ViewGroup.LayoutParams lp = v.getLayoutParams();
                            if (lp.height != st.height) {
                                lp.height = st.height;
                                v.setLayoutParams(lp);
                            }
                        }
                        if (!stillSpacer && st.bgSaved) {
                            v.setBackground(st.background);
                        }
                        if (!stillSpacer && st.alphaSaved && v.getAlpha() != st.alpha) {
                            v.setAlpha(st.alpha);
                        }
                        if (!stillHidden && !stillMargin
                                && v.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
                            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) v.getLayoutParams();
                            boolean mChanged = false;
                            if (st.topMarginSaved && mlp.topMargin != st.topMargin) {
                                mlp.topMargin = st.topMargin;
                                mChanged = true;
                            }
                            if (st.marginSaved && mlp.bottomMargin != st.bottomMargin) {
                                mlp.bottomMargin = st.bottomMargin;
                                mChanged = true;
                            }
                            if (mChanged) {
                                v.setLayoutParams(mlp);
                            }
                        }
                    }
                }
                if (!stillSpacer && !stillElevation) {
                    restoreHeaderElevation(v);
                }
                if (!stillForeground) {
                    restoreHeaderForeground(v);
                }
            }
        }

        touchedByActivity.put(activity, nextTouched);
        activeHides.put(activity, plan.hides);
        activeHeaderSpacers.put(activity, plan.headerSpacers);
        activeHeightOverrides.put(activity, plan.heightOverrides);
        activeHeaderElevations.put(activity, plan.headerElevations);
        activeHeaderForegrounds.put(activity, plan.headerForegrounds);
        activeHeaderBackgrounds.put(activity, plan.headerBackgrounds);
    }

    private void saveIfNeeded(View v, boolean needVis, boolean needHeight,
                              boolean needTopMargin, boolean needMargin,
                              boolean needBg, boolean needAlpha) {
        SavedState existing = savedStates.get(v);
        if (existing == null) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            int vis = needVis ? v.getVisibility() : View.VISIBLE;
            boolean hSaved = needHeight && lp != null;
            int h = hSaved ? lp.height : 0;
            boolean tmSaved = needTopMargin && lp instanceof ViewGroup.MarginLayoutParams;
            int tm = tmSaved ? ((ViewGroup.MarginLayoutParams) lp).topMargin : 0;
            boolean mSaved = needMargin && lp instanceof ViewGroup.MarginLayoutParams;
            int m = mSaved ? ((ViewGroup.MarginLayoutParams) lp).bottomMargin : 0;
            Drawable bg = needBg ? v.getBackground() : null;
            float alpha = needAlpha ? v.getAlpha() : 1f;
            savedStates.put(v, new SavedState(
                    needVis, vis, hSaved, h, tmSaved, tm, mSaved, m, needBg, bg, needAlpha, alpha));
            return;
        }
        if ((needVis && !existing.visSaved)
                || (needHeight && !existing.heightSaved)
                || (needTopMargin && !existing.topMarginSaved)
                || (needMargin && !existing.marginSaved)
                || (needBg && !existing.bgSaved)
                || (needAlpha && !existing.alphaSaved)) {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            boolean vSaved = existing.visSaved || needVis;
            int vis = existing.visSaved ? existing.visibility : (needVis ? v.getVisibility() : View.VISIBLE);
            boolean hSaved = existing.heightSaved || (needHeight && lp != null);
            int h = existing.heightSaved ? existing.height : (hSaved ? lp.height : 0);
            boolean tmSaved = existing.topMarginSaved || (needTopMargin && lp instanceof ViewGroup.MarginLayoutParams);
            int tm = existing.topMarginSaved ? existing.topMargin
                    : (tmSaved ? ((ViewGroup.MarginLayoutParams) lp).topMargin : 0);
            boolean mSaved = existing.marginSaved || (needMargin && lp instanceof ViewGroup.MarginLayoutParams);
            int m = existing.marginSaved ? existing.bottomMargin
                    : (mSaved ? ((ViewGroup.MarginLayoutParams) lp).bottomMargin : 0);
            boolean bgSaved = existing.bgSaved || needBg;
            Drawable bg = existing.bgSaved ? existing.background : (needBg ? v.getBackground() : null);
            boolean aSaved = existing.alphaSaved || needAlpha;
            float alpha = existing.alphaSaved ? existing.alpha : (needAlpha ? v.getAlpha() : 1f);
            savedStates.put(v, new SavedState(
                    vSaved, vis, hSaved, h, tmSaved, tm, mSaved, m, bgSaved, bg, aSaved, alpha));
        }
    }

    private void restoreHeaderElevation(View v) {
        Float original = savedHeaderElevations.remove(v);
        if (original != null && v.getElevation() != original.floatValue()) {
            v.setElevation(original.floatValue());
        }
    }

    private void restoreHeaderForeground(View v) {
        if (v instanceof TextView && savedHeaderTextColors.containsKey(v)) {
            ColorStateList original = savedHeaderTextColors.remove((TextView) v);
            ((TextView) v).setTextColor(original);
        } else if (v instanceof ImageView && savedHeaderImageTints.containsKey(v)) {
            ColorStateList original = savedHeaderImageTints.remove((ImageView) v);
            ((ImageView) v).setImageTintList(original);
        } else if (savedHeaderCustomTextColors.containsKey(v)) {
            Integer original = savedHeaderCustomTextColors.remove(v);
            Method setter = headerCustomTextSetters.get(v);
            if (original != null && setter != null) {
                try {
                    setter.invoke(v, original);
                } catch (Throwable ignored) {
                }
            }
        }
        headerCustomTextSetters.remove(v);
    }

    private void restore(View v) {
        hiddenRuleKeys.remove(v);
        restoreHeaderElevation(v);
        restoreHeaderForeground(v);
        SavedState st = savedStates.remove(v);
        if (st == null) {
            return;
        }
        if (st.visSaved && v.getVisibility() != st.visibility) {
            v.setVisibility(st.visibility);
        }
        if (st.bgSaved) {
            v.setBackground(st.background);
        }
        if (st.alphaSaved && v.getAlpha() != st.alpha) {
            v.setAlpha(st.alpha);
        }
        ViewGroup.LayoutParams lp = v.getLayoutParams();
        boolean lpChanged = false;
        if (st.heightSaved && lp != null && lp.height != st.height) {
            lp.height = st.height;
            lpChanged = true;
        }
        if (lp instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams mlp = (ViewGroup.MarginLayoutParams) lp;
            if (st.topMarginSaved && mlp.topMargin != st.topMargin) {
                mlp.topMargin = st.topMargin;
                lpChanged = true;
            }
            if (st.marginSaved && mlp.bottomMargin != st.bottomMargin) {
                mlp.bottomMargin = st.bottomMargin;
                lpChanged = true;
            }
        }
        if (lpChanged) {
            v.setLayoutParams(lp);
        }
    }

    private static boolean isNight(Context ctx) {
        int mode = ctx.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        return mode == Configuration.UI_MODE_NIGHT_YES;
    }

    private static final class HeaderBackdropDrawable extends GradientDrawable {
        final boolean night;

        HeaderBackdropDrawable(boolean night) {
            super(Orientation.TOP_BOTTOM, night
                    ? new int[] {0xFF262626, 0xFF181818}
                    : new int[] {0xFFFF684A, 0xFFFF403A});
            this.night = night;
        }
    }

    private static void hideIds(Context ctx, View root, Plan plan, Mode mode, String... names) {
        for (int i = 0; i < names.length; i++) {
            View found = HostIds.find(root, ctx, names[i]);
            if (found != null) {
                plan.hide(found, mode);
            }
        }
    }

    private static View recyclerItemOrSelf(View view) {
        View cur = view;
        for (int depth = 0; depth < 6 && cur != null; depth++) {
            ViewParent parent = cur.getParent();
            if (parent == null) {
                break;
            }
            String parentName = parent.getClass().getName();
            if (parentName.contains("RecyclerView") || parentName.contains("ListView")) {
                return cur;
            }
            if (!(parent instanceof View)) {
                break;
            }
            cur = (View) parent;
        }
        return view;
    }

    private View findSubtreeByLayoutOrId(View root, Context ctx, final String layoutName, String anchorId) {
        // Resolve directly via host anchor ID first so large ViewPager subtrees can never starve sibling fragments.
        View anchor = HostIds.find(root, ctx, anchorId);
        if (anchor != null) {
            int flContentId = HostIds.id(ctx, "flContentContainer");
            View cur = anchor;
            for (int i = 0; i < 8 && cur != null; i++) {
                if (layoutName != null && layoutName.equals(LayoutTracker.layoutOf(cur))) {
                    return cur;
                }
                ViewParent p = cur.getParent();
                if (!(p instanceof View)) {
                    break;
                }
                View parent = (View) p;
                String cls = parent.getClass().getName();
                if ((flContentId != 0 && parent.getId() == flContentId)
                        || cls.contains("ViewPager")) {
                    return cur;
                }
                cur = parent;
            }
            return cur;
        }
        final View[] found = new View[] {null};
        walkTree(root, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (found[0] == null && layoutName.equals(LayoutTracker.layoutOf(view))) {
                    found[0] = view;
                }
            }
        });
        return found[0];
    }

    private boolean subtreeContainsAnyText(View root, final String... needles) {
        final boolean[] matched = new boolean[] {false};
        walkTree(root, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (matched[0]) {
                    return;
                }
                if (view instanceof TextView) {
                    CharSequence cs = ((TextView) view).getText();
                    if (cs != null) {
                        String text = cs.toString();
                        for (int i = 0; i < needles.length; i++) {
                            if (text.contains(needles[i])) {
                                matched[0] = true;
                                return;
                            }
                        }
                    }
                }
            }
        });
        return matched[0];
    }

    private interface NodeVisitor {
        void visit(View view);
    }

    private static void walkTree(View root, NodeVisitor visitor) {
        int[] nodes = new int[] {0};
        walkRec(root, visitor, 0, nodes);
    }

    private static void walkRec(View view, NodeVisitor visitor, int depth, int[] nodes) {
        if (view == null || depth > MAX_DEPTH || nodes[0] >= MAX_NODES) {
            return;
        }
        nodes[0]++;
        visitor.visit(view);
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count && nodes[0] < MAX_NODES; i++) {
                walkRec(group.getChildAt(i), visitor, depth + 1, nodes);
            }
        }
    }
}
