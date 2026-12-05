package io.local.blbhook.purify;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;

import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

/**
 * Blocks promotional poster dialogs, third-party ad SDK interstitial activities/dialogs,
 * host promotional popups, and automatically skips splash ads on {@code SplashSecondActivity}.
 */
public final class PopupBlocker {
    private static final String TAG = "BLBHook";
    private static final String SPLASH_ACTIVITY = "com.sf.ui.launcher.SplashSecondActivity";
    private static final int MAX_DIALOG_SCAN_NODES = 160;
    private static final int MAX_SPLASH_TICKS = 25;

    private static final AtomicBoolean HOOKED = new AtomicBoolean(false);
    private static final WeakHashMap<Dialog, Boolean> ALLOWED_DIALOGS = new WeakHashMap<Dialog, Boolean>();
    private static final WeakHashMap<Activity, Boolean> SPLASH_SCHEDULED = new WeakHashMap<Activity, Boolean>();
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
        hookDialogShow(module);
        Log.i(TAG, "Popup blocker ready");
    }

    private static void hookActivityCreate(XposedModule module) {
        try {
            Method onCreate = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
            module.hook(onCreate).setId("blbhook-popup-activity-create").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        maybeFinishBlockedActivity((Activity) self);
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

    private static void hookDialogShow(XposedModule module) {
        try {
            Method show = Dialog.class.getDeclaredMethod("show");
            module.hook(show).setId("blbhook-popup-dialog-show").intercept(chain -> {
                Object self = chain.getThisObject();
                if (self instanceof Dialog) {
                    Dialog dialog = (Dialog) self;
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

    public static void onSplashActivity(final Activity activity) {
        if (activity == null || !SPLASH_ACTIVITY.equals(activity.getClass().getName())) {
            return;
        }
        if (!PurifyConfig.shared().isEffective(PurifySpec.KEY_POPUP_SPLASH_SKIP)) {
            return;
        }
        hideSplashAds(activity);
        synchronized (SPLASH_SCHEDULED) {
            if (Boolean.TRUE.equals(SPLASH_SCHEDULED.get(activity))) {
                return;
            }
            SPLASH_SCHEDULED.put(activity, Boolean.TRUE);
        }
        scheduleSplashSkipTick(activity, 0);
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
                if (tryClickSplashSkip(activity)) {
                    Log.i(TAG, "Triggered splash ad skip on tick " + tick);
                    return;
                }
                scheduleSplashSkipTick(activity, tick + 1);
            }
        }, tick == 0 ? 80L : 120L);
    }

    private static void hideSplashAds(Activity activity) {
        try {
            Window window = activity.getWindow();
            View decor = window != null ? window.getDecorView() : null;
            if (decor == null) {
                return;
            }
            View openImg = HostIds.find(decor, activity, "open_image_view");
            if (openImg != null && openImg.getVisibility() == View.VISIBLE) {
                openImg.setVisibility(View.INVISIBLE);
            }
            View thirdContainer = HostIds.find(decor, activity, "layoutAdContainer");
            if (thirdContainer != null && thirdContainer.getVisibility() == View.VISIBLE) {
                thirdContainer.setVisibility(View.INVISIBLE);
            }
        } catch (Throwable ignored) {
        }
    }

    private static boolean tryClickSplashSkip(Activity activity) {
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
                    if (skip.performClick()) {
                        return true;
                    }
                }
            }
        } catch (Throwable ignored) {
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

        // 2. Structural ID signatures (handles pre-hook or custom dialog inflation)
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
