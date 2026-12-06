package io.local.blbhook.purify;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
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
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.view.ViewPropertyAnimator;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.view.animation.Animation;
import android.view.animation.DecelerateInterpolator;
import android.widget.HorizontalScrollView;
import android.widget.ImageView;
import android.widget.SeekBar;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedInterface;
import io.github.libxposed.api.XposedModule;
import io.local.blbhook.SigninService;
import io.local.blbhook.ui.EntryAnchor;
import io.local.blbhook.ui.NavBarOverlay;
import io.local.blbhook.ui.NavBarSpec;
import io.local.blbhook.ui.SettingsSheet;
import io.local.blbhook.ui.TopBarUnifier;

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

    private static final String[] IDS_DETAIL_FLOAT_MASCOT = {
            "viewSwitcher", "layoutPushFlower", "webPushFlower", "webFlower"
    };
    private static final String[] IDS_DETAIL_ACT_BANNERS = {
            "act_pushes_layout", "welfareProgressView", "memberFreeLayout"
    };
    private static final String[] IDS_DETAIL_CARD_REWARD = {
            "card_reward_layout", "tv_discount_tip"
    };
    private static final String[] IDS_DETAIL_TAGS = {
            "systags_layout", "tags_layout", "llt_bookdetail_noveltag"
    };
    private static final String[] IDS_SHELF_EDIT_PUSH = {
            "tvPush", "push_edit_cmt", "push_editor_cmt_content", "push_novel_name", "push_novel_name2"
    };
    private static final String[] IDS_SHELF_ALL_PROMO = {
            "top_recommend_cover", "tvPush", "push_edit_cmt", "push_editor_cmt_content",
            "push_novel_name", "push_novel_name2", "wantlookLayout", "sign_container"
    };
    private static final String[] IDS_LIB_TIPS = {
            "announcementView", "guild_shuku_chat_tip"
    };
    private static final String[] IDS_LIB_QUICK_NAV = {
            "action_to_list_content", "llt_info_head_action_layout"
    };
    private static final String[] IDS_MINE_MEMBER_BANNER = {
            "memberBenefitsLayout", "layout_member_banner"
    };
    private static final String[] IDS_MINE_TIPS_ART = {
            "prop_list_tips_img", "gold_mall_tips_img", "mall_has_new_tips_icon"
    };
    private static final String[] IDS_READER_SHARE_GUIDE = {
            "reader_mark_layout", "rltShareGuide", "rltLongClickGuide", "rltDaShangGuide"
    };
    private static final String[] IDS_READER_FLOAT_OP = {
            "layoutFunction", "imgFunction", "imgBadge"
    };
    private static final String[] IDS_READER_CARD_REWARD = {
            "card_reward_btn", "card_reward_gif", "card_reward_layout"
    };
    private static final String[] IDS_READER_END_ACT = {
            "act_push_layout", "webFlower", "cutFightFrameLayout"
    };
    private static final String[] IDS_READER_END_GOODS = {
            "hotGoodsListView", "hotGoodsListView2",
            "hotGoodBanner", "hotGoodBanner2",
            "iv_bottom_author_entry", "iv_bottom_author_entry1"
    };
    private static final String[] IDS_READER_END_RECS = {
            "guess_you_like", "guess_you_like2",
            "fresh_new_list", "fresh_new_list2",
            "baseListView", "baseListView2",
            "bookListItem", "bookListItem2"
    };
    private static final String[] IDS_READER_END_SOCIAL = {
            "reader_share_tips", "reader_share_tips2",
            "last_page_tips_image2", "last_page_tips_image2_2",
            "social_recycler", "social_recycler_2"
    };
    private static final String[] IDS_READER_END_ACTIONS = {
            "ticket_btn", "ticket_btn2", "pay_btn", "pay_btn2", "cmt_btn", "cmt_btn2"
    };
    private static final String[] IDS_SEARCH_HOT_RANKS = {
            "hot_novel_layout", "hot_comic_layout", "hot_album_layout", "hot_chat_novel_layout"
    };
    private static final String[] IDS_SEARCH_BANNERS_RECS = {
            "adView", "search_book_list_hot_layout_section",
            "flowLayoutRecommendBookList", "flowLayoutHotBookList"
    };

    private static final class HideEntry {
        final Mode mode;
        final String ruleKey;
        final String secondRuleKey;
        final boolean guard;

        HideEntry(Mode mode, String ruleKey) {
            this(mode, ruleKey, null, false);
        }

        HideEntry(Mode mode, String ruleKey, String secondRuleKey, boolean guard) {
            this.mode = mode;
            this.ruleKey = ruleKey;
            this.secondRuleKey = secondRuleKey;
            this.guard = guard;
        }

        boolean isEffective(PurifyConfig cfg) {
            if (!cfg.isMasterEnabled()) {
                return false;
            }
            if (ruleKey != null && !cfg.isEffective(ruleKey)) {
                return false;
            }
            if (secondRuleKey != null && !cfg.isEffective(secondRuleKey)) {
                return false;
            }
            return true;
        }
    }

    private static final class SavedState {
        boolean visSaved;
        int visibility;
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
            hide(v, mode, null, null, false);
        }

        void hide(View v, Mode mode, String ruleKey) {
            hide(v, mode, ruleKey, null, false);
        }

        void hideGuarded(View v, Mode mode, String ruleKey) {
            hide(v, mode, ruleKey, null, true);
        }

        void hide(View v, Mode mode, String ruleKey, String secondRuleKey, boolean guard) {
            if (v == null) {
                return;
            }
            HideEntry existing = hides.get(v);
            boolean upgrade = existing == null || mode == Mode.COLLAPSE_HEIGHT
                    || (existing.mode == Mode.INVISIBLE && mode == Mode.GONE);
            Mode nextMode = upgrade ? mode : existing.mode;
            String nextRule = ruleKey != null ? ruleKey : (existing != null ? existing.ruleKey : null);
            String nextSecond = secondRuleKey != null ? secondRuleKey
                    : (existing != null ? existing.secondRuleKey : null);
            boolean nextGuard = guard || (existing != null && existing.guard);
            hides.put(v, new HideEntry(nextMode, nextRule, nextSecond, nextGuard));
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

    private static final class PagerTouchState {
        static final int MODE_NONE = 0;
        static final int MODE_PASS = 1;
        static final int MODE_BLOCKED = 2;

        float downX;
        float downY;
        int mode;
        final int touchSlop;

        PagerTouchState(int touchSlop) {
            this.touchSlop = touchSlop;
        }
    }

    private static final class MainSwipeTracker {
        final int touchSlop;
        final int[] tmpLoc = new int[2];
        boolean active;
        boolean ignored;
        boolean horizontalChecked;
        float downRawX;
        float downRawY;
        float maxAbsDx;
        float maxAbsDy;
        long downTimeMs;
        WeakReference<View> downLibPagerRef = new WeakReference<View>(null);
        int downLibPos;
        int downLibScrollX;
        WeakReference<View> downOtherPagerRef = new WeakReference<View>(null);
        int downOtherPos;
        ViewPropertyAnimator activeTransition;

        MainSwipeTracker(int touchSlop) {
            this.touchSlop = touchSlop;
        }
    }

    private static final ViewSweeper INSTANCE = new ViewSweeper();
    private static final Object TOUCH_PASSTHROUGH = new Object();

    private final Handler main = new Handler(Looper.getMainLooper());
    private final WeakHashMap<View, SavedState> savedStates = new WeakHashMap<View, SavedState>();
    private final WeakHashMap<View, String> hiddenRuleKeys = new WeakHashMap<View, String>();
    private final WeakHashMap<View, HideEntry> inflatedHidden = new WeakHashMap<View, HideEntry>();
    private final WeakHashMap<View, HideEntry> guardedViews = new WeakHashMap<View, HideEntry>();
    private final WeakHashMap<View, boolean[]> libraryPagerPolicies = new WeakHashMap<View, boolean[]>();
    private final WeakHashMap<View, PagerTouchState> pagerTouchStates = new WeakHashMap<View, PagerTouchState>();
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
    private final WeakHashMap<View, Boolean> pendingPreDrawSweep = new WeakHashMap<View, Boolean>();
    private final WeakHashMap<Activity, Runnable> pendingDebounced = new WeakHashMap<Activity, Runnable>();
    private final WeakHashMap<Object, Boolean> savedTwoLevelEnabled = new WeakHashMap<Object, Boolean>();
    private final WeakHashMap<View, Boolean> savedRefreshClickable = new WeakHashMap<View, Boolean>();
    private final WeakHashMap<Activity, MainSwipeTracker> mainSwipeTrackers =
            new WeakHashMap<Activity, MainSwipeTracker>();

    private final AtomicBoolean hooksInstalled = new AtomicBoolean(false);
    private final AtomicBoolean classLoaderHooked = new AtomicBoolean(false);
    private volatile boolean hasGuardedViews = false;
    private volatile boolean hasLibraryPagerPolicies = false;
    private volatile Method vpGetCurrentItemMethod;
    private volatile Method vpSetCurrentItem2Method;
    private volatile Method vpGetAdapterMethod;
    private volatile Method pagerAdapterGetCountMethod;
    private volatile Class<?> viewPagerClass;
    private volatile Class<?> twoLevelHeaderClass;
    private volatile Field twoLevelEnableField;
    private volatile Class<?> girlTwoLevelHeaderClass;
    private volatile Field girlSecondFloorField;
    private volatile Class<?> secondFloorViewClass;
    private boolean anyUnassignedInflatePending = false;
    private boolean internalMutation = false;
    private boolean internalPagerWrite = false;
    private boolean internalMainSwipeDispatch = false;
    private boolean insideSweep = false;

    private volatile WeakReference<Activity> activeActivityRef = new WeakReference<Activity>(null);

    private ViewSweeper() {
    }

    public static ViewSweeper get() {
        return INSTANCE;
    }

    public void installHooks(XposedModule module) {
        if (module == null || !hooksInstalled.compareAndSet(false, true)) {
            return;
        }
        try {
            Method setVis = View.class.getDeclaredMethod("setVisibility", int.class);
            module.hook(setVis).setId("blbhook-sweeper-view-visibility").intercept(chain -> {
                if (!hasGuardedViews || internalMutation
                        || Looper.myLooper() != Looper.getMainLooper()) {
                    return chain.proceed();
                }
                Object selfObj = chain.getThisObject();
                if (!(selfObj instanceof View)) {
                    return chain.proceed();
                }
                View v = (View) selfObj;
                HideEntry entry = guardedViews.get(v);
                if (entry == null) {
                    return chain.proceed();
                }
                PurifyConfig cfg = PurifyConfig.shared();
                if (!entry.isEffective(cfg)) {
                    guardedViews.remove(v);
                    hasGuardedViews = !guardedViews.isEmpty();
                    return chain.proceed();
                }
                Object arg0 = chain.getArg(0);
                int requestedVis = (arg0 instanceof Integer) ? ((Integer) arg0).intValue() : View.VISIBLE;
                recordHostRequestedVisibility(v, requestedVis);
                int targetVis = (entry.mode == Mode.INVISIBLE) ? View.INVISIBLE : View.GONE;
                if (requestedVis != targetVis) {
                    if (v.getVisibility() != targetVis) {
                        return chain.proceed(new Object[] {Integer.valueOf(targetVis)});
                    }
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            Log.w(TAG, "Failed to hook View.setVisibility: " + error.getClass().getSimpleName());
        }

        try {
            Method startAnim = View.class.getDeclaredMethod("startAnimation", Animation.class);
            module.hook(startAnim).setId("blbhook-sweeper-view-start-anim").intercept(chain -> {
                if (!hasGuardedViews || internalMutation
                        || Looper.myLooper() != Looper.getMainLooper()) {
                    return chain.proceed();
                }
                Object selfObj = chain.getThisObject();
                if (!(selfObj instanceof View)) {
                    return chain.proceed();
                }
                View v = (View) selfObj;
                HideEntry entry = guardedViews.get(v);
                if (entry != null) {
                    if (entry.isEffective(PurifyConfig.shared())) {
                        return null;
                    }
                    guardedViews.remove(v);
                    hasGuardedViews = !guardedViews.isEmpty();
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            Log.w(TAG, "Failed to hook View.startAnimation: " + error.getClass().getSimpleName());
        }

        try {
            Method addView = ViewGroup.class.getDeclaredMethod(
                    "addView", View.class, int.class, ViewGroup.LayoutParams.class);
            module.hook(addView).setId("blbhook-sweeper-viewgroup-add").intercept(chain -> {
                if (internalMutation || Looper.myLooper() != Looper.getMainLooper()) {
                    return chain.proceed();
                }
                Object selfObj = chain.getThisObject();
                Object childObj = chain.getArg(0);
                if (!(selfObj instanceof ViewGroup) || !(childObj instanceof View)) {
                    return chain.proceed();
                }
                ViewGroup parent = (ViewGroup) selfObj;
                View child = (View) childObj;
                if (hasGuardedViews) {
                    HideEntry he = guardedViews.get(child);
                    if (he != null && he.isEffective(PurifyConfig.shared())) {
                        boolean prev = internalMutation;
                        internalMutation = true;
                        try {
                            enforceSingleHide(child, he.mode);
                            Object lpObj = chain.getArg(2);
                            if (he.mode == Mode.COLLAPSE_HEIGHT && lpObj instanceof ViewGroup.LayoutParams) {
                                ViewGroup.LayoutParams argLp = (ViewGroup.LayoutParams) lpObj;
                                argLp.height = 0;
                                if (argLp instanceof ViewGroup.MarginLayoutParams) {
                                    ((ViewGroup.MarginLayoutParams) argLp).topMargin = 0;
                                    ((ViewGroup.MarginLayoutParams) argLp).bottomMargin = 0;
                                }
                            }
                        } finally {
                            internalMutation = prev;
                        }
                    }
                }
                Object res = chain.proceed();
                if (!insideSweep && parent.isAttachedToWindow()) {
                    View root = parent.getRootView();
                    if (root != null && Boolean.TRUE.equals(attachedObservers.get(root))) {
                        String pCls = parent.getClass().getName();
                        if (!pCls.contains("RecyclerView") || !isTrackedRecyclerView(parent)) {
                            pendingPreDrawSweep.put(root, Boolean.TRUE);
                        }
                    }
                }
                return res;
            });
        } catch (Throwable error) {
            Log.w(TAG, "Failed to hook ViewGroup.addView: " + error.getClass().getSimpleName());
        }
    }

    public void installClassLoaderHooks(XposedModule module, ClassLoader loader) {
        if (module == null || loader == null || !classLoaderHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> vpClass = Class.forName("androidx.viewpager.widget.ViewPager", false, loader);
            viewPagerClass = vpClass;
            vpGetCurrentItemMethod = vpClass.getMethod("getCurrentItem");
            vpSetCurrentItem2Method = vpClass.getMethod("setCurrentItem", int.class, boolean.class);
            vpGetAdapterMethod = vpClass.getMethod("getAdapter");
            try {
                Class<?> paClass = Class.forName("androidx.viewpager.widget.PagerAdapter", false, loader);
                pagerAdapterGetCountMethod = paClass.getMethod("getCount");
            } catch (Throwable ignored) {
            }

            Method onIntercept = vpClass.getDeclaredMethod("onInterceptTouchEvent", MotionEvent.class);
            module.hook(onIntercept).setId("blbhook-sweeper-vp-intercept").intercept(chain -> {
                Object handled = handleLibraryPagerTouch(chain, true);
                return handled != TOUCH_PASSTHROUGH ? handled : chain.proceed();
            });

            Method onTouch = vpClass.getDeclaredMethod("onTouchEvent", MotionEvent.class);
            module.hook(onTouch).setId("blbhook-sweeper-vp-touch").intercept(chain -> {
                Object handled = handleLibraryPagerTouch(chain, false);
                return handled != TOUCH_PASSTHROUGH ? handled : chain.proceed();
            });

            try {
                Method setCur1 = vpClass.getDeclaredMethod("setCurrentItem", int.class);
                module.hook(setCur1).setId("blbhook-sweeper-vp-setcur1").intercept(chain ->
                        handleLibraryPagerSetCurrentItem(chain, false));
            } catch (NoSuchMethodException ignored) {
            }
            try {
                Method setCur2 = vpClass.getDeclaredMethod("setCurrentItem", int.class, boolean.class);
                module.hook(setCur2).setId("blbhook-sweeper-vp-setcur2").intercept(chain ->
                        handleLibraryPagerSetCurrentItem(chain, true));
            } catch (NoSuchMethodException ignored) {
            }
            try {
                Method setInternal = vpClass.getDeclaredMethod(
                        "setCurrentItemInternal", int.class, boolean.class, boolean.class, int.class);
                module.hook(setInternal).setId("blbhook-sweeper-vp-setinternal").intercept(chain ->
                        handleLibraryPagerSetCurrentItem(chain, true));
            } catch (NoSuchMethodException ignored) {
            }
        } catch (Throwable error) {
            classLoaderHooked.set(false);
            Log.w(TAG, "Failed to hook ViewPager: " + error.getClass().getSimpleName());
        }
        installRefreshAdHooks(module, loader);
        installMainSwipeHook(module, loader);
    }

    private void installMainSwipeHook(XposedModule module, ClassLoader loader) {
        java.util.LinkedHashSet<Method> targets = new java.util.LinkedHashSet<Method>();
        String[] actNames = new String[] {ACT_MAIN, ACT_MAIN_DY};
        for (int i = 0; i < actNames.length; i++) {
            try {
                Class<?> cls = Class.forName(actNames[i], false, loader);
                Method m = findDispatchTouchInHierarchy(cls);
                if (m != null) {
                    targets.add(m);
                }
            } catch (Throwable ignored) {
            }
        }
        if (targets.isEmpty()) {
            try {
                targets.add(Activity.class.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class));
            } catch (Throwable ignored) {
            }
        }
        int idx = 0;
        for (Method m : targets) {
            try {
                module.hook(m).setId("blbhook-sweeper-main-swipe-" + (idx++))
                        .intercept(chain -> handleMainActivityDispatchTouch(chain));
            } catch (Throwable error) {
                Log.w(TAG, "Failed to hook dispatchTouchEvent: " + error.getClass().getSimpleName());
            }
        }
    }

    private static Method findDispatchTouchInHierarchy(Class<?> start) {
        Class<?> cur = start;
        while (cur != null && Activity.class.isAssignableFrom(cur)) {
            try {
                return cur.getDeclaredMethod("dispatchTouchEvent", MotionEvent.class);
            } catch (NoSuchMethodException ignored) {
                cur = cur.getSuperclass();
            }
        }
        return null;
    }

    private Object handleMainActivityDispatchTouch(XposedInterface.Chain chain) throws Throwable {
        if (internalMainSwipeDispatch || Looper.myLooper() != Looper.getMainLooper()) {
            return chain.proceed();
        }
        Object self = chain.getThisObject();
        Object arg0 = chain.getArg(0);
        if (!(self instanceof Activity) || !(arg0 instanceof MotionEvent)) {
            return chain.proceed();
        }
        Activity activity = (Activity) self;
        String actName = activity.getClass().getName();
        if (!ACT_MAIN.equals(actName) && !ACT_MAIN_DY.equals(actName)) {
            return chain.proceed();
        }
        PurifyConfig cfg = PurifyConfig.shared();
        if (!cfg.isEffective(PurifySpec.KEY_NAV_SWIPE_SWITCH)) {
            MainSwipeTracker existing = mainSwipeTrackers.get(activity);
            if (existing != null) {
                existing.active = false;
            }
            return chain.proceed();
        }

        MotionEvent ev = (MotionEvent) arg0;
        int action = ev.getActionMasked();
        MainSwipeTracker tracker = mainSwipeTrackers.get(activity);
        if (tracker == null) {
            tracker = new MainSwipeTracker(ViewConfiguration.get(activity).getScaledTouchSlop());
            mainSwipeTrackers.put(activity, tracker);
        }

        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return chain.proceed();
        }

        if (action == MotionEvent.ACTION_DOWN) {
            initMainSwipeTrackerAtDown(activity, decor, ev, tracker);
            return chain.proceed();
        }
        if (action == MotionEvent.ACTION_POINTER_DOWN || ev.getPointerCount() > 1) {
            tracker.ignored = true;
            return chain.proceed();
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            tracker.active = false;
            return chain.proceed();
        }
        if (action == MotionEvent.ACTION_MOVE) {
            updateMainSwipeTrackerOnMove(activity, decor, ev, tracker);
            return chain.proceed();
        }
        if (action == MotionEvent.ACTION_UP) {
            if (tryHandleMainSwipeUp(activity, decor, cfg, ev, tracker, chain)) {
                return Boolean.TRUE;
            }
        }
        return chain.proceed();
    }

    private void initMainSwipeTrackerAtDown(Activity activity, View decor,
                                            MotionEvent ev, MainSwipeTracker tracker) {
        tracker.active = false;
        tracker.ignored = false;
        tracker.horizontalChecked = false;
        tracker.maxAbsDx = 0f;
        tracker.maxAbsDy = 0f;
        tracker.downLibPagerRef = new WeakReference<View>(null);
        tracker.downLibPos = -1;
        tracker.downLibScrollX = 0;
        tracker.downOtherPagerRef = new WeakReference<View>(null);
        tracker.downOtherPos = -1;

        if (ev.getPointerCount() > 1
                || !activity.hasWindowFocus()
                || SettingsSheet.isShowing(activity)
                || isOverlayPopupVisible(activity, decor)) {
            tracker.ignored = true;
            return;
        }
        float rawX = ev.getRawX();
        float rawY = ev.getRawY();
        if (NavBarOverlay.isTouchInsideCapsule(activity, rawX, rawY)
                || isPointInsideHostId(decor, activity, "main_tab_layout", rawX, rawY, tracker.tmpLoc)
                || isPointInsideHostId(decor, activity, "diy_main_tab_layout", rawX, rawY, tracker.tmpLoc)) {
            tracker.ignored = true;
            return;
        }
        View flContent = HostIds.find(decor, activity, "flContentContainer");
        if (flContent == null || !isPointInsideView(flContent, rawX, rawY, tracker.tmpLoc)) {
            tracker.ignored = true;
            return;
        }
        tracker.downRawX = rawX;
        tracker.downRawY = rawY;
        tracker.downTimeMs = ev.getEventTime();
        tracker.active = true;

        if (isPointInsideHostId(flContent, activity, "tl_tab", rawX, rawY, tracker.tmpLoc)) {
            tracker.ignored = true;
            return;
        }

        NavBarSpec.TabId activeTab = NavBarOverlay.detectActiveTab(activity, decor, null);
        if (activeTab == NavBarSpec.TabId.LIBRARY) {
            View libVp = HostIds.find(flContent, activity, "vp_content");
            if (libVp != null && libVp.isShown()
                    && isPointInsideView(libVp, rawX, rawY, tracker.tmpLoc)) {
                tracker.downLibPagerRef = new WeakReference<View>(libVp);
                tracker.downLibPos = invokeGetCurrentItem(libVp);
                tracker.downLibScrollX = libVp.getScrollX();
            }
        }
        View hitOtherVp = findNonLibraryPagerAtPoint(flContent, tracker.downLibPagerRef.get(),
                rawX, rawY, tracker.tmpLoc);
        if (hitOtherVp != null) {
            tracker.downOtherPagerRef = new WeakReference<View>(hitOtherVp);
            tracker.downOtherPos = invokeGetCurrentItem(hitOtherVp);
        }
    }

    private void updateMainSwipeTrackerOnMove(Activity activity, View decor,
                                              MotionEvent ev, MainSwipeTracker tracker) {
        if (!tracker.active || tracker.ignored) {
            return;
        }
        float dx = ev.getRawX() - tracker.downRawX;
        float dy = ev.getRawY() - tracker.downRawY;
        float absDx = Math.abs(dx);
        float absDy = Math.abs(dy);
        if (absDx > tracker.maxAbsDx) {
            tracker.maxAbsDx = absDx;
        }
        if (absDy > tracker.maxAbsDy) {
            tracker.maxAbsDy = absDy;
        }
        if (!tracker.horizontalChecked) {
            if (tracker.maxAbsDy > tracker.touchSlop
                    && tracker.maxAbsDy >= tracker.maxAbsDx * 1.1f) {
                tracker.ignored = true;
                return;
            }
            if (tracker.maxAbsDx > tracker.touchSlop) {
                tracker.horizontalChecked = true;
                View flContent = HostIds.find(decor, activity, "flContentContainer");
                if (flContent != null && hasBlockingHorizontalAtRawPoint(
                        flContent, tracker.downLibPagerRef.get(), tracker.downOtherPagerRef.get(),
                        tracker.downRawX, tracker.downRawY, (int) -dx, tracker.tmpLoc)) {
                    tracker.ignored = true;
                }
            }
        }
    }

    private boolean tryHandleMainSwipeUp(Activity activity, View decor, PurifyConfig cfg,
                                         MotionEvent ev, MainSwipeTracker tracker,
                                         XposedInterface.Chain chain) {
        boolean eligible = tracker.active && !tracker.ignored;
        tracker.active = false;
        if (!eligible) {
            return false;
        }
        float dx = ev.getRawX() - tracker.downRawX;
        float dy = ev.getRawY() - tracker.downRawY;
        long dt = ev.getEventTime() - tracker.downTimeMs;
        float minSwipePx = activity.getResources().getDisplayMetrics().density * 60f;
        if (!NavBarSpec.isMainSwipeGesture(dx, dy, dt, minSwipePx)) {
            return false;
        }
        if (!activity.hasWindowFocus()
                || SettingsSheet.isShowing(activity)
                || isOverlayPopupVisible(activity, decor)) {
            return false;
        }

        View flContent = HostIds.find(decor, activity, "flContentContainer");
        if (flContent == null) {
            return false;
        }
        View libVp = tracker.downLibPagerRef.get();
        if (libVp != null && libVp.isShown()) {
            int curPos = invokeGetCurrentItem(libVp);
            int pageCount = invokePagerAdapterCount(libVp);
            boolean[] hiddenByPos = libraryPagerPolicies.get(libVp);
            if (curPos != tracker.downLibPos
                    || Math.abs(libVp.getScrollX() - tracker.downLibScrollX) > tracker.touchSlop
                    || PurifySpec.canVisiblePagerStep(hiddenByPos, pageCount, curPos, dx)) {
                return false;
            }
        }
        View otherVp = tracker.downOtherPagerRef.get();
        if (otherVp != null && otherVp.isShown()) {
            int curPos = invokeGetCurrentItem(otherVp);
            if (curPos != tracker.downOtherPos || otherVp.canScrollHorizontally((int) -dx)) {
                return false;
            }
        }
        if (hasBlockingHorizontalAtRawPoint(flContent, libVp, otherVp,
                tracker.downRawX, tracker.downRawY, (int) -dx, tracker.tmpLoc)) {
            return false;
        }

        NavBarSpec.TabId currentTab = NavBarOverlay.detectActiveTab(activity, decor, null);
        if (currentTab == null) {
            return false;
        }
        NavBarSpec.TabId targetTab = NavBarSpec.adjacentVisibleTab(cfg, currentTab, dx < 0f);
        if (targetTab == null) {
            return false;
        }
        View targetContainer = HostIds.find(decor, activity, targetTab.containerIdName);
        if (targetContainer == null || targetContainer.getVisibility() != View.VISIBLE) {
            return false;
        }

        cancelDispatchedTouch(chain, ev);
        final boolean forwardNext = dx < 0f;
        final View target = targetContainer;
        boolean transitioned = false;
        try {
            transitioned = TabTransition.start(activity, flContent, forwardNext, dt, Math.abs(dx),
                    new Runnable() {
                        @Override
                        public void run() {
                            try {
                                target.performClick();
                            } catch (RuntimeException ignored) {
                            }
                            NavBarOverlay.syncSelectionNow(activity);
                            scheduleDebouncedSweep(activity);
                        }
                    });
        } catch (Throwable ignored) {
            transitioned = false;
        }
        if (!transitioned) {
            try {
                target.performClick();
            } catch (RuntimeException ignored) {
            }
            NavBarOverlay.syncSelectionNow(activity);
            scheduleDebouncedSweep(activity);
            animateMainTabTransition(flContent, tracker, forwardNext);
        }
        return true;
    }

    private void cancelDispatchedTouch(XposedInterface.Chain chain, MotionEvent src) {
        MotionEvent cancel = MotionEvent.obtain(src);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        boolean prev = internalMainSwipeDispatch;
        internalMainSwipeDispatch = true;
        try {
            chain.proceed(new Object[] {cancel});
        } catch (Throwable ignored) {
        } finally {
            internalMainSwipeDispatch = prev;
            cancel.recycle();
        }
    }

    private void animateMainTabTransition(final View flContent, final MainSwipeTracker tracker,
                                          boolean forwardNext) {
        if (flContent == null || tracker == null) {
            return;
        }
        if (tracker.activeTransition != null) {
            tracker.activeTransition.cancel();
            tracker.activeTransition = null;
        }
        float offset = flContent.getResources().getDisplayMetrics().density * 18f;
        flContent.setTranslationX(forwardNext ? offset : -offset);
        flContent.setAlpha(0.92f);
        ViewPropertyAnimator anim = flContent.animate()
                .translationX(0f)
                .alpha(1f)
                .setDuration(120L)
                .setInterpolator(new DecelerateInterpolator(1.5f));
        anim.setListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                flContent.setTranslationX(0f);
                flContent.setAlpha(1f);
                tracker.activeTransition = null;
            }

            @Override
            public void onAnimationCancel(Animator animation) {
                flContent.setTranslationX(0f);
                flContent.setAlpha(1f);
                tracker.activeTransition = null;
            }
        });
        tracker.activeTransition = anim;
        anim.start();
    }

    public void onActivityDestroyed(Activity activity) {
        if (activity == null) {
            return;
        }
        try {
            TabTransition.cancel(activity);
        } catch (Throwable ignored) {
        }
        MainSwipeTracker tracker = mainSwipeTrackers.remove(activity);
        if (tracker != null && tracker.activeTransition != null) {
            tracker.activeTransition.cancel();
            tracker.activeTransition = null;
        }
    }

    private static boolean isOverlayPopupVisible(Activity activity, View decor) {
        View pop = HostIds.find(decor, activity, "pop_container");
        if (pop == null || !pop.isShown()) {
            return false;
        }
        if (pop instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) pop;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View c = vg.getChildAt(i);
                if (c != null && c.getVisibility() == View.VISIBLE
                        && c.getWidth() > 0 && c.getHeight() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean isPointInsideHostId(View root, Context ctx, String idName,
                                               float rawX, float rawY, int[] tmpLoc) {
        View v = HostIds.find(root, ctx, idName);
        return v != null && v.isShown() && isPointInsideView(v, rawX, rawY, tmpLoc);
    }

    private static boolean isPointInsideView(View v, float rawX, float rawY, int[] tmpLoc) {
        if (v == null || v.getWidth() <= 0 || v.getHeight() <= 0) {
            return false;
        }
        v.getLocationOnScreen(tmpLoc);
        return rawX >= tmpLoc[0] && rawX < tmpLoc[0] + v.getWidth()
                && rawY >= tmpLoc[1] && rawY < tmpLoc[1] + v.getHeight();
    }

    private View findNonLibraryPagerAtPoint(View flContent, View libPager,
                                            float rawX, float rawY, int[] tmpLoc) {
        Class<?> vpCls = viewPagerClass;
        if (flContent == null || vpCls == null) {
            return null;
        }
        flContent.getLocationOnScreen(tmpLoc);
        return findPagerRec(flContent, libPager, vpCls, rawX - tmpLoc[0], rawY - tmpLoc[1]);
    }

    private View findPagerRec(View v, View libPager, Class<?> vpCls, float localX, float localY) {
        if (v == null || v.getVisibility() != View.VISIBLE) {
            return null;
        }
        if (v != libPager && vpCls.isInstance(v)) {
            return v;
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int sx = v.getScrollX();
            int sy = v.getScrollY();
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View child = g.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                float cx = localX + sx;
                float cy = localY + sy;
                if (cx >= child.getLeft() && cx < child.getRight()
                        && cy >= child.getTop() && cy < child.getBottom()) {
                    View found = findPagerRec(child, libPager, vpCls,
                            cx - child.getLeft(), cy - child.getTop());
                    if (found != null) {
                        return found;
                    }
                }
            }
        }
        return null;
    }

    private boolean hasBlockingHorizontalAtRawPoint(View flContent, View libPager, View otherPager,
                                                    float rawX, float rawY, int scrollDir, int[] tmpLoc) {
        flContent.getLocationOnScreen(tmpLoc);
        return hasBlockingHorizontalRec(flContent, flContent, libPager, otherPager,
                scrollDir, rawX - tmpLoc[0], rawY - tmpLoc[1]);
    }

    private boolean hasBlockingHorizontalRec(View root, View v, View libPager, View otherPager,
                                             int scrollDir, float x, float y) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int sx = v.getScrollX();
            int sy = v.getScrollY();
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View child = g.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                float lx = x + sx;
                float ly = y + sy;
                if (lx >= child.getLeft() && lx < child.getRight()
                        && ly >= child.getTop() && ly < child.getBottom()) {
                    if (hasBlockingHorizontalRec(root, child, libPager, otherPager,
                            scrollDir, lx - child.getLeft(), ly - child.getTop())) {
                        return true;
                    }
                }
            }
        }
        if (v == root || v == libPager || v == otherPager) {
            return false;
        }
        if (v instanceof HorizontalScrollView) {
            return v.canScrollHorizontally(1) || v.canScrollHorizontally(-1);
        }
        if (v instanceof SeekBar) {
            return true;
        }
        String cls = v.getClass().getName();
        if (cls.contains("Banner") || cls.contains("Cycle") || cls.contains("ViewPager2")) {
            return true;
        }
        return v.canScrollHorizontally(scrollDir);
    }

    private int invokePagerAdapterCount(View vp) {
        Method ga = vpGetAdapterMethod;
        Method gc = pagerAdapterGetCountMethod;
        if (vp == null || ga == null || gc == null) {
            return 0;
        }
        try {
            Object adapter = ga.invoke(vp);
            if (adapter == null) {
                return 0;
            }
            Object count = gc.invoke(adapter);
            return count instanceof Integer ? ((Integer) count).intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void installRefreshAdHooks(XposedModule module, ClassLoader loader) {
        try {
            Class<?> tl = Class.forName("com.scwang.smartrefresh.layout.header.TwoLevelHeader", false, loader);
            Field enableField = tl.getDeclaredField("j");
            enableField.setAccessible(true);
            twoLevelHeaderClass = tl;
            twoLevelEnableField = enableField;

            Class<?> gh = Class.forName("com.sf.view.ui.SFGirlTwoLevelRefreshHeader", false, loader);
            Field sfField = gh.getDeclaredField("q");
            sfField.setAccessible(true);
            girlTwoLevelHeaderClass = gh;
            girlSecondFloorField = sfField;
            secondFloorViewClass = Class.forName("com.sf.view.ui.SFRefreshSecondFloorView", false, loader);

            for (Method m : gh.getDeclaredMethods()) {
                String name = m.getName();
                if (("setHomePageRefreshPush".equals(name) && m.getParameterCount() == 1)
                        || ("z".equals(name) && m.getParameterCount() == 0)) {
                    module.hook(m).setId("blbhook-sweeper-refresh-" + name).intercept(chain -> {
                        Object res = chain.proceed();
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            syncRefreshHeaderPolicy(chain.getThisObject(), null, PurifyConfig.shared(), true);
                        }
                        return res;
                    });
                }
            }

            for (Method m : tl.getDeclaredMethods()) {
                String name = m.getName();
                if ("l".equals(name) && m.getParameterCount() == 5) {
                    module.hook(m).setId("blbhook-sweeper-twolevel-moving").intercept(chain -> {
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            Object self = chain.getThisObject();
                            if (isRefreshTwoLevelHeader(self)) {
                                syncRefreshHeaderPolicy(self, null, PurifyConfig.shared(), true);
                            }
                        }
                        return chain.proceed();
                    });
                } else if ("g".equals(name) && m.getParameterCount() == 3) {
                    module.hook(m).setId("blbhook-sweeper-twolevel-state").intercept(chain -> {
                        if (Looper.myLooper() == Looper.getMainLooper()) {
                            Object self = chain.getThisObject();
                            if (isRefreshTwoLevelHeader(self)) {
                                PurifyConfig cfg = PurifyConfig.shared();
                                syncRefreshHeaderPolicy(self, null, cfg, true);
                                if (cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD)) {
                                    Object newState = chain.getArg(2);
                                    if (newState != null && newState.toString().contains("TwoLevel")) {
                                        return null;
                                    }
                                }
                            }
                        }
                        return chain.proceed();
                    });
                }
            }

            try {
                Class<?> cb = Class.forName("com.sf.view.ui.SFGirlTwoLevelRefreshHeader$a", false, loader);
                for (Method m : cb.getDeclaredMethods()) {
                    if ("a".equals(m.getName()) && m.getParameterCount() == 1
                            && m.getReturnType() == boolean.class) {
                        module.hook(m).setId("blbhook-sweeper-twolevel-cb").intercept(chain -> {
                            if (PurifyConfig.shared().isEffective(PurifySpec.KEY_LIB_REFRESH_AD)) {
                                return Boolean.FALSE;
                            }
                            return chain.proceed();
                        });
                    }
                }
            } catch (Throwable ignored) {
            }
        } catch (Throwable error) {
            Log.w(TAG, "Failed to hook refresh two-level header: " + error.getClass().getSimpleName());
        }
    }

    private boolean isRefreshTwoLevelHeader(Object obj) {
        if (obj == null) {
            return false;
        }
        Class<?> gh = girlTwoLevelHeaderClass;
        if (gh != null && gh.isInstance(obj)) {
            return true;
        }
        Class<?> tl = twoLevelHeaderClass;
        if (tl != null && tl.isInstance(obj) && obj instanceof ViewGroup) {
            return findSecondFloorChild((ViewGroup) obj) != null;
        }
        return false;
    }

    private View findSecondFloorChild(Object header) {
        if (header == null) {
            return null;
        }
        Field qField = girlSecondFloorField;
        Class<?> gh = girlTwoLevelHeaderClass;
        if (qField != null && gh != null && gh.isInstance(header)) {
            try {
                Object val = qField.get(header);
                if (val instanceof View) {
                    return (View) val;
                }
            } catch (Throwable ignored) {
            }
        }
        if (header instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) header;
            Class<?> sfCls = secondFloorViewClass;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (child == null) {
                    continue;
                }
                if ((sfCls != null && sfCls.isInstance(child))
                        || child.getClass().getName().endsWith("SFRefreshSecondFloorView")) {
                    return child;
                }
            }
        }
        return null;
    }

    private void syncRefreshHeaderPolicy(Object header, Plan plan, PurifyConfig cfg, boolean immediate) {
        if (header == null || cfg == null) {
            return;
        }
        boolean block = cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD);
        Field enableField = twoLevelEnableField;
        Class<?> tl = twoLevelHeaderClass;
        if (enableField != null && tl != null && tl.isInstance(header)) {
            try {
                if (block) {
                    boolean cur = enableField.getBoolean(header);
                    if (!savedTwoLevelEnabled.containsKey(header)) {
                        savedTwoLevelEnabled.put(header, Boolean.valueOf(cur));
                    }
                    if (cur) {
                        enableField.setBoolean(header, false);
                    }
                } else {
                    Boolean saved = savedTwoLevelEnabled.remove(header);
                    if (saved != null) {
                        enableField.setBoolean(header, saved.booleanValue());
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        View secondFloor = findSecondFloorChild(header);
        if (secondFloor != null) {
            syncSecondFloorView(secondFloor, plan, block, immediate);
        }
    }

    private void syncSecondFloorView(View sfView, Plan plan, boolean block, boolean immediate) {
        if (sfView == null) {
            return;
        }
        Context ctx = sfView.getContext();
        View img = ctx != null ? HostIds.find(sfView, ctx, "second_floor_img") : null;
        View tips = ctx != null ? HostIds.find(sfView, ctx, "refresh_tips_layout") : null;
        if (block) {
            suppressRefreshClicks(sfView);
            suppressRefreshClicks(img);
            suppressRefreshClicks(tips);
            if (plan != null) {
                plan.hideGuarded(sfView, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD);
                if (img != null) {
                    plan.hideGuarded(img, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD);
                }
                if (tips != null) {
                    plan.hideGuarded(tips, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD);
                }
            } else if (immediate) {
                applyImmediateHide(null, sfView, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD, null, true);
                if (img != null) {
                    applyImmediateHide(null, img, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD, null, true);
                }
                if (tips != null) {
                    applyImmediateHide(null, tips, Mode.GONE, PurifySpec.KEY_LIB_REFRESH_AD, null, true);
                }
            }
        } else {
            restoreRefreshClickable(sfView);
            restoreRefreshClickable(img);
            restoreRefreshClickable(tips);
        }
    }

    private void suppressRefreshClicks(View v) {
        if (v == null) {
            return;
        }
        if (!savedRefreshClickable.containsKey(v)) {
            savedRefreshClickable.put(v, Boolean.valueOf(v.isClickable()));
        }
        if (v.isClickable()) {
            v.setClickable(false);
        }
    }

    private void restoreRefreshClickable(View v) {
        if (v == null) {
            return;
        }
        Boolean orig = savedRefreshClickable.remove(v);
        if (orig != null && v.isClickable() != orig.booleanValue()) {
            v.setClickable(orig.booleanValue());
        }
    }

    private void syncRefreshHeaderTree(View root, Plan plan, PurifyConfig cfg, boolean immediate) {
        if (root == null || cfg == null) {
            return;
        }
        Context ctx = root.getContext();
        if (ctx == null) {
            return;
        }
        View refresh = HostIds.find(root, ctx, "swiperefreshlayout");
        if (refresh instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) refresh;
            for (int i = 0; i < vg.getChildCount(); i++) {
                View child = vg.getChildAt(i);
                if (isRefreshTwoLevelHeader(child)) {
                    syncRefreshHeaderPolicy(child, plan, cfg, immediate);
                } else if (child != null
                        && ((secondFloorViewClass != null && secondFloorViewClass.isInstance(child))
                        || child.getClass().getName().endsWith("SFRefreshSecondFloorView"))) {
                    syncSecondFloorView(child, plan, cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD), immediate);
                }
            }
        }
        View img = HostIds.find(root, ctx, "second_floor_img");
        if (img != null && img.getParent() instanceof View) {
            View parent = (View) img.getParent();
            View sfRoot = (parent.getParent() instanceof View
                    && ((secondFloorViewClass != null && secondFloorViewClass.isInstance(parent.getParent()))
                    || parent.getParent().getClass().getName().endsWith("SFRefreshSecondFloorView")))
                    ? (View) parent.getParent() : parent;
            syncSecondFloorView(sfRoot, plan, cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD), immediate);
        }
    }

    private Object handleLibraryPagerTouch(XposedInterface.Chain chain, boolean interceptPhase) {
        if (!hasLibraryPagerPolicies || Looper.myLooper() != Looper.getMainLooper()) {
            return TOUCH_PASSTHROUGH;
        }
        Object self = chain.getThisObject();
        if (!(self instanceof View)) {
            return TOUCH_PASSTHROUGH;
        }
        View vp = (View) self;
        boolean[] hiddenByPos = libraryPagerPolicies.get(vp);
        if (hiddenByPos == null || !PurifySpec.hasHiddenPagerTab(hiddenByPos)) {
            return TOUCH_PASSTHROUGH;
        }
        Object arg0 = chain.getArg(0);
        if (!(arg0 instanceof MotionEvent)) {
            return TOUCH_PASSTHROUGH;
        }
        MotionEvent ev = (MotionEvent) arg0;
        PagerTouchState st = pagerTouchStates.get(vp);
        if (st == null) {
            st = new PagerTouchState(ViewConfiguration.get(vp.getContext()).getScaledTouchSlop());
            pagerTouchStates.put(vp, st);
        }

        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            st.downX = ev.getX();
            st.downY = ev.getY();
            st.mode = PagerTouchState.MODE_NONE;
            return TOUCH_PASSTHROUGH;
        }
        if (action == MotionEvent.ACTION_CANCEL) {
            st.mode = PagerTouchState.MODE_NONE;
            return TOUCH_PASSTHROUGH;
        }
        if (action == MotionEvent.ACTION_UP) {
            boolean wasBlocked = (st.mode == PagerTouchState.MODE_BLOCKED);
            st.mode = PagerTouchState.MODE_NONE;
            if (wasBlocked) {
                if (!interceptPhase) {
                    deliverCancelledPagerEvent(chain, ev);
                }
                return Boolean.TRUE;
            }
            return TOUCH_PASSTHROUGH;
        }
        if (action != MotionEvent.ACTION_MOVE) {
            return TOUCH_PASSTHROUGH;
        }
        if (st.mode == PagerTouchState.MODE_PASS) {
            return TOUCH_PASSTHROUGH;
        }
        if (st.mode == PagerTouchState.MODE_BLOCKED) {
            return Boolean.TRUE;
        }

        float dx = ev.getX() - st.downX;
        float dy = ev.getY() - st.downY;
        float absDx = Math.abs(dx);
        float absDy = Math.abs(dy);
        float lockSlop = Math.max(4f, st.touchSlop * 0.45f);

        if (absDy > st.touchSlop && absDy >= absDx) {
            st.mode = PagerTouchState.MODE_PASS;
            return TOUCH_PASSTHROUGH;
        }
        if (absDx > lockSlop && absDx > absDy * 1.1f) {
            if (canDescendantScrollHorizontally(vp, vp, (int) -dx, ev.getX(), ev.getY())) {
                st.mode = PagerTouchState.MODE_PASS;
                return TOUCH_PASSTHROUGH;
            }
            int cur = invokeGetCurrentItem(vp);
            if (PurifySpec.isHorizontalDragBlocked(hiddenByPos, cur, dx)) {
                st.mode = PagerTouchState.MODE_BLOCKED;
                deliverCancelledPagerEvent(chain, ev);
                return Boolean.TRUE;
            }
            st.mode = PagerTouchState.MODE_PASS;
        }
        return TOUCH_PASSTHROUGH;
    }

    private static void deliverCancelledPagerEvent(XposedInterface.Chain chain, MotionEvent src) {
        MotionEvent cancel = MotionEvent.obtain(src);
        cancel.setAction(MotionEvent.ACTION_CANCEL);
        try {
            chain.proceed(new Object[] {cancel});
        } catch (Throwable ignored) {
        } finally {
            cancel.recycle();
        }
    }

    private Object handleLibraryPagerSetCurrentItem(XposedInterface.Chain chain, boolean hasSmoothArg)
            throws Throwable {
        if (!hasLibraryPagerPolicies || internalPagerWrite
                || Looper.myLooper() != Looper.getMainLooper()) {
            return chain.proceed();
        }
        Object self = chain.getThisObject();
        if (!(self instanceof View)) {
            return chain.proceed();
        }
        View vp = (View) self;
        boolean[] hiddenByPos = libraryPagerPolicies.get(vp);
        if (hiddenByPos == null || !PurifySpec.hasHiddenPagerTab(hiddenByPos)) {
            return chain.proceed();
        }
        Object arg0 = chain.getArg(0);
        if (!(arg0 instanceof Integer)) {
            return chain.proceed();
        }
        int requested = ((Integer) arg0).intValue();
        int cur = invokeGetCurrentItem(vp);
        int safeTarget = PurifySpec.resolveVisiblePagerTarget(hiddenByPos, cur, requested);
        if (safeTarget != requested) {
            Object[] args = chain.getArgs().toArray();
            args[0] = Integer.valueOf(safeTarget);
            if (hasSmoothArg && args.length >= 2) {
                args[1] = Boolean.FALSE;
            }
            return chain.proceed(args);
        }
        if (hasSmoothArg && Boolean.TRUE.equals(chain.getArg(1))
                && PurifySpec.shouldSuppressSmoothScroll(hiddenByPos, cur, safeTarget)) {
            Object[] args = chain.getArgs().toArray();
            args[1] = Boolean.FALSE;
            return chain.proceed(args);
        }
        return chain.proceed();
    }

    private boolean enforceLibraryPager(Activity host) {
        if (!hasLibraryPagerPolicies || libraryPagerPolicies.isEmpty()) {
            return false;
        }
        Window w = host.getWindow();
        View decor = w != null ? w.getDecorView() : null;
        if (decor == null) {
            return false;
        }
        boolean changed = false;
        for (Map.Entry<View, boolean[]> entry : libraryPagerPolicies.entrySet()) {
            View vp = entry.getKey();
            boolean[] hiddenByPos = entry.getValue();
            if (vp == null || hiddenByPos == null || !vp.isAttachedToWindow()
                    || vp.getRootView() != decor || !vp.isShown()) {
                continue;
            }
            int cur = invokeGetCurrentItem(vp);
            if (cur >= 0 && cur < hiddenByPos.length && hiddenByPos[cur]) {
                int first = PurifySpec.firstVisiblePagerIndex(hiddenByPos);
                if (first >= 0 && first != cur) {
                    setCurrentItemImmediate(vp, first);
                    changed = true;
                }
            }
        }
        return changed;
    }

    private int invokeGetCurrentItem(View vp) {
        Method m = vpGetCurrentItemMethod;
        if (vp == null || m == null) {
            return 0;
        }
        try {
            Object res = m.invoke(vp);
            return res instanceof Integer ? ((Integer) res).intValue() : 0;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    private void setCurrentItemImmediate(View vp, int item) {
        Method m = vpSetCurrentItem2Method;
        if (vp == null || m == null) {
            return;
        }
        boolean prev = internalPagerWrite;
        internalPagerWrite = true;
        try {
            m.invoke(vp, Integer.valueOf(item), Boolean.FALSE);
        } catch (Throwable ignored) {
        } finally {
            internalPagerWrite = prev;
        }
    }

    private static boolean canDescendantScrollHorizontally(View root, View v, int dx, float x, float y) {
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            int sx = v.getScrollX();
            int sy = v.getScrollY();
            for (int i = g.getChildCount() - 1; i >= 0; i--) {
                View child = g.getChildAt(i);
                if (child == null || child.getVisibility() != View.VISIBLE) {
                    continue;
                }
                float localX = x + sx;
                float localY = y + sy;
                if (localX >= child.getLeft() && localX < child.getRight()
                        && localY >= child.getTop() && localY < child.getBottom()) {
                    if (canDescendantScrollHorizontally(root, child, dx,
                            localX - child.getLeft(), localY - child.getTop())) {
                        return true;
                    }
                }
            }
        }
        return v != root && v.canScrollHorizontally(dx);
    }

    public void onActivityCreated(final Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        if (!isSupportedActivity(activity.getClass().getName())) {
            return;
        }
        activeActivityRef = new WeakReference<Activity>(activity);
        ensureObservers(activity);
        sweep(activity);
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
     * Collapses/hides & guards ad/promo elements before layout measure so nothing flashes for even 1 frame.
     */
    public void onWatchedLayoutInflated(View view, String layoutName) {
        if (view == null || layoutName == null || Looper.myLooper() != Looper.getMainLooper()) {
            return;
        }
        PurifyConfig cfg = PurifyConfig.shared();
        if (!cfg.isMasterEnabled()) {
            return;
        }
        anyUnassignedInflatePending = true;
        String collapseRule = PurifySpec.collapseRuleForWatchedLayout(layoutName);
        if (collapseRule != null) {
            if (cfg.isEffective(collapseRule)) {
                applyImmediateHide(null, view, Mode.COLLAPSE_HEIGHT, collapseRule, null, true);
            }
            return;
        }
        Context ctx = view.getContext();
        if (ctx == null) {
            return;
        }
        if ("sf_novel_detail_item".equals(layoutName) || "sf_bookdetail_top_layout".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_HONOR_MARQUEE)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "marqueeViewBox"),
                        Mode.GONE, PurifySpec.KEY_DETAIL_HONOR_MARQUEE, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, true,
                        "tags_layout", "llt_bookdetail_noveltag");
            }
            return;
        }
        if ("sf_detail_info_layout".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_TIP)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "guild_yuepiao"),
                        Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_TICKET_TIP, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_ACT_BANNERS)) {
                hideImmediateIds(ctx, view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_ACT_BANNERS, true,
                        "welfareProgressView", "memberFreeLayout");
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "systags_layout"),
                        Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, null, true);
            }
            return;
        }
        if ("sf_noveldetail_base_menu_layout".equals(layoutName)) {
            boolean hideReward = cfg.isEffective(PurifySpec.KEY_DETAIL_REWARD_CARD);
            boolean hideTicket = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_CARD);
            if (hideReward && hideTicket) {
                applyImmediateHide(null, view, Mode.COLLAPSE_HEIGHT,
                        PurifySpec.KEY_DETAIL_REWARD_CARD, PurifySpec.KEY_DETAIL_TICKET_CARD, true);
            } else {
                if (hideReward) {
                    applyImmediateHide(null, findCardByText(view, "去打赏"),
                            Mode.GONE, PurifySpec.KEY_DETAIL_REWARD_CARD, null, true);
                }
                if (hideTicket) {
                    applyImmediateHide(null, findCardByText(view, "去投票"),
                            Mode.GONE, PurifySpec.KEY_DETAIL_TICKET_CARD, null, true);
                }
            }
            return;
        }
        if ("dy_sf_detail_danmaku_item_layout".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_SUPPORTER_TICKER)) {
                hideImmediateIds(ctx, view, Mode.COLLAPSE_HEIGHT,
                        PurifySpec.KEY_DETAIL_SUPPORTER_TICKER, true,
                        "danmuku_item", "margin_view");
            }
            return;
        }
        if ("sf_activity_novel_listdetail".equals(layoutName)
                || "dy_cn_activity_chat_novel_detail".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_FLOAT_MASCOT)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_DETAIL_FLOAT_MASCOT, true,
                        IDS_DETAIL_FLOAT_MASCOT);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_CARD_REWARD)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_DETAIL_CARD_REWARD, true,
                        IDS_DETAIL_CARD_REWARD);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_TIP)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "guild_yuepiao"),
                        Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_TICKET_TIP, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_ACT_BANNERS)) {
                hideImmediateIds(ctx, view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_ACT_BANNERS, true,
                        IDS_DETAIL_ACT_BANNERS);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_HONOR_MARQUEE)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "marqueeViewBox"),
                        Mode.GONE, PurifySpec.KEY_DETAIL_HONOR_MARQUEE, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, true,
                        IDS_DETAIL_TAGS);
            }
            return;
        }
        if ("sf_item_recommend_hot_push".equals(layoutName)) {
            boolean hideTips = cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE);
            boolean hideWantLook = cfg.isEffective(PurifySpec.KEY_LIB_WANT_LOOK);
            if (hideTips || hideWantLook) {
                View tips = HostIds.find(view, ctx, "tips_cancel");
                if (tips != null) {
                    applyImmediateHide(null, tips, Mode.GONE,
                            hideTips ? PurifySpec.KEY_LIB_TIPS_BUBBLE : PurifySpec.KEY_LIB_WANT_LOOK,
                            null, true);
                }
            }
            if (hideWantLook) {
                View titleRow = HostIds.find(view, ctx, "hot_push_title_layout");
                if (titleRow instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) titleRow;
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View c = g.getChildAt(i);
                        if (isWantLookView(c)) {
                            applyImmediateHide(null, c, Mode.GONE,
                                    PurifySpec.KEY_LIB_WANT_LOOK, null, true);
                        }
                    }
                }
            }
            return;
        }
        if ("refresh_header_second_floor_view".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD)) {
                syncSecondFloorView(view, null, true, true);
            }
            return;
        }
        if ("sf_fragment_recommend_homepage".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_LIB_REFRESH_AD)) {
                syncRefreshHeaderTree(view, null, cfg, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_LIB_QUICK_NAV)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_LIB_QUICK_NAV, true,
                        IDS_LIB_QUICK_NAV);
            }
            if (cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_LIB_TIPS_BUBBLE, true,
                        IDS_LIB_TIPS);
            }
            return;
        }
        if ("sf_fragment_library".equals(layoutName)) {
            boolean hideTabsAll = cfg.isEffective(PurifySpec.KEY_LIB_TABS);
            boolean hideDianya = cfg.isEffective(PurifySpec.KEY_LIB_DIANYA);
            boolean hideSearch = cfg.isEffective(PurifySpec.KEY_LIB_SEARCH);
            boolean hideHistory = cfg.isEffective(PurifySpec.KEY_LIB_HISTORY);
            if (hideTabsAll && hideDianya) {
                applyImmediateHide(null, HostIds.find(view, ctx, "rlt_top_layout_wrap"),
                        Mode.GONE, null, null, false);
            } else {
                if (hideTabsAll) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "tl_tab"),
                            Mode.GONE, PurifySpec.KEY_LIB_TABS, null, false);
                }
                if (hideDianya) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "dianya_enter"),
                            Mode.GONE, PurifySpec.KEY_LIB_DIANYA, null, true);
                }
            }
            if (hideSearch) {
                applyImmediateHide(null, HostIds.find(view, ctx, "search_layout"),
                        Mode.GONE, PurifySpec.KEY_LIB_SEARCH, null, true);
            }
            if (hideHistory) {
                applyImmediateHide(null, HostIds.find(view, ctx, "reader_history_icon"),
                        Mode.GONE, PurifySpec.KEY_LIB_HISTORY, null, true);
            }
            if (hideTabsAll && hideDianya && hideSearch && hideHistory) {
                hideImmediateIds(ctx, view, Mode.GONE, null, false,
                        "rlt_title", "viewSpace", "rlt_space_layout1", "diy_main_bg", "white_margin_layout");
            }
            if (cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_LIB_TIPS_BUBBLE, true, IDS_LIB_TIPS);
            }
            if (cfg.isEffective(PurifySpec.KEY_LIB_FIRST_REG)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "firstRegRewardFlower"),
                        Mode.GONE, PurifySpec.KEY_LIB_FIRST_REG, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_LIB_QUICK_NAV)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_LIB_QUICK_NAV, true, IDS_LIB_QUICK_NAV);
            }
            if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "pop_container"),
                        Mode.GONE, PurifySpec.KEY_POPUP_OVERLAY_HOST, null, true);
            }
            return;
        }
        if ("sf_fragment_shelf".equals(layoutName)) {
            boolean hideEdit = cfg.isEffective(PurifySpec.KEY_SHELF_EDIT_PUSH);
            boolean hideWant = cfg.isEffective(PurifySpec.KEY_SHELF_WANT_LOOK);
            boolean hideSign = cfg.isEffective(PurifySpec.KEY_SHELF_SIGN_BTN);
            View cover = HostIds.find(view, ctx, "top_recommend_cover");
            View want = HostIds.find(view, ctx, "wantlookLayout");
            View sign = HostIds.find(view, ctx, "sign_container");
            View sticky = HostIds.find(view, ctx, "stickyMarginView");
            if (hideEdit && hideWant && hideSign) {
                View promoRel = (cover != null && cover.getParent() instanceof View)
                        ? (View) cover.getParent() : null;
                if (promoRel != null) {
                    applyImmediateHide(null, promoRel, Mode.COLLAPSE_HEIGHT, null, null, false);
                    View promoWrap = (promoRel.getParent() instanceof View)
                            ? (View) promoRel.getParent() : null;
                    if (promoWrap != null
                            && HostIds.find(promoWrap, ctx, "stickyMarginView") == null
                            && HostIds.find(promoWrap, ctx, "pocket_scroll_layout") == null) {
                        applyImmediateHide(null, promoWrap, Mode.COLLAPSE_HEIGHT, null, null, false);
                    }
                }
                hideImmediateIds(ctx, view, Mode.GONE, null, false, IDS_SHELF_ALL_PROMO);
                applyImmediateHide(null, sticky, Mode.COLLAPSE_HEIGHT, null, null, false);
            } else {
                if (hideEdit) {
                    applyImmediateHide(null, cover, hideSign ? Mode.GONE : Mode.INVISIBLE,
                            PurifySpec.KEY_SHELF_EDIT_PUSH, null, true);
                    hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_SHELF_EDIT_PUSH, true,
                            IDS_SHELF_EDIT_PUSH);
                }
                if (hideWant) {
                    applyImmediateHide(null, want, Mode.GONE, PurifySpec.KEY_SHELF_WANT_LOOK, null, true);
                }
                if (hideSign) {
                    applyImmediateHide(null, sign, Mode.GONE, PurifySpec.KEY_SHELF_SIGN_BTN, null, true);
                }
            }
            if (cfg.isEffective(PurifySpec.KEY_SHELF_TIPS_BAR)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "layoutTips"),
                        Mode.GONE, PurifySpec.KEY_SHELF_TIPS_BAR, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_SHELF_TOP_BG)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "top_action_bg_image_view"),
                        Mode.INVISIBLE, PurifySpec.KEY_SHELF_TOP_BG, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_SHELF_POCKETS)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "pocket_scroll_layout"),
                        Mode.GONE, PurifySpec.KEY_SHELF_POCKETS, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_SHELF_FILTER)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "shelfFilter"),
                        Mode.GONE, PurifySpec.KEY_SHELF_FILTER, null, true);
            }
            return;
        }
        if ("sf_fragment_mine".equals(layoutName) || "dy_sf_fragment_mine".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_MINE_AD_BANNER)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "adView"),
                        Mode.GONE, PurifySpec.KEY_MINE_AD_BANNER, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_MEMBER_BANNER)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_MINE_MEMBER_BANNER, true,
                        IDS_MINE_MEMBER_BANNER);
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_LOTTERY)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "my_lottery_layout"),
                        Mode.GONE, PurifySpec.KEY_MINE_LOTTERY, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_TIPS_ART)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_MINE_TIPS_ART, true,
                        IDS_MINE_TIPS_ART);
                View loginHeader = HostIds.find(view, ctx, "top_menu_login_layout");
                if (loginHeader instanceof ViewGroup) {
                    ViewGroup g = (ViewGroup) loginHeader;
                    for (int i = 0; i < g.getChildCount(); i++) {
                        View child = g.getChildAt(i);
                        if (child != null && child.getId() == View.NO_ID && child instanceof ImageView) {
                            applyImmediateHide(null, child, Mode.GONE, PurifySpec.KEY_MINE_TIPS_ART, null, true);
                        }
                    }
                }
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_AWARD_ROW)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_MINE_AWARD_ROW, true,
                        "award_layout", "fuli_line");
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_CHANGE_BTN)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "my_change_btn"),
                        Mode.GONE, PurifySpec.KEY_MINE_CHANGE_BTN, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_MINE_PROMO_ROWS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_MINE_PROMO_ROWS, true,
                        "llt_expand_menu", "my_expand_layout");
            }
            return;
        }
        if ("sf_fragment_feed_view_page".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_FEED_AUTHOR_REDPACKET)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "imgAuthorRedPacket"),
                        Mode.GONE, PurifySpec.KEY_FEED_AUTHOR_REDPACKET, null, true);
            }
            return;
        }
        if ("blb_reader_fragment_reading".equals(layoutName)
                || "blb_reader_fragment_layout_page_last".equals(layoutName)
                || "blb_reader_fragment_layout_page_last2".equals(layoutName)
                || "dy_blb_reader_fragment_layout_page_last".equals(layoutName)
                || "sf_comic_reader_layout_page_last".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_SHARE_GUIDE, true,
                        IDS_READER_SHARE_GUIDE);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_FLOAT_OP)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_FLOAT_OP, true,
                        IDS_READER_FLOAT_OP);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_CARD_REWARD)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_CARD_REWARD, true,
                        IDS_READER_CARD_REWARD);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_END_ACT)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_END_ACT, true,
                        IDS_READER_END_ACT);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_END_GOODS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_END_GOODS, true,
                        IDS_READER_END_GOODS);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_END_RECS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_END_RECS, true,
                        IDS_READER_END_RECS);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_END_SOCIAL)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_END_SOCIAL, true,
                        IDS_READER_END_SOCIAL);
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_END_ACTIONS)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_READER_END_ACTIONS, true,
                        IDS_READER_END_ACTIONS);
            }
            return;
        }
        if ("sf_activity_main".equals(layoutName)
                || "main_page".equals(layoutName)
                || "main_page_normal".equals(layoutName)
                || "main_page_diy".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_POPUP_BOTTOM_BAR)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_POPUP_BOTTOM_BAR, true,
                        "pushContainer", "shelfPushContainer");
            }
            if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "pop_container"),
                        Mode.GONE, PurifySpec.KEY_POPUP_OVERLAY_HOST, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_ENTIRE_BAR)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_NAV_ENTIRE_BAR, true,
                        "main_tab_layout", "diy_main_tab_layout");
            } else if (cfg.isEffective(PurifySpec.KEY_NAV_BEAUTIFY)) {
                hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_NAV_BEAUTIFY, true,
                        "main_tab_layout", "diy_main_tab_layout");
            } else {
                if (cfg.isEffective(PurifySpec.KEY_NAV_CENTER_ACT)) {
                    hideImmediateIds(ctx, view, Mode.GONE, PurifySpec.KEY_NAV_CENTER_ACT, true,
                            "main_center_image", "main_tab_center");
                }
                if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_SHELF)) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "main_tab_container1"),
                            Mode.GONE, PurifySpec.KEY_NAV_TAB_SHELF, null, true);
                }
                if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_LIBRARY)) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "main_tab_container2"),
                            Mode.GONE, PurifySpec.KEY_NAV_TAB_LIBRARY, null, true);
                }
                if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_COMMUNITY)) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "main_tab_container3"),
                            Mode.GONE, PurifySpec.KEY_NAV_TAB_COMMUNITY, null, true);
                }
                if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_MINE)) {
                    applyImmediateHide(null, HostIds.find(view, ctx, "main_tab_container5"),
                            Mode.GONE, PurifySpec.KEY_NAV_TAB_MINE, null, true);
                }
            }
            return;
        }
        if ("sf_activity_search_book_list".equals(layoutName)) {
            if (cfg.isEffective(PurifySpec.KEY_SEARCH_HOT_KEYS)) {
                applyImmediateHide(null, HostIds.find(view, ctx, "search_hot_layout_section"),
                        Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_KEYS, null, true);
            }
            if (cfg.isEffective(PurifySpec.KEY_SEARCH_HOT_RANKS)) {
                hideImmediateIds(ctx, view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_RANKS, true,
                        IDS_SEARCH_HOT_RANKS);
            }
            if (cfg.isEffective(PurifySpec.KEY_SEARCH_BANNERS_RECS)) {
                hideImmediateIds(ctx, view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_BANNERS_RECS, true,
                        IDS_SEARCH_BANNERS_RECS);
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
                    boolean changed = false;
                    if (!insideSweep && (anyUnassignedInflatePending
                            || Boolean.TRUE.equals(pendingPreDrawSweep.remove(decor)))) {
                        anyUnassignedInflatePending = false;
                        pendingPreDrawSweep.remove(decor);
                        if (sweepInternal(host)) {
                            changed = true;
                        }
                    }
                    changed |= enforceInflatedHides(host, decor, PurifyConfig.shared());
                    changed |= enforceActiveHides(host);
                    changed |= enforceTrackedRecyclers(host);
                    changed |= enforceLibraryPager(host);
                    enforceActiveHeaderSpacers(host);
                    enforceActiveHeightOverrides(host);
                    enforceActiveHeaderElevations(host);
                    enforceActiveHeaderForegrounds(host);
                    enforceActiveHeaderBackgrounds(host);
                    enforceLibraryStatusBar(host);
                    String hostName = host.getClass().getName();
                    if (ACT_MAIN.equals(hostName) || ACT_MAIN_DY.equals(hostName)) {
                        NavBarOverlay.syncSelectionThrottled(host);
                    }
                    if (changed) {
                        Integer c = preDrawCancels.get(decor);
                        int count = c != null ? c.intValue() : 0;
                        if (count < 3) {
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
        if (SettingsSheet.isShowing(activity)) {
            return;
        }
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

    private boolean enforceInflatedHides(Activity activity, View decor, PurifyConfig cfg) {
        if (inflatedHidden.isEmpty()) {
            return false;
        }
        boolean changed = false;
        List<View> keys = new ArrayList<View>(inflatedHidden.keySet());
        for (int i = 0; i < keys.size(); i++) {
            View v = keys.get(i);
            if (v == null) {
                continue;
            }
            HideEntry he = inflatedHidden.get(v);
            if (he == null) {
                continue;
            }
            if (!he.isEffective(cfg)) {
                inflatedHidden.remove(v);
                restore(v);
                continue;
            }
            if (v.isAttachedToWindow() && v.getRootView() == decor) {
                if (enforceSingleHide(v, he.mode)) {
                    changed = true;
                }
            }
        }
        return changed;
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
        boolean prevInternal = internalMutation;
        internalMutation = true;
        try {
            if (v.getAnimation() != null) {
                v.clearAnimation();
                changed = true;
            }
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
        } finally {
            internalMutation = prevInternal;
        }
        return changed;
    }

    private void recordHostRequestedVisibility(View v, int requestedVis) {
        SavedState st = savedStates.get(v);
        if (st != null) {
            st.visSaved = true;
            st.visibility = requestedVis;
        } else {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            savedStates.put(v, new SavedState(true, requestedVis,
                    false, lp != null ? lp.height : 0,
                    false, 0, false, 0, false, null, false, 1f));
        }
    }

    private void hideImmediateIds(Context ctx, View root, Mode mode,
                                  String ruleKey, boolean guard, String... names) {
        for (int i = 0; i < names.length; i++) {
            View found = HostIds.find(root, ctx, names[i]);
            if (found != null) {
                applyImmediateHide(null, found, mode, ruleKey, null, guard);
            }
        }
    }

    private boolean applyImmediateHide(Activity activity, View v, Mode mode, String ruleKey) {
        return applyImmediateHide(activity, v, mode, ruleKey, null, true);
    }

    private boolean applyImmediateHide(Activity activity, View v, Mode mode,
                                       String ruleKey, String secondRuleKey, boolean guard) {
        if (v == null) {
            return false;
        }
        boolean collapse = (mode == Mode.COLLAPSE_HEIGHT);
        saveIfNeeded(v, true, collapse, collapse, collapse, false, false);
        if (ruleKey != null) {
            hiddenRuleKeys.put(v, ruleKey);
        }
        HideEntry entry = new HideEntry(mode, ruleKey, secondRuleKey, guard);
        if (guard) {
            guardedViews.put(v, entry);
            hasGuardedViews = true;
        }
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

    private boolean isTrackedRecyclerView(ViewGroup rv) {
        for (Set<ViewGroup> set : trackedRecyclers.values()) {
            if (set != null && set.contains(rv)) {
                return true;
            }
        }
        return false;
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
        boolean hideTicketTip = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_TIP);
        boolean hideDetailAct = cfg.isEffective(PurifySpec.KEY_DETAIL_ACT_BANNERS);
        boolean hideDetailTags = cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS);
        boolean hideHonorMarquee = cfg.isEffective(PurifySpec.KEY_DETAIL_HONOR_MARQUEE);
        boolean hideRewardCard = cfg.isEffective(PurifySpec.KEY_DETAIL_REWARD_CARD);
        boolean hideTicketCard = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_CARD);

        int idAdView = HostIds.id(activity, "ad_view");
        int idActImageList = HostIds.id(activity, "actImageList");
        int idContestsTitle = HostIds.id(activity, "contests_title");
        int idSysTagsSec = HostIds.id(activity, "systags_layout_section");
        int idTipsCancel = HostIds.id(activity, "tips_cancel");
        int idHotPushTitle = HostIds.id(activity, "hot_push_title_layout");
        int idLuckyDraw = HostIds.id(activity, "layoutLuckyDraw");
        int idDanmaku = HostIds.id(activity, "danmuku_item");
        int idMarginView = HostIds.id(activity, "margin_view");
        int idDyMenuTab = HostIds.id(activity, "lltMenutTab");
        int idGuildYuepiao = HostIds.id(activity, "guild_yuepiao");
        int idWelfareProgress = HostIds.id(activity, "welfareProgressView");
        int idMemberFree = HostIds.id(activity, "memberFreeLayout");
        int idSysTags = HostIds.id(activity, "systags_layout");
        int idMarqueeBox = HostIds.id(activity, "marqueeViewBox");
        int idTagsLayout = HostIds.id(activity, "tags_layout");
        int idBookdetailTag = HostIds.id(activity, "llt_bookdetail_noveltag");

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
                        if (cfg.isEffective(collapseRule)
                                && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                                        collapseRule, null, true)) {
                            changed = true;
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
                    if ("sf_detail_info_layout".equals(layout)) {
                        if (enforceDetailInfoChild(activity, child, idGuildYuepiao, idWelfareProgress,
                                idMemberFree, idSysTags, hideTicketTip, hideDetailAct, hideDetailTags)) {
                            changed = true;
                        }
                        continue;
                    }
                    if ("sf_novel_detail_item".equals(layout)
                            || "sf_bookdetail_top_layout".equals(layout)) {
                        if (enforceDetailTopChild(activity, child, idMarqueeBox, idTagsLayout,
                                idBookdetailTag, hideHonorMarquee, hideDetailTags)) {
                            changed = true;
                        }
                        continue;
                    }
                    if ("sf_noveldetail_base_menu_layout".equals(layout)) {
                        if (enforceDetailBaseMenuChild(activity, child, hideRewardCard, hideTicketCard)) {
                            changed = true;
                        }
                        continue;
                    }
                    if ("dy_sf_detail_danmaku_item_layout".equals(layout)) {
                        if (hideTicker && enforceDyDanmakuChild(activity, child, idDanmaku, idMarginView)) {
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
                            PurifySpec.KEY_LIB_CAROUSEL, null, true)) {
                        changed = true;
                    }
                } else if ((idActImageList != 0 && child.findViewById(idActImageList) != null)
                        || (idContestsTitle != 0 && child.findViewById(idContestsTitle) != null)) {
                    hasKnownPromo = true;
                    if (hideAct && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_LIB_ACT_BANNER, null, true)) {
                        changed = true;
                    }
                } else if (idSysTagsSec != 0 && child.findViewById(idSysTagsSec) != null) {
                    hasKnownPromo = true;
                    if (hideTags && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_LIB_HOT_TAGS, null, true)) {
                        changed = true;
                    }
                } else if (idLuckyDraw != 0 && child.findViewById(idLuckyDraw) != null) {
                    hasKnownPromo = true;
                    if (hideFeedPromo && applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                            PurifySpec.KEY_FEED_PROMO_CARDS, null, true)) {
                        changed = true;
                    }
                } else if (idDanmaku != 0 && child.findViewById(idDanmaku) != null) {
                    hasKnownPromo = true;
                    if (hideTicker) {
                        if (idDyMenuTab != 0 && child.findViewById(idDyMenuTab) != null) {
                            if (enforceDyDanmakuChild(activity, child, idDanmaku, idMarginView)) {
                                changed = true;
                            }
                        } else if (applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_DETAIL_SUPPORTER_TICKER, null, true)) {
                            changed = true;
                        }
                    }
                } else if ((idGuildYuepiao != 0 && child.findViewById(idGuildYuepiao) != null)
                        || (idWelfareProgress != 0 && child.findViewById(idWelfareProgress) != null)
                        || (idMemberFree != 0 && child.findViewById(idMemberFree) != null)) {
                    hasKnownPromo = true;
                    if (enforceDetailInfoChild(activity, child, idGuildYuepiao, idWelfareProgress,
                            idMemberFree, idSysTags, hideTicketTip, hideDetailAct, hideDetailTags)) {
                        changed = true;
                    }
                } else if ((idMarqueeBox != 0 && child.findViewById(idMarqueeBox) != null)
                        || (idTagsLayout != 0 && child.findViewById(idTagsLayout) != null)
                        || (idBookdetailTag != 0 && child.findViewById(idBookdetailTag) != null)) {
                    hasKnownPromo = true;
                    if (enforceDetailTopChild(activity, child, idMarqueeBox, idTagsLayout,
                            idBookdetailTag, hideHonorMarquee, hideDetailTags)) {
                        changed = true;
                    }
                } else if ((idTipsCancel != 0 && child.findViewById(idTipsCancel) != null)
                        || (idHotPushTitle != 0 && child.findViewById(idHotPushTitle) != null)) {
                    hasKnownPromo = true;
                    if (enforceHotPushChild(activity, child, idTipsCancel, idHotPushTitle,
                            hideTips, hideWantLook)) {
                        changed = true;
                    }
                } else if ((hideRewardCard || hideTicketCard)
                        && child instanceof ViewGroup && ((ViewGroup) child).getChildCount() <= 8
                        && subtreeContainsAnyText(child, "去打赏", "去投票")) {
                    hasKnownPromo = true;
                    if (enforceDetailBaseMenuChild(activity, child, hideRewardCard, hideTicketCard)) {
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

    private boolean enforceDetailInfoChild(Activity activity, View child,
                                           int idGuildYuepiao, int idWelfareProgress,
                                           int idMemberFree, int idSysTags,
                                           boolean hideTicketTip, boolean hideDetailAct,
                                           boolean hideDetailTags) {
        boolean changed = false;
        if (hideTicketTip && idGuildYuepiao != 0) {
            if (applyImmediateHide(activity, child.findViewById(idGuildYuepiao),
                    Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_TICKET_TIP, null, true)) {
                changed = true;
            }
        }
        if (hideDetailAct) {
            if (idWelfareProgress != 0 && applyImmediateHide(activity,
                    child.findViewById(idWelfareProgress), Mode.COLLAPSE_HEIGHT,
                    PurifySpec.KEY_DETAIL_ACT_BANNERS, null, true)) {
                changed = true;
            }
            if (idMemberFree != 0 && applyImmediateHide(activity,
                    child.findViewById(idMemberFree), Mode.COLLAPSE_HEIGHT,
                    PurifySpec.KEY_DETAIL_ACT_BANNERS, null, true)) {
                changed = true;
            }
        }
        if (hideDetailTags && idSysTags != 0) {
            if (applyImmediateHide(activity, child.findViewById(idSysTags),
                    Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, null, true)) {
                changed = true;
            }
        }
        return changed;
    }

    private boolean enforceDetailTopChild(Activity activity, View child,
                                          int idMarqueeBox, int idTagsLayout, int idBookdetailTag,
                                          boolean hideHonorMarquee, boolean hideDetailTags) {
        boolean changed = false;
        if (hideHonorMarquee && idMarqueeBox != 0) {
            if (applyImmediateHide(activity, child.findViewById(idMarqueeBox),
                    Mode.GONE, PurifySpec.KEY_DETAIL_HONOR_MARQUEE, null, true)) {
                changed = true;
            }
        }
        if (hideDetailTags) {
            if (idTagsLayout != 0 && applyImmediateHide(activity,
                    child.findViewById(idTagsLayout), Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, null, true)) {
                changed = true;
            }
            if (idBookdetailTag != 0 && applyImmediateHide(activity,
                    child.findViewById(idBookdetailTag), Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, null, true)) {
                changed = true;
            }
        }
        return changed;
    }

    private boolean enforceDetailBaseMenuChild(Activity activity, View child,
                                               boolean hideReward, boolean hideTicket) {
        if (hideReward && hideTicket) {
            return applyImmediateHide(activity, child, Mode.COLLAPSE_HEIGHT,
                    PurifySpec.KEY_DETAIL_REWARD_CARD, PurifySpec.KEY_DETAIL_TICKET_CARD, true);
        }
        boolean changed = false;
        if (hideReward && applyImmediateHide(activity, findCardByText(child, "去打赏"),
                Mode.GONE, PurifySpec.KEY_DETAIL_REWARD_CARD, null, true)) {
            changed = true;
        }
        if (hideTicket && applyImmediateHide(activity, findCardByText(child, "去投票"),
                Mode.GONE, PurifySpec.KEY_DETAIL_TICKET_CARD, null, true)) {
            changed = true;
        }
        return changed;
    }

    private boolean enforceDyDanmakuChild(Activity activity, View child,
                                          int idDanmaku, int idMarginView) {
        boolean changed = false;
        if (idDanmaku != 0 && applyImmediateHide(activity, child.findViewById(idDanmaku),
                Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_SUPPORTER_TICKER, null, true)) {
            changed = true;
        }
        if (idMarginView != 0 && applyImmediateHide(activity, child.findViewById(idMarginView),
                Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_SUPPORTER_TICKER, null, true)) {
            changed = true;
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
                if (applyImmediateHide(activity, tips, Mode.GONE, rk, null, true)) {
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
                        if (applyImmediateHide(activity, c, Mode.GONE,
                                PurifySpec.KEY_LIB_WANT_LOOK, null, true)) {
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
        sweepInternal(activity);
    }

    private boolean sweepInternal(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) {
            return false;
        }
        Window window = activity.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return false;
        }
        boolean prevInside = insideSweep;
        insideSweep = true;
        try {
            Plan plan = new Plan();
            PurifyConfig cfg = PurifyConfig.shared();
            if (!cfg.isMasterEnabled()) {
                libraryPagerPolicies.clear();
                hasLibraryPagerPolicies = false;
            } else {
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
            boolean changed = applyPlan(activity, plan, cfg);
            // Runs after the plan so the header spacers' own save/restore never captures our fill.
            TopBarUnifier.apply(decor, activity,
                    cfg.isEffective(PurifySpec.KEY_BEAUTY_TOPBAR_UNIFY));
            return changed;
        } catch (Throwable error) {
            Log.w(TAG, "View sweep failed: " + error.getClass().getSimpleName());
            return false;
        } finally {
            insideSweep = prevInside;
        }
    }

    private void planMainActivity(Activity ctx, View decor, PurifyConfig cfg, Plan plan) {
        // 1. Bottom navigation bar & bottom floating promo bars & overlay host
        if (cfg.isEffective(PurifySpec.KEY_POPUP_BOTTOM_BAR)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_POPUP_BOTTOM_BAR, true,
                    "pushContainer", "shelfPushContainer");
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
            plan.hideGuarded(HostIds.find(decor, ctx, "pop_container"),
                    Mode.GONE, PurifySpec.KEY_POPUP_OVERLAY_HOST);
        }
        if (cfg.isEffective(PurifySpec.KEY_NAV_ENTIRE_BAR)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_NAV_ENTIRE_BAR, true,
                    "main_tab_layout", "diy_main_tab_layout");
            plan.zeroBottomMargin(HostIds.find(decor, ctx, "flContentContainer"));
        } else if (NavBarSpec.shouldShowBeautifyBar(cfg)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_NAV_BEAUTIFY, true,
                    "main_tab_layout", "diy_main_tab_layout");
            plan.zeroBottomMargin(HostIds.find(decor, ctx, "flContentContainer"));
        } else {
            if (cfg.isEffective(PurifySpec.KEY_NAV_CENTER_ACT)) {
                hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_NAV_CENTER_ACT, true,
                        "main_center_image", "main_tab_center");
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_SHELF)) {
                plan.hideGuarded(HostIds.find(decor, ctx, "main_tab_container1"),
                        Mode.GONE, PurifySpec.KEY_NAV_TAB_SHELF);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_LIBRARY)) {
                plan.hideGuarded(HostIds.find(decor, ctx, "main_tab_container2"),
                        Mode.GONE, PurifySpec.KEY_NAV_TAB_LIBRARY);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_COMMUNITY)) {
                plan.hideGuarded(HostIds.find(decor, ctx, "main_tab_container3"),
                        Mode.GONE, PurifySpec.KEY_NAV_TAB_COMMUNITY);
            }
            if (cfg.isEffective(PurifySpec.KEY_NAV_TAB_MINE)) {
                plan.hideGuarded(HostIds.find(decor, ctx, "main_tab_container5"),
                        Mode.GONE, PurifySpec.KEY_NAV_TAB_MINE);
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
            hideIds(ctx, shelfRoot, plan, Mode.GONE, null, false, IDS_SHELF_ALL_PROMO);
            plan.hide(want, Mode.GONE);
            plan.hide(sign, Mode.GONE);
            plan.hide(sticky, Mode.COLLAPSE_HEIGHT);
        } else {
            if (hideEdit) {
                plan.hideGuarded(cover, hideSign ? Mode.GONE : Mode.INVISIBLE,
                        PurifySpec.KEY_SHELF_EDIT_PUSH);
                hideIds(ctx, shelfRoot, plan, Mode.GONE, PurifySpec.KEY_SHELF_EDIT_PUSH, true,
                        IDS_SHELF_EDIT_PUSH);
            }
            if (hideWant) {
                plan.hideGuarded(want, Mode.GONE, PurifySpec.KEY_SHELF_WANT_LOOK);
            }
            if (hideSign) {
                plan.hideGuarded(sign, Mode.GONE, PurifySpec.KEY_SHELF_SIGN_BTN);
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_TIPS_BAR)) {
            plan.hideGuarded(HostIds.find(shelfRoot, ctx, "layoutTips"),
                    Mode.GONE, PurifySpec.KEY_SHELF_TIPS_BAR);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_TOP_BG)) {
            plan.hideGuarded(HostIds.find(shelfRoot, ctx, "top_action_bg_image_view"),
                    Mode.INVISIBLE, PurifySpec.KEY_SHELF_TOP_BG);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_POCKETS)) {
            plan.hideGuarded(HostIds.find(shelfRoot, ctx, "pocket_scroll_layout"),
                    Mode.GONE, PurifySpec.KEY_SHELF_POCKETS);
        }
        if (cfg.isEffective(PurifySpec.KEY_SHELF_FILTER)) {
            plan.hideGuarded(HostIds.find(shelfRoot, ctx, "shelfFilter"),
                    Mode.GONE, PurifySpec.KEY_SHELF_FILTER);
        }
        syncRefreshHeaderTree(shelfRoot, plan, cfg, false);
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
        View vpContent = HostIds.find(libRoot, ctx, "vp_content");
        if (tlTab instanceof ViewGroup
                && (hideTabNovel || hideTabComic || hideTabAudio || hideTabShort)) {
            ViewGroup tabGroup = (ViewGroup) tlTab;
            if (tabGroup.getChildCount() > 0 && tabGroup.getChildAt(0) instanceof ViewGroup) {
                ViewGroup strip = (ViewGroup) tabGroup.getChildAt(0);
                int totalTabs = strip.getChildCount();
                int hiddenTabs = 0;
                boolean selectedWasHidden = false;
                View firstVisibleTab = null;
                int firstVisiblePos = -1;
                boolean[] hiddenByPos = new boolean[totalTabs];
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
                        hiddenByPos[i] = true;
                        if (!hideTabsAll) {
                            plan.hide(tabView, Mode.GONE);
                        }
                        hiddenTabs++;
                        if (tabView.isSelected()) {
                            selectedWasHidden = true;
                        }
                    } else if (firstVisibleTab == null) {
                        firstVisibleTab = tabView;
                        firstVisiblePos = i;
                    }
                }
                if (vpContent != null && PurifySpec.hasHiddenPagerTab(hiddenByPos)) {
                    libraryPagerPolicies.put(vpContent, hiddenByPos);
                    hasLibraryPagerPolicies = true;
                    int curItem = invokeGetCurrentItem(vpContent);
                    if (curItem >= 0 && curItem < hiddenByPos.length
                            && hiddenByPos[curItem] && firstVisiblePos >= 0) {
                        setCurrentItemImmediate(vpContent, firstVisiblePos);
                    }
                } else if (vpContent != null) {
                    libraryPagerPolicies.remove(vpContent);
                    hasLibraryPagerPolicies = !libraryPagerPolicies.isEmpty();
                }
                if (!hideTabsAll && totalTabs > 0 && hiddenTabs >= totalTabs) {
                    effectiveHideTabs = true;
                } else if (!hideTabsAll && selectedWasHidden && firstVisibleTab != null) {
                    scheduleSafeTabSwitch(tlTab, firstVisibleTab);
                }
            } else if (vpContent != null) {
                libraryPagerPolicies.remove(vpContent);
                hasLibraryPagerPolicies = !libraryPagerPolicies.isEmpty();
            }
        } else if (vpContent != null) {
            libraryPagerPolicies.remove(vpContent);
            hasLibraryPagerPolicies = !libraryPagerPolicies.isEmpty();
        }

        final boolean hideAllTop = effectiveHideTabs && hideDianya && hideSearch && hideHistory;

        if (effectiveHideTabs && hideDianya) {
            plan.hide(HostIds.find(libRoot, ctx, "rlt_top_layout_wrap"), Mode.GONE);
        } else {
            if (effectiveHideTabs) {
                plan.hide(tlTab, Mode.GONE, PurifySpec.KEY_LIB_TABS);
            }
            if (hideDianya) {
                plan.hideGuarded(HostIds.find(libRoot, ctx, "dianya_enter"),
                        Mode.GONE, PurifySpec.KEY_LIB_DIANYA);
            }
        }
        if (hideSearch) {
            plan.hideGuarded(HostIds.find(libRoot, ctx, "search_layout"),
                    Mode.GONE, PurifySpec.KEY_LIB_SEARCH);
        }
        if (hideHistory) {
            plan.hideGuarded(HostIds.find(libRoot, ctx, "reader_history_icon"),
                    Mode.GONE, PurifySpec.KEY_LIB_HISTORY);
        }
        if (hideAllTop) {
            hideIds(ctx, libRoot, plan, Mode.GONE, null, false,
                    "rlt_title", "viewSpace", "rlt_space_layout1", "diy_main_bg", "white_margin_layout");
        }

        if (cfg.isEffective(PurifySpec.KEY_LIB_TIPS_BUBBLE)) {
            hideIds(ctx, libRoot, plan, Mode.GONE, PurifySpec.KEY_LIB_TIPS_BUBBLE, true, IDS_LIB_TIPS);
        }
        if (cfg.isEffective(PurifySpec.KEY_LIB_FIRST_REG)) {
            plan.hideGuarded(HostIds.find(libRoot, ctx, "firstRegRewardFlower"),
                    Mode.GONE, PurifySpec.KEY_LIB_FIRST_REG);
        }
        if (cfg.isEffective(PurifySpec.KEY_LIB_QUICK_NAV)) {
            hideIds(ctx, libRoot, plan, Mode.GONE, PurifySpec.KEY_LIB_QUICK_NAV, true, IDS_LIB_QUICK_NAV);
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_OVERLAY_HOST)) {
            plan.hideGuarded(HostIds.find(libRoot, ctx, "pop_container"),
                    Mode.GONE, PurifySpec.KEY_POPUP_OVERLAY_HOST);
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
                hideIds(ctx, libRoot, plan, Mode.GONE, PurifySpec.KEY_LIB_CAROUSEL, false,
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
                if (isRefreshTwoLevelHeader(view)) {
                    syncRefreshHeaderPolicy(view, plan, cfg, false);
                    return;
                }
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (layout != null) {
                    String collapseRule = PurifySpec.collapseRuleForWatchedLayout(layout);
                    if (collapseRule != null && cfg.isEffective(collapseRule)) {
                        plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, collapseRule);
                        return;
                    }
                }
                if (hideWantLook && isWantLookView(view)) {
                    plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_LIB_WANT_LOOK);
                    return;
                }
                int vid = view.getId();
                if (vid != View.NO_ID) {
                    if (hideCarousel && vid == idAdView) {
                        plan.hideGuarded(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_LIB_CAROUSEL);
                    } else if (hideAct && (vid == idActImageList || vid == idContestsTitle)) {
                        plan.hideGuarded(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_LIB_ACT_BANNER);
                    } else if (hideTags && vid == idSysTagsSec) {
                        plan.hideGuarded(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_LIB_HOT_TAGS);
                    } else if ((hideTips || hideWantLook) && vid == idTipsCancel) {
                        plan.hideGuarded(view, Mode.GONE,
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
            plan.hideGuarded(HostIds.find(mineRoot, ctx, "adView"),
                    Mode.GONE, PurifySpec.KEY_MINE_AD_BANNER);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_MEMBER_BANNER)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, PurifySpec.KEY_MINE_MEMBER_BANNER, true,
                    IDS_MINE_MEMBER_BANNER);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_LOTTERY)) {
            plan.hideGuarded(HostIds.find(mineRoot, ctx, "my_lottery_layout"),
                    Mode.GONE, PurifySpec.KEY_MINE_LOTTERY);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_TIPS_ART)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, PurifySpec.KEY_MINE_TIPS_ART, true,
                    IDS_MINE_TIPS_ART);
            // Anonymous direct ImageView child of top_menu_login_layout is ic_growup_intro (全新等级体系气泡)
            View loginHeader = HostIds.find(mineRoot, ctx, "top_menu_login_layout");
            if (loginHeader instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) loginHeader;
                for (int i = 0; i < g.getChildCount(); i++) {
                    View child = g.getChildAt(i);
                    if (child != null && child.getId() == View.NO_ID
                            && child instanceof ImageView) {
                        plan.hideGuarded(child, Mode.GONE, PurifySpec.KEY_MINE_TIPS_ART);
                    }
                }
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_AWARD_ROW)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, PurifySpec.KEY_MINE_AWARD_ROW, true,
                    "award_layout", "fuli_line");
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_CHANGE_BTN)) {
            plan.hideGuarded(HostIds.find(mineRoot, ctx, "my_change_btn"),
                    Mode.GONE, PurifySpec.KEY_MINE_CHANGE_BTN);
        }
        if (cfg.isEffective(PurifySpec.KEY_MINE_PROMO_ROWS)) {
            hideIds(ctx, mineRoot, plan, Mode.GONE, PurifySpec.KEY_MINE_PROMO_ROWS, true,
                    "llt_expand_menu", "my_expand_layout");
            View awardLayout = HostIds.find(mineRoot, ctx, "award_layout");
            if (awardLayout != null && subtreeContainsAnyText(awardLayout, "无限冒险大陆", "萌神大赛")) {
                plan.hide(awardLayout, Mode.GONE, PurifySpec.KEY_MINE_PROMO_ROWS);
            }
        }
        syncRefreshHeaderTree(mineRoot, plan, cfg, false);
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
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_FEED_PROMO_CARDS);
                    return;
                }
                int vid = view.getId();
                if (vid != View.NO_ID) {
                    if (hidePromo && (vid == idBanner || vid == idBigReward)) {
                        plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_FEED_PROMO_CARDS);
                    } else if (hidePromo && vid == idLuckyDraw) {
                        plan.hideGuarded(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_FEED_PROMO_CARDS);
                    } else if (hideHotTopics && vid == idHotTopic) {
                        plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_FEED_HOT_TOPICS);
                    }
                }
            }
        });
    }

    private void planDetailActivity(Activity ctx, View decor, PurifyConfig cfg, final Plan plan) {
        final boolean hideFloatMascot = cfg.isEffective(PurifySpec.KEY_DETAIL_FLOAT_MASCOT);
        final boolean hideTicketTip = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_TIP);
        final boolean hideActBanners = cfg.isEffective(PurifySpec.KEY_DETAIL_ACT_BANNERS);
        final boolean hideCardReward = cfg.isEffective(PurifySpec.KEY_DETAIL_CARD_REWARD);
        final boolean hideHonorMarquee = cfg.isEffective(PurifySpec.KEY_DETAIL_HONOR_MARQUEE);
        final boolean hideTags = cfg.isEffective(PurifySpec.KEY_DETAIL_TAGS);

        if (hideFloatMascot) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_DETAIL_FLOAT_MASCOT, true,
                    IDS_DETAIL_FLOAT_MASCOT);
        }
        if (hideTicketTip) {
            plan.hideGuarded(HostIds.find(decor, ctx, "guild_yuepiao"),
                    Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_TICKET_TIP);
        }
        if (hideActBanners) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_ACT_BANNERS, true,
                    IDS_DETAIL_ACT_BANNERS);
        }
        if (hideCardReward) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_DETAIL_CARD_REWARD, true,
                    IDS_DETAIL_CARD_REWARD);
        }
        if (hideHonorMarquee) {
            plan.hideGuarded(HostIds.find(decor, ctx, "marqueeViewBox"),
                    Mode.GONE, PurifySpec.KEY_DETAIL_HONOR_MARQUEE);
        }
        if (hideTags) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_DETAIL_TAGS, true, IDS_DETAIL_TAGS);
        }

        final boolean hideRewardCard = cfg.isEffective(PurifySpec.KEY_DETAIL_REWARD_CARD);
        final boolean hideTicketCard = cfg.isEffective(PurifySpec.KEY_DETAIL_TICKET_CARD);
        final boolean hideTicker = cfg.isEffective(PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
        final int idDanmaku = HostIds.id(ctx, "danmuku_item");
        final int idMarginView = HostIds.id(ctx, "margin_view");
        final int idGuildYuepiao = HostIds.id(ctx, "guild_yuepiao");
        final int idWelfareProgress = HostIds.id(ctx, "welfareProgressView");
        final int idMemberFree = HostIds.id(ctx, "memberFreeLayout");
        final int idActPushes = HostIds.id(ctx, "act_pushes_layout");
        final int idMarqueeBox = HostIds.id(ctx, "marqueeViewBox");
        final int idSysTags = HostIds.id(ctx, "systags_layout");
        final int idTagsLayout = HostIds.id(ctx, "tags_layout");
        final int idBookdetailTag = HostIds.id(ctx, "llt_bookdetail_noveltag");

        walkTree(decor, new NodeVisitor() {
            @Override
            public void visit(View view) {
                if (view instanceof ViewGroup && view.getClass().getName().contains("RecyclerView")) {
                    registerRecycler(ctx, (ViewGroup) view);
                }
                String layout = LayoutTracker.layoutOf(view);
                if (hideTicker && "sf_detail_danmaku_item_layout".equals(layout)) {
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                    return;
                }
                if (hideTicker && "dy_sf_detail_danmaku_item_layout".equals(layout)) {
                    if (idDanmaku != 0) {
                        plan.hideGuarded(view.findViewById(idDanmaku), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                    }
                    if (idMarginView != 0) {
                        plan.hideGuarded(view.findViewById(idMarginView), Mode.COLLAPSE_HEIGHT,
                                PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                    }
                    return;
                }
                if (hideActBanners && "sf_detail_act_pushes_layout".equals(layout)) {
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_ACT_BANNERS);
                    return;
                }
                if ((hideRewardCard || hideTicketCard) && "sf_noveldetail_base_menu_layout".equals(layout)) {
                    handleDetailRewardTicketBlock(view, hideRewardCard, hideTicketCard, plan);
                    return;
                }
                int vid = view.getId();
                if (vid != View.NO_ID) {
                    if (hideTicketTip && vid == idGuildYuepiao) {
                        plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_TICKET_TIP);
                        return;
                    }
                    if (hideActBanners && (vid == idWelfareProgress || vid == idMemberFree || vid == idActPushes)) {
                        plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_ACT_BANNERS);
                        return;
                    }
                    if (hideHonorMarquee && vid == idMarqueeBox) {
                        plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_DETAIL_HONOR_MARQUEE);
                        return;
                    }
                    if (hideTags && (vid == idSysTags || vid == idTagsLayout || vid == idBookdetailTag)) {
                        plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_DETAIL_TAGS);
                        return;
                    }
                    if (hideTicker && vid == idDanmaku) {
                        if (HostIds.find(recyclerItemOrSelf(view), ctx, "lltMenutTab") != null) {
                            plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                        } else {
                            plan.hideGuarded(recyclerItemOrSelf(view), Mode.COLLAPSE_HEIGHT,
                                    PurifySpec.KEY_DETAIL_SUPPORTER_TICKER);
                        }
                        return;
                    }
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
                                    plan.hideGuarded(card, Mode.GONE, PurifySpec.KEY_DETAIL_REWARD_CARD);
                                } else if ("去投票".equals(text) && hideTicketCard) {
                                    plan.hideGuarded(card, Mode.GONE, PurifySpec.KEY_DETAIL_TICKET_CARD);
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
            plan.hide(root, Mode.COLLAPSE_HEIGHT,
                    PurifySpec.KEY_DETAIL_REWARD_CARD, PurifySpec.KEY_DETAIL_TICKET_CARD, true);
            return;
        }
        if (hideReward) {
            View card = findCardByText(root, "去打赏");
            if (card != null) {
                plan.hideGuarded(card, Mode.GONE, PurifySpec.KEY_DETAIL_REWARD_CARD);
            }
        }
        if (hideTicket) {
            View card = findCardByText(root, "去投票");
            if (card != null) {
                plan.hideGuarded(card, Mode.GONE, PurifySpec.KEY_DETAIL_TICKET_CARD);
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
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_SHARE_GUIDE, true,
                    IDS_READER_SHARE_GUIDE);
            final int idMaskFrame = HostIds.id(ctx, "reader_mask_frame");
            final int idReaderContainer = HostIds.id(ctx, "reader_container");
            final int idLayoutFrame = HostIds.id(ctx, "reader_layout_frame");
            final int idSinglePager = HostIds.id(ctx, "single_pager");
            final int idReaderRv = HostIds.id(ctx, "reader_recycler_view");
            walkTree(decor, new NodeVisitor() {
                @Override
                public void visit(View view) {
                    if ("blb_reader_fragment_menu_click_tips".equals(LayoutTracker.layoutOf(view))) {
                        plan.hideGuarded(view, Mode.GONE, PurifySpec.KEY_READER_SHARE_GUIDE);
                        return;
                    }
                    if (PopupBlocker.isReaderGuideView(view)) {
                        View container = findReaderGuideOverlayContainer(
                                view, decor, idMaskFrame, idReaderContainer,
                                idLayoutFrame, idSinglePager, idReaderRv);
                        plan.hideGuarded(container != null ? container : view,
                                Mode.GONE, PurifySpec.KEY_READER_SHARE_GUIDE);
                    }
                }
            });
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_FLOAT_OP)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_FLOAT_OP, true,
                    IDS_READER_FLOAT_OP);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_CARD_REWARD)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_CARD_REWARD, true,
                    IDS_READER_CARD_REWARD);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_ACT)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_END_ACT, true,
                    IDS_READER_END_ACT);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_GOODS)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_END_GOODS, true,
                    IDS_READER_END_GOODS);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_RECS)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_END_RECS, true,
                    IDS_READER_END_RECS);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_SOCIAL)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_END_SOCIAL, true,
                    IDS_READER_END_SOCIAL);
        }
        if (cfg.isEffective(PurifySpec.KEY_READER_END_ACTIONS)) {
            hideIds(ctx, decor, plan, Mode.GONE, PurifySpec.KEY_READER_END_ACTIONS, true,
                    IDS_READER_END_ACTIONS);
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
            plan.hideGuarded(HostIds.find(decor, ctx, "search_hot_layout_section"),
                    Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_KEYS);
        }
        if (hideHotRanks) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_RANKS, true,
                    IDS_SEARCH_HOT_RANKS);
        }
        if (hideBanners) {
            hideIds(ctx, decor, plan, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_BANNERS_RECS, true,
                    IDS_SEARCH_BANNERS_RECS);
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
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_KEYS);
                } else if (hideHotRanks && "search_hot_word_header".equals(layout)) {
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_HOT_RANKS);
                } else if (hideBanners && ("item_search_book_list_banner".equals(layout)
                        || "item_search_book_list_recommend".equals(layout)
                        || "item_search_book_list_hot".equals(layout)
                        || "item_search_guess_like_layout".equals(layout))) {
                    plan.hideGuarded(view, Mode.COLLAPSE_HEIGHT, PurifySpec.KEY_SEARCH_BANNERS_RECS);
                }
            }
        });
    }

    private boolean applyPlan(Activity activity, Plan plan, PurifyConfig cfg) {
        Set<View> previous = touchedByActivity.get(activity);
        IdentityHashMap<View, HideEntry> prevHides = activeHides.get(activity);
        Set<View> nextTouched = Collections.newSetFromMap(new WeakHashMap<View, Boolean>());
        boolean changedAttached = false;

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
                if (!he.isEffective(cfg)) {
                    inflatedHidden.remove(v);
                    restore(v);
                }
            }
        }

        // 0b. Prune any previously guarded view whose owning rule(s) or master switch turned OFF.
        if (!guardedViews.isEmpty()) {
            List<View> guardedSnapshot = new ArrayList<View>(guardedViews.keySet());
            for (int i = 0; i < guardedSnapshot.size(); i++) {
                View v = guardedSnapshot.get(i);
                if (v == null) {
                    continue;
                }
                HideEntry he = guardedViews.get(v);
                if (he == null || !he.isEffective(cfg)) {
                    guardedViews.remove(v);
                    if (!plan.hides.containsKey(v) && (previous == null || !previous.contains(v))) {
                        restore(v);
                    }
                }
            }
            hasGuardedViews = !guardedViews.isEmpty();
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
            if (he.guard && he.isEffective(cfg)) {
                guardedViews.put(v, he);
                hasGuardedViews = true;
            }
            if (enforceSingleHide(v, he.mode) && v.isAttachedToWindow()) {
                changedAttached = true;
            }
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
                if (v.isAttachedToWindow()) {
                    changedAttached = true;
                }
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
                if (v.isAttachedToWindow()) {
                    changedAttached = true;
                }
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
                        HideEntry prevHe = prevHides != null ? prevHides.get(v) : null;
                        if (prevHe != null && prevHe.isEffective(cfg)) {
                            nextTouched.add(v);
                            plan.hides.put(v, prevHe);
                            continue;
                        } else if (prevHe == null) {
                            String rk = hiddenRuleKeys.get(v);
                            if (rk != null && cfg.isEffective(rk)) {
                                nextTouched.add(v);
                                continue;
                            }
                        }
                    }
                    restore(v);
                } else {
                    if (!stillHidden) {
                        guardedViews.remove(v);
                        hasGuardedViews = !guardedViews.isEmpty();
                    }
                    SavedState st = savedStates.get(v);
                    if (st != null) {
                        if (!stillHidden && !stillSpacer && st.visSaved) {
                            boolean prevInternal = internalMutation;
                            internalMutation = true;
                            try {
                                v.setVisibility(st.visibility);
                            } finally {
                                internalMutation = prevInternal;
                            }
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

        String actName = activity.getClass().getName();
        if (ACT_MAIN.equals(actName) || ACT_MAIN_DY.equals(actName)) {
            Window w = activity.getWindow();
            View decor = w != null ? w.getDecorView() : null;
            if (decor != null) {
                NavBarOverlay.sync(activity, decor, cfg);
            }
            EntryAnchor.attachLongPress(activity, new Runnable() {
                @Override
                public void run() {
                    SettingsSheet.show(activity, SigninService.get());
                }
            });
        }
        return changedAttached;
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
        inflatedHidden.remove(v);
        guardedViews.remove(v);
        hasGuardedViews = !guardedViews.isEmpty();
        restoreHeaderElevation(v);
        restoreHeaderForeground(v);
        restoreRefreshClickable(v);
        SavedState st = savedStates.remove(v);
        if (st == null) {
            return;
        }
        if (st.visSaved && v.getVisibility() != st.visibility) {
            boolean prevInternal = internalMutation;
            internalMutation = true;
            try {
                v.setVisibility(st.visibility);
            } finally {
                internalMutation = prevInternal;
            }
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
        return io.local.blbhook.ui.HostTheme.isNight(ctx);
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

    private static void hideIds(Context ctx, View root, Plan plan, Mode mode,
                                String ruleKey, boolean guard, String... names) {
        for (int i = 0; i < names.length; i++) {
            View found = HostIds.find(root, ctx, names[i]);
            if (found != null) {
                plan.hide(found, mode, ruleKey, null, guard);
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
