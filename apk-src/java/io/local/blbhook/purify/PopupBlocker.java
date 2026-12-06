package io.local.blbhook.purify;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewTreeObserver;
import android.view.Window;
import android.widget.ImageView;
import android.widget.PopupWindow;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

/**
 * Blocks promotional poster dialogs, third-party ad SDK interstitial activities/dialogs,
 * host promotional popups, reader operation guide overlays, strips promotional blocks inside
 * the daily sign-in dialog, and automatically skips splash ads on {@code LauncherActivity} /
 * {@code SplashSecondActivity}.
 */
public final class PopupBlocker {
    private static final String TAG = "BLBHook";
    private static final String SPLASH_ACTIVITY = "com.sf.ui.launcher.SplashSecondActivity";
    private static final String LAUNCHER_ACTIVITY = "com.sf.ui.launcher.LauncherActivity";
    private static final String MAIN_ACTIVITY = "com.sf.ui.main.MainActivity";
    private static final String MAIN_ACTIVITY_DY = "com.dy.sf.ui.main.MainActivity";
    private static final int MAX_DIALOG_SCAN_NODES = 200;
    private static final int MAX_SPLASH_TICKS = 35;

    private static final String[] READER_GUIDE_DRAWABLES = new String[] {
            "guild_tip_doshare",
            "guild_tip_doshare_tw",
            "guild_tip_talk",
            "guild_tip_talk_tw",
            "guild_tip_reader_menu",
            "guild_tip_reader_menu_tw",
            "guild_tip_reader_danmaku",
            "guild_tip_reader_danmaku_tw"
    };

    private static final AtomicBoolean HOOKED = new AtomicBoolean(false);
    private static final WeakHashMap<Dialog, Boolean> ALLOWED_DIALOGS = new WeakHashMap<Dialog, Boolean>();
    private static final WeakHashMap<Dialog, Boolean> ACTIVE_DIALOGS = new WeakHashMap<Dialog, Boolean>();
    private static final WeakHashMap<Activity, Boolean> SPLASH_SCHEDULED = new WeakHashMap<Activity, Boolean>();
    private static final WeakHashMap<Activity, Boolean> SPLASH_LOGGED = new WeakHashMap<Activity, Boolean>();
    private static final WeakHashMap<Activity, Long> SPLASH_LAST_ASYNC_CLICK = new WeakHashMap<Activity, Long>();
    private static final WeakHashMap<View, Boolean> SPLASH_OBSERVERS = new WeakHashMap<View, Boolean>();
    private static final WeakHashMap<View, Boolean> SIGN_DIALOG_OBSERVERS = new WeakHashMap<View, Boolean>();
    private static final WeakHashMap<Dialog, Boolean> SIGN_DIALOG_LOGGED = new WeakHashMap<Dialog, Boolean>();
    private static volatile long lastSplashSeenUptimeMs = 0L;
    private static boolean inSyncSplashClick = false;

    private static final Object GUIDE_LOCK = new Object();
    private static final WeakHashMap<View, Boolean> GUIDE_VIEWS = new WeakHashMap<View, Boolean>();
    private static final WeakHashMap<Drawable, Boolean> GUIDE_DRAWABLES = new WeakHashMap<Drawable, Boolean>();
    private static final WeakHashMap<Bitmap, Boolean> GUIDE_BITMAPS = new WeakHashMap<Bitmap, Boolean>();
    private static volatile int[] readerGuideResIds;
    private static volatile boolean hasTaggedGuideViews = false;
    private static volatile boolean hasTaggedGuideDrawables = false;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private PopupBlocker() {
    }

    /** Marks a module-owned dialog (such as {@code SettingsSheet}) as never-block. */
    public static void allowDialog(Dialog dialog) {
        if (dialog == null) {
            return;
        }
        synchronized (ALLOWED_DIALOGS) {
            ALLOWED_DIALOGS.put(dialog, Boolean.TRUE);
        }
    }

    public static void install(XposedModule module) {
        if (module == null || !HOOKED.compareAndSet(false, true)) {
            return;
        }
        hookActivityCreate(module);
        hookActivityResume(module);
        hookDialogShow(module);
        hookPopupWindows(module);
        hookReaderGuideDrawables(module);
        Log.i(TAG, "Popup blocker ready");
    }

    public static void ensureReaderGuideIds(Context context) {
        if (context == null || readerGuideResIds != null) {
            return;
        }
        try {
            ensureReaderGuideIds(context.getResources());
        } catch (Throwable ignored) {
        }
    }

    private static void ensureReaderGuideIds(Resources resources) {
        if (resources == null || readerGuideResIds != null) {
            return;
        }
        try {
            int probe = HostIds.drawable(resources, READER_GUIDE_DRAWABLES[0]);
            if (probe == 0) {
                return;
            }
            int[] resolved = new int[READER_GUIDE_DRAWABLES.length];
            int count = 0;
            for (int i = 0; i < READER_GUIDE_DRAWABLES.length; i++) {
                int id = HostIds.drawable(resources, READER_GUIDE_DRAWABLES[i]);
                if (id != 0) {
                    resolved[count++] = id;
                }
            }
            if (count > 0) {
                int[] compact = new int[count];
                System.arraycopy(resolved, 0, compact, 0, count);
                readerGuideResIds = compact;
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isReaderGuideDrawableId(int resId) {
        int[] ids = readerGuideResIds;
        if (resId == 0 || ids == null) {
            return false;
        }
        for (int i = 0; i < ids.length; i++) {
            if (ids[i] == resId) {
                return true;
            }
        }
        return false;
    }

    public static boolean isReaderGuideView(View view) {
        if (view == null || (!hasTaggedGuideViews && !hasTaggedGuideDrawables)) {
            return false;
        }
        synchronized (GUIDE_LOCK) {
            if (hasTaggedGuideViews && Boolean.TRUE.equals(GUIDE_VIEWS.get(view))) {
                return true;
            }
            if (hasTaggedGuideDrawables) {
                if (isGuideDrawableLocked(view.getBackground())) {
                    return true;
                }
                if (view instanceof ImageView) {
                    if (isGuideDrawableLocked(((ImageView) view).getDrawable())) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean isGuideDrawableLocked(Drawable d) {
        if (d == null) {
            return false;
        }
        if (Boolean.TRUE.equals(GUIDE_DRAWABLES.get(d))) {
            return true;
        }
        if (d instanceof BitmapDrawable) {
            Bitmap bm = ((BitmapDrawable) d).getBitmap();
            if (bm != null && Boolean.TRUE.equals(GUIDE_BITMAPS.get(bm))) {
                return true;
            }
        }
        Drawable current = d.getCurrent();
        if (current != null && current != d) {
            if (Boolean.TRUE.equals(GUIDE_DRAWABLES.get(current))) {
                return true;
            }
            if (current instanceof BitmapDrawable) {
                Bitmap bm = ((BitmapDrawable) current).getBitmap();
                if (bm != null && Boolean.TRUE.equals(GUIDE_BITMAPS.get(bm))) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean treeHasReaderGuide(View root) {
        if (root == null || (!hasTaggedGuideViews && !hasTaggedGuideDrawables)) {
            return false;
        }
        int[] visited = new int[] {0};
        return scanForReaderGuide(root, visited);
    }

    private static boolean scanForReaderGuide(View view, int[] visited) {
        if (view == null || visited[0] >= MAX_DIALOG_SCAN_NODES) {
            return false;
        }
        visited[0]++;
        if (isReaderGuideView(view)) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count && visited[0] < MAX_DIALOG_SCAN_NODES; i++) {
                if (scanForReaderGuide(group.getChildAt(i), visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void onReaderGuideTriggered() {
        if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
            return;
        }
        Runnable sweepTask = new Runnable() {
            @Override
            public void run() {
                ViewSweeper.get().reapplyActive();
                dismissAnyReaderGuideDialogs();
            }
        };
        MAIN.post(sweepTask);
        MAIN.postDelayed(sweepTask, 80L);
    }

    private static void dismissAnyReaderGuideDialogs() {
        if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
            return;
        }
        List<Dialog> snapshot = new ArrayList<Dialog>();
        synchronized (ACTIVE_DIALOGS) {
            for (Dialog d : ACTIVE_DIALOGS.keySet()) {
                if (d != null) {
                    snapshot.add(d);
                }
            }
        }
        for (int i = 0; i < snapshot.size(); i++) {
            Dialog d = snapshot.get(i);
            if (!isAllowed(d) && d.isShowing()) {
                Window w = d.getWindow();
                View decor = w != null ? w.getDecorView() : null;
                if (decor != null && treeHasReaderGuide(decor)) {
                    Log.i(TAG, "Dismissed async reader guide dialog: class=" + d.getClass().getName());
                    safeDismiss(d);
                }
            }
        }
    }

    private static void hookActivityCreate(XposedModule module) {
        try {
            Method onCreate = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
            module.hook(onCreate).setId("blbhook-popup-activity-create").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        Activity activity = (Activity) self;
                        ensureReaderGuideIds(activity);
                        maybeFinishBlockedActivity(activity);
                        if (ViewSweeper.isSupportedActivity(activity.getClass().getName())) {
                            ViewSweeper.get().onActivityCreated(activity);
                        }
                        if (isSplashActivity(activity)) {
                            if (PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
                                lastSplashSeenUptimeMs = SystemClock.uptimeMillis();
                                suppressActivityTransition(activity, true);
                            }
                            onSplashActivity(activity);
                        } else if (isMainActivity(activity)
                                && PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)
                                && (SystemClock.uptimeMillis() - lastSplashSeenUptimeMs) < 3500L) {
                            suppressActivityTransition(activity, false);
                        }
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "Activity block check failed: " + error.getClass().getSimpleName());
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook Activity.onCreate", error);
        }
    }

    private static void hookActivityResume(XposedModule module) {
        try {
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            module.hook(onResume).setId("blbhook-popup-activity-resume").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        Activity activity = (Activity) self;
                        ensureReaderGuideIds(activity);
                        if (isSplashActivity(activity)) {
                            if (PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
                                lastSplashSeenUptimeMs = SystemClock.uptimeMillis();
                                suppressActivityTransition(activity, true);
                            }
                            onSplashActivity(activity);
                        } else if (ViewSweeper.isSupportedActivity(activity.getClass().getName())) {
                            ViewSweeper.get().onActivityVisible(activity);
                        }
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "Activity resume hook failed: " + error.getClass().getSimpleName());
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook Activity.onResume", error);
        }
    }

    private static void hookDialogShow(XposedModule module) {
        try {
            Method show = Dialog.class.getDeclaredMethod("show");
            module.hook(show).setId("blbhook-popup-dialog-show").intercept(chain -> {
                Object self = chain.getThisObject();
                if (self instanceof Dialog) {
                    Dialog dialog = (Dialog) self;
                    ensureReaderGuideIds(dialog.getContext());
                    if (!isAllowed(dialog)) {
                        String preReason = matchBlockedDialog(dialog);
                        if (preReason != null) {
                            Log.i(TAG, "Blocked dialog (pre-show): " + preReason
                                    + " class=" + dialog.getClass().getName());
                            return null;
                        }
                    }
                }

                Object result = chain.proceed();

                try {
                    if (self instanceof Dialog) {
                        Dialog dialog = (Dialog) self;
                        if (!isAllowed(dialog)) {
                            String postReason = matchBlockedDialog(dialog);
                            if (postReason != null) {
                                Log.i(TAG, "Blocked dialog (post-show): " + postReason
                                        + " class=" + dialog.getClass().getName());
                                safeDismiss(dialog);
                            } else {
                                synchronized (ACTIVE_DIALOGS) {
                                    ACTIVE_DIALOGS.put(dialog, Boolean.TRUE);
                                }
                                maybePurifySignDialog(dialog);
                            }
                        }
                    }
                } catch (Throwable error) {
                    Log.w(TAG, "Post-show dialog check failed: " + error.getClass().getSimpleName());
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook Dialog.show", error);
        }
    }

    private static void hookPopupWindows(XposedModule module) {
        try {
            Method showAtLocation = PopupWindow.class.getDeclaredMethod(
                    "showAtLocation", View.class, int.class, int.class, int.class);
            module.hook(showAtLocation).setId("blbhook-popup-win-location").intercept(chain -> {
                if (shouldBlockPopupWindow(chain.getThisObject())) {
                    Log.i(TAG, "Blocked reader guide PopupWindow (showAtLocation)");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook PopupWindow.showAtLocation", error);
        }
        try {
            Method showAsDropDown = PopupWindow.class.getDeclaredMethod(
                    "showAsDropDown", View.class, int.class, int.class, int.class);
            module.hook(showAsDropDown).setId("blbhook-popup-win-dropdown").intercept(chain -> {
                if (shouldBlockPopupWindow(chain.getThisObject())) {
                    Log.i(TAG, "Blocked reader guide PopupWindow (showAsDropDown)");
                    return null;
                }
                return chain.proceed();
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook PopupWindow.showAsDropDown", error);
        }
    }

    private static boolean shouldBlockPopupWindow(Object self) {
        try {
            if (!(self instanceof PopupWindow)) {
                return false;
            }
            if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
                return false;
            }
            View content = ((PopupWindow) self).getContentView();
            return content != null && treeHasReaderGuide(content);
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static void hookReaderGuideDrawables(XposedModule module) {
        try {
            Method setImageRes = ImageView.class.getDeclaredMethod("setImageResource", int.class);
            module.hook(setImageRes).setId("blbhook-guide-set-img-res").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    Object arg0 = chain.getArg(0);
                    if (self instanceof View && arg0 instanceof Integer) {
                        int resId = ((Integer) arg0).intValue();
                        if (isReaderGuideDrawableId(resId)) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_VIEWS.put((View) self, Boolean.TRUE);
                                hasTaggedGuideViews = true;
                            }
                            onReaderGuideTriggered();
                        } else if (hasTaggedGuideViews) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_VIEWS.remove(self);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook ImageView.setImageResource", error);
        }

        try {
            Method setBgRes = View.class.getDeclaredMethod("setBackgroundResource", int.class);
            module.hook(setBgRes).setId("blbhook-guide-set-bg-res").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    Object arg0 = chain.getArg(0);
                    if (self instanceof View && arg0 instanceof Integer) {
                        int resId = ((Integer) arg0).intValue();
                        if (isReaderGuideDrawableId(resId)) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_VIEWS.put((View) self, Boolean.TRUE);
                                hasTaggedGuideViews = true;
                            }
                            onReaderGuideTriggered();
                        } else if (hasTaggedGuideViews) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_VIEWS.remove(self);
                            }
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook View.setBackgroundResource", error);
        }

        try {
            Method getDrawable = Resources.class.getDeclaredMethod(
                    "getDrawable", int.class, Resources.Theme.class);
            module.hook(getDrawable).setId("blbhook-guide-res-drawable").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object arg0 = chain.getArg(0);
                    if (arg0 instanceof Integer && result instanceof Drawable) {
                        int resId = ((Integer) arg0).intValue();
                        if (isReaderGuideDrawableId(resId)) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_DRAWABLES.put((Drawable) result, Boolean.TRUE);
                                hasTaggedGuideDrawables = true;
                            }
                            onReaderGuideTriggered();
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook Resources.getDrawable", error);
        }

        try {
            Method decodeRes = BitmapFactory.class.getDeclaredMethod(
                    "decodeResource", Resources.class, int.class, BitmapFactory.Options.class);
            module.hook(decodeRes).setId("blbhook-guide-decode-res").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object arg1 = chain.getArg(1);
                    if (arg1 instanceof Integer && result instanceof Bitmap) {
                        int resId = ((Integer) arg1).intValue();
                        if (isReaderGuideDrawableId(resId)) {
                            synchronized (GUIDE_LOCK) {
                                GUIDE_BITMAPS.put((Bitmap) result, Boolean.TRUE);
                                hasTaggedGuideDrawables = true;
                            }
                            onReaderGuideTriggered();
                        }
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
        } catch (Throwable error) {
            Log.e(TAG, "Failed to hook BitmapFactory.decodeResource", error);
        }
    }

    private static boolean isSplashActivity(Activity activity) {
        if (activity == null) {
            return false;
        }
        String name = activity.getClass().getName();
        return LAUNCHER_ACTIVITY.equals(name) || SPLASH_ACTIVITY.equals(name);
    }

    private static boolean isMainActivity(Activity activity) {
        if (activity == null) {
            return false;
        }
        String name = activity.getClass().getName();
        return MAIN_ACTIVITY.equals(name) || MAIN_ACTIVITY_DY.equals(name);
    }

    private static void suppressActivityTransition(Activity activity, boolean closeToo) {
        if (activity == null) {
            return;
        }
        try {
            activity.overridePendingTransition(0, 0);
        } catch (Throwable ignored) {
        }
        if (Build.VERSION.SDK_INT >= 34) {
            try {
                activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_OPEN, 0, 0);
                if (closeToo) {
                    activity.overrideActivityTransition(Activity.OVERRIDE_TRANSITION_CLOSE, 0, 0);
                }
            } catch (Throwable ignored) {
            }
        }
    }

    public static void onSplashActivity(final Activity activity) {
        if (!isSplashActivity(activity)) {
            return;
        }
        if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
            return;
        }
        lastSplashSeenUptimeMs = SystemClock.uptimeMillis();
        suppressActivityTransition(activity, true);
        hideSplashAds(activity);
        if (LAUNCHER_ACTIVITY.equals(activity.getClass().getName()) && hasVisibleSkipButton(activity)) {
            if (trySyncSplashSkip(activity, -2) && activity.isFinishing()) {
                return;
            }
        }
        attachSplashPreDrawEnforcer(activity);
        synchronized (SPLASH_SCHEDULED) {
            if (Boolean.TRUE.equals(SPLASH_SCHEDULED.get(activity))) {
                return;
            }
            SPLASH_SCHEDULED.put(activity, Boolean.TRUE);
        }
        scheduleSplashSkipTick(activity, 0);
    }

    private static void attachSplashPreDrawEnforcer(final Activity activity) {
        try {
            Window window = activity.getWindow();
            View decor = window != null ? window.getDecorView() : null;
            if (decor == null) {
                return;
            }
            synchronized (SPLASH_OBSERVERS) {
                if (Boolean.TRUE.equals(SPLASH_OBSERVERS.get(decor))) {
                    return;
                }
                SPLASH_OBSERVERS.put(decor, Boolean.TRUE);
            }
            final WeakReference<Activity> ref = new WeakReference<Activity>(activity);
            decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    Activity host = ref.get();
                    if (host == null || host.isFinishing() || host.isDestroyed()) {
                        return true;
                    }
                    if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
                        return true;
                    }
                    hideSplashAds(host);
                    if (hasVisibleSkipButton(host)) {
                        trySyncSplashSkip(host, -1);
                        if (host.isFinishing()) {
                            suppressActivityTransition(host, true);
                            return false;
                        }
                    }
                    return true;
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static boolean trySyncSplashSkip(final Activity activity, int tick) {
        if (inSyncSplashClick) {
            return false;
        }
        long now = SystemClock.uptimeMillis();
        synchronized (SPLASH_LAST_ASYNC_CLICK) {
            Long prev = SPLASH_LAST_ASYNC_CLICK.get(activity);
            if (prev != null && now - prev.longValue() < 80L) {
                return false;
            }
            SPLASH_LAST_ASYNC_CLICK.put(activity, Long.valueOf(now));
        }
        inSyncSplashClick = true;
        try {
            hideSplashAds(activity);
            return tryClickSplashSkip(activity, tick);
        } finally {
            inSyncSplashClick = false;
        }
    }

    private static void scheduleSplashSkipTick(final Activity activity, final int tick) {
        if (activity.isFinishing() || activity.isDestroyed() || tick >= MAX_SPLASH_TICKS) {
            return;
        }
        if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
            return;
        }
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing() || activity.isDestroyed()) {
                    return;
                }
                hideSplashAds(activity);
                tryClickSplashSkip(activity, tick);
                // Keep retrying until the splash activity actually finishes in case the first
                // click arrives before listener binding or countdown readiness.
                if (!activity.isFinishing() && !activity.isDestroyed()) {
                    scheduleSplashSkipTick(activity, tick + 1);
                }
            }
        }, tick == 0 ? 50L : 100L);
    }

    private static void hideSplashAds(Activity activity) {
        if (activity == null || !LAUNCHER_ACTIVITY.equals(activity.getClass().getName())) {
            return;
        }
        try {
            Window window = activity.getWindow();
            View decor = window != null ? window.getDecorView() : null;
            if (decor == null) {
                return;
            }
            String[] invisibleIds = new String[] {"open_image_view", "layoutAdContainer", "layoutLogo"};
            for (int i = 0; i < invisibleIds.length; i++) {
                View v = HostIds.find(decor, activity, invisibleIds[i]);
                if (v != null && v.getVisibility() == View.VISIBLE) {
                    v.setVisibility(View.INVISIBLE);
                }
            }
            // Keep skip buttons VISIBLE + enabled so click listeners still fire, but invisible on screen.
            String[] alphaSkipIds = new String[] {"tv_jump", "tv_third_ad_skip"};
            for (int i = 0; i < alphaSkipIds.length; i++) {
                View skip = HostIds.find(decor, activity, alphaSkipIds[i]);
                if (skip != null && skip.getAlpha() != 0f) {
                    skip.setAlpha(0f);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean hasVisibleSkipButton(Activity activity) {
        try {
            Window window = activity.getWindow();
            View decor = window != null ? window.getDecorView() : null;
            if (decor == null) {
                return false;
            }
            String[] skipIds = new String[] {"tv_third_ad_skip", "tv_jump"};
            for (int i = 0; i < skipIds.length; i++) {
                View skip = HostIds.find(decor, activity, skipIds[i]);
                if (skip != null && skip.getVisibility() == View.VISIBLE && skip.isEnabled()) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static boolean tryClickSplashSkip(Activity activity, int tick) {
        try {
            Window window = activity.getWindow();
            View decor = window != null ? window.getDecorView() : null;
            if (decor == null) {
                return false;
            }
            String[] skipIds = new String[] {"tv_third_ad_skip", "tv_jump"};
            for (int i = 0; i < skipIds.length; i++) {
                View skip = HostIds.find(decor, activity, skipIds[i]);
                if (skip != null && skip.getVisibility() == View.VISIBLE && skip.isEnabled()) {
                    boolean clicked = skip.performClick();
                    if (!clicked) {
                        clicked = skip.callOnClick();
                    }
                    if (!clicked && skip.getParent() instanceof View) {
                        View parent = (View) skip.getParent();
                        if (parent.isClickable() && parent.isEnabled()) {
                            clicked = parent.performClick();
                        }
                    }
                    if (clicked) {
                        lastSplashSeenUptimeMs = SystemClock.uptimeMillis();
                        suppressActivityTransition(activity, true);
                        boolean firstLog;
                        synchronized (SPLASH_LOGGED) {
                            firstLog = !Boolean.TRUE.equals(SPLASH_LOGGED.get(activity));
                            if (firstLog) {
                                SPLASH_LOGGED.put(activity, Boolean.TRUE);
                            }
                        }
                        if (firstLog) {
                            Log.i(TAG, "Triggered splash ad skip on "
                                    + activity.getClass().getSimpleName()
                                    + " id=" + skipIds[i] + " tick=" + tick);
                        }
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    private static void maybePurifySignDialog(final Dialog dialog) {
        if (dialog == null || !PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SIGN_PROMO)) {
            return;
        }
        Window window = dialog.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return;
        }
        Context ctx = dialog.getContext();
        if (!isSignDialog(decor, ctx)) {
            return;
        }
        hideSignDialogPromos(dialog, decor, ctx);

        boolean shouldAttach;
        synchronized (SIGN_DIALOG_OBSERVERS) {
            shouldAttach = !Boolean.TRUE.equals(SIGN_DIALOG_OBSERVERS.get(decor));
            if (shouldAttach) {
                SIGN_DIALOG_OBSERVERS.put(decor, Boolean.TRUE);
            }
        }
        if (shouldAttach) {
            final WeakReference<Dialog> dialogRef = new WeakReference<Dialog>(dialog);
            final WeakReference<View> decorRef = new WeakReference<View>(decor);
            decor.getViewTreeObserver().addOnPreDrawListener(new ViewTreeObserver.OnPreDrawListener() {
                @Override
                public boolean onPreDraw() {
                    Dialog d = dialogRef.get();
                    View dec = decorRef.get();
                    if (d == null || dec == null || !d.isShowing()) {
                        return true;
                    }
                    if (PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SIGN_PROMO)) {
                        hideSignDialogPromos(d, dec, d.getContext());
                    }
                    return true;
                }
            });
        }

        long[] delays = new long[] {150L, 500L};
        for (int i = 0; i < delays.length; i++) {
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (dialog.isShowing()
                            && PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SIGN_PROMO)) {
                        Window w = dialog.getWindow();
                        View d = w != null ? w.getDecorView() : null;
                        if (d != null) {
                            hideSignDialogPromos(dialog, d, dialog.getContext());
                        }
                    }
                }
            }, delays[i]);
        }
    }

    private static void hideSignDialogPromos(Dialog dialog, View decor, Context ctx) {
        try {
            boolean hidAny = false;
            String[] promoIds = new String[] {"adLayout", "pushLayout", "imgGo2Challenge"};
            for (int i = 0; i < promoIds.length; i++) {
                View target = HostIds.find(decor, ctx, promoIds[i]);
                if (target != null && target.getVisibility() != View.GONE) {
                    target.setVisibility(View.GONE);
                    hidAny = true;
                }
            }
            if (hidAny) {
                boolean firstLog;
                synchronized (SIGN_DIALOG_LOGGED) {
                    firstLog = !Boolean.TRUE.equals(SIGN_DIALOG_LOGGED.get(dialog));
                    if (firstLog) {
                        SIGN_DIALOG_LOGGED.put(dialog, Boolean.TRUE);
                    }
                }
                if (firstLog) {
                    Log.i(TAG, "Stripped promotional items inside sign-in dialog");
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean isSignDialog(View decor, Context ctx) {
        if (decor == null) {
            return false;
        }
        if (findSpecificLayoutInTree(decor, "layout_sign_dialog")) {
            return true;
        }
        return HostIds.hasAll(decor, ctx, "signWeekView", "layoutAdAndPush", "tvSignDay");
    }

    private static boolean findSpecificLayoutInTree(View root, String targetLayout) {
        int[] visited = new int[] {0};
        return scanSpecificLayout(root, targetLayout, visited);
    }

    private static boolean scanSpecificLayout(View view, String targetLayout, int[] visited) {
        if (view == null || visited[0] >= MAX_DIALOG_SCAN_NODES) {
            return false;
        }
        visited[0]++;
        if (targetLayout.equals(LayoutTracker.layoutOf(view))) {
            return true;
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count && visited[0] < MAX_DIALOG_SCAN_NODES; i++) {
                if (scanSpecificLayout(group.getChildAt(i), targetLayout, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static void maybeFinishBlockedActivity(Activity activity) {
        String className = activity.getClass().getName();
        PurifySpec.ActivityBlockKind kind = PurifySpec.classifyActivity(className);
        if (kind == PurifySpec.ActivityBlockKind.NONE) {
            return;
        }
        PurifyConfig cfg = PurifyConfig.shared();
        boolean block = false;
        if (kind == PurifySpec.ActivityBlockKind.SDK_AD) {
            block = cfg.isEffective(PurifySpec.KEY_POPUP_SDK_AD);
        } else if (kind == PurifySpec.ActivityBlockKind.HOST_PROMO) {
            block = cfg.isEffective(PurifySpec.KEY_POPUP_HOST_PROMO);
        } else if (kind == PurifySpec.ActivityBlockKind.SYS_DIALOG) {
            block = cfg.isEffective(PurifySpec.KEY_POPUP_SYS_DIALOG);
        }
        if (block && !activity.isFinishing()) {
            Log.i(TAG, "Blocked activity [" + kind + "]: " + className);
            activity.finish();
            try {
                activity.overridePendingTransition(0, 0);
            } catch (Throwable ignored) {
            }
        }
    }

    private static boolean isAllowed(Dialog dialog) {
        synchronized (ALLOWED_DIALOGS) {
            return Boolean.TRUE.equals(ALLOWED_DIALOGS.get(dialog));
        }
    }

    private static String matchBlockedDialog(Dialog dialog) {
        PurifyConfig cfg = PurifyConfig.shared();
        if (!cfg.isMasterEnabled()) {
            return null;
        }
        String className = dialog.getClass().getName();
        if (cfg.isEffective(PurifySpec.KEY_POPUP_SDK_AD) && PurifySpec.isSdkAdClass(className)) {
            return "sdk-dialog-class";
        }
        Window window = dialog.getWindow();
        View decor = window != null ? window.getDecorView() : null;
        if (decor == null) {
            return null;
        }
        Context ctx = dialog.getContext();

        // 1. Check exact inflated layout names tracked by LayoutTracker
        String matchedLayout = findBlockedLayoutInTree(decor, cfg);
        if (matchedLayout != null) {
            return "layout:" + matchedLayout;
        }

        // 2. Optional full daily sign-in dialog block (when user enables KEY_POPUP_SIGN_DIALOG)
        if (cfg.isEffective(PurifySpec.KEY_POPUP_SIGN_DIALOG) && isSignDialog(decor, ctx)) {
            return "ids:sign_dialog";
        }

        // 3. Reader operation guide dialogs (guild_tip_* drawables / reader_mark_layout)
        if (cfg.isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)) {
            if (HostIds.find(decor, ctx, "reader_mark_layout") != null) {
                return "ids:reader_mark_layout";
            }
            if (treeHasReaderGuide(decor)) {
                return "drawable:reader_guide";
            }
        }

        // 4. Structural ID signatures (handles pre-hook or custom dialog inflation)
        if (cfg.isEffective(PurifySpec.KEY_POPUP_POSTER)) {
            if (HostIds.hasAll(decor, ctx, "ivImageContent", "imgClose")) {
                return "ids:ivImageContent+imgClose";
            }
            if (HostIds.hasAll(decor, ctx, "layoutContainer", "fragment_layout_about", "imgClose")) {
                return "ids:fragment_library_dialog";
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_HOST_PROMO)) {
            if (HostIds.hasAll(decor, ctx, "sureBtn1", "imgClose")
                    || HostIds.hasAll(decor, ctx, "contentLayoutLost", "imgClose")) {
                return "ids:reg_reward_dialog";
            }
            if (HostIds.hasAll(decor, ctx, "tvInvite", "tvMore", "imgClose")) {
                return "ids:welfare_redbag_dialog";
            }
            if (HostIds.hasAll(decor, ctx, "btnCatch", "btnClose", "tvTip")) {
                return "ids:member_open_dialog";
            }
            if (HostIds.hasAll(decor, ctx, "layoutContainer", "tvOpen", "tvContent", "imgClose")) {
                return "ids:push_notify_dialog";
            }
        }
        if (cfg.isEffective(PurifySpec.KEY_POPUP_SDK_AD)) {
            if (HostIds.hasAll(decor, ctx, "rootTouchGroup", "layoutAd")
                    || HostIds.hasAll(decor, ctx, "beizi_interstitial_root_container_rl")
                    || HostIds.hasAll(decor, ctx, "jad_native_insert_ad_root")) {
                return "ids:sdk_interstitial_dialog";
            }
        }
        return null;
    }

    private static String findBlockedLayoutInTree(View root, PurifyConfig cfg) {
        int[] visited = new int[] {0};
        return scanDialogLayouts(root, cfg, visited);
    }

    private static String scanDialogLayouts(View view, PurifyConfig cfg, int[] visited) {
        if (view == null || visited[0] >= MAX_DIALOG_SCAN_NODES) {
            return null;
        }
        visited[0]++;
        String layout = LayoutTracker.layoutOf(view);
        if (layout != null) {
            if (cfg.isEffective(PurifySpec.KEY_POPUP_POSTER)
                    && ("fragment_library_image_dialog".equals(layout)
                    || "fragment_library_dialog".equals(layout))) {
                return layout;
            }
            if (cfg.isEffective(PurifySpec.KEY_POPUP_HOST_PROMO)
                    && ("sf_reg_reward_image_dialog".equals(layout)
                    || "layout_welfare_redbag_dialog".equals(layout)
                    || "layout_member_open_dialog".equals(layout)
                    || "layout_push_notify".equals(layout)
                    || "layout_push_my_notify".equals(layout))) {
                return layout;
            }
            if (cfg.isEffective(PurifySpec.KEY_POPUP_SIGN_DIALOG)
                    && "layout_sign_dialog".equals(layout)) {
                return layout;
            }
            if (cfg.isEffective(PurifySpec.KEY_READER_SHARE_GUIDE)
                    && "blb_reader_fragment_menu_click_tips".equals(layout)) {
                return layout;
            }
            if (cfg.isEffective(PurifySpec.KEY_POPUP_SDK_AD)
                    && ("adx_interstitial_ad_dialog_layout".equals(layout)
                    || "zfcj_layout_native_ad_pop".equals(layout)
                    || "activity_vlion_jdinterstitial".equals(layout)
                    || "activity_beizi_interstitial".equals(layout))) {
                return layout;
            }
        }
        if (view instanceof ViewGroup) {
            ViewGroup group = (ViewGroup) view;
            int count = group.getChildCount();
            for (int i = 0; i < count && visited[0] < MAX_DIALOG_SCAN_NODES; i++) {
                String found = scanDialogLayouts(group.getChildAt(i), cfg, visited);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static void safeDismiss(Dialog dialog) {
        try {
            if (dialog.isShowing()) {
                dialog.dismiss();
            }
        } catch (Throwable ignored) {
        }
    }
}
