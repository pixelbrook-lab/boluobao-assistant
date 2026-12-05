package io.local.blbhook;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.local.blbhook.purify.LayoutTracker;
import io.local.blbhook.purify.PopupBlocker;
import io.local.blbhook.purify.ViewSweeper;
import io.local.blbhook.ui.EntryAnchor;
import io.local.blbhook.ui.SettingsSheet;

public final class HookEntry extends XposedModule {
    static final String TAG = "BLBHook";
    private static final String TARGET = "com.sfacg";
    private static final String MAIN_ACTIVITY = "com.sf.ui.main.MainActivity";
    private static final String SPLASH_ACTIVITY = "com.sf.ui.launcher.SplashSecondActivity";

    private final AtomicBoolean attachHooked = new AtomicBoolean(false);
    private final AtomicBoolean activityHooked = new AtomicBoolean(false);
    private final HostHooks hostHooks = new HostHooks(this);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public HookEntry() {
        super();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        try {
            if (!param.isSystemServer() && TARGET.equals(param.getProcessName())) {
                installHooks("onModuleLoaded");
            }
        } catch (Throwable error) {
            safeError("onModuleLoaded failed", error);
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        try {
            if (TARGET.equals(param.getPackageName())) {
                installHooks("onPackageLoaded");
            }
        } catch (Throwable error) {
            safeError("onPackageLoaded failed", error);
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        try {
            if (TARGET.equals(param.getPackageName())) {
                installHooks("onPackageReady");
            }
        } catch (Throwable error) {
            safeError("onPackageReady failed", error);
        }
    }

    private void installHooks(String from) {
        installAttachHook(from);
        installActivityHooks();
        LayoutTracker.install(this);
        PopupBlocker.install(this);
    }

    private void installAttachHook(String from) {
        if (!attachHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Method attach = Application.class.getDeclaredMethod("attach", Context.class);
            hook(attach).setId("blbhook-application-attach").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Application && TARGET.equals(((Application) self).getPackageName())) {
                        Application app = (Application) self;
                        hostHooks.install(app);
                        SigninService.get().initialize(app);
                        safeInfo("BLBHook 0.4.0 ready in com.sfacg");
                    }
                } catch (Throwable error) {
                    safeError("Application.attach observer failed", error);
                }
                return result;
            });
        } catch (Throwable error) {
            attachHooked.set(false);
            safeError("Failed to hook Application.attach from " + from, error);
        }
    }

    private void installActivityHooks() {
        if (!activityHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Method postResume = Activity.class.getDeclaredMethod("onPostResume");
            hook(postResume).setId("blbhook-main-post-resume").intercept(chain -> {
                Object result = chain.proceed();
                observeActivity(chain.getThisObject(), false);
                return result;
            });
            Method focus = Activity.class.getDeclaredMethod("onWindowFocusChanged", boolean.class);
            hook(focus).setId("blbhook-main-window-focus").intercept(chain -> {
                Object result = chain.proceed();
                Object focused = chain.getArg(0);
                if (Boolean.TRUE.equals(focused)) {
                    observeActivity(chain.getThisObject(), true);
                }
                return result;
            });
        } catch (Throwable error) {
            activityHooked.set(false);
            safeError("Failed to hook Activity lifecycle", error);
        }
    }

    private void observeActivity(Object self, boolean focused) {
        try {
            if (!(self instanceof Activity)) {
                return;
            }
            final Activity activity = (Activity) self;
            String name = activity.getClass().getName();
            if (SPLASH_ACTIVITY.equals(name)) {
                PopupBlocker.onSplashActivity(activity);
                return;
            }
            if (MAIN_ACTIVITY.equals(name)) {
                attachEntryWhenReady(activity, 0);
                boolean hasFocus = focused || activity.hasWindowFocus();
                SigninService.get().onMainActivity(activity, hasFocus);
            }
            if (ViewSweeper.isSupportedActivity(name)) {
                ViewSweeper.get().onActivityVisible(activity);
            }
        } catch (Throwable error) {
            safeError("Activity observer failed", error);
        }
    }

    private void attachEntryWhenReady(final Activity activity, final int attempt) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        boolean attached = EntryAnchor.attachLongPress(activity, new Runnable() {
            @Override
            public void run() {
                SettingsSheet.show(activity, SigninService.get());
            }
        });
        if (!attached && attempt < 5) {
            mainHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    attachEntryWhenReady(activity, attempt + 1);
                }
            }, 400L);
        }
    }

    private void safeInfo(String message) {
        try {
            log(Log.INFO, TAG, message);
        } catch (Throwable ignored) {
        }
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private void safeError(String message, Throwable error) {
        try {
            log(Log.ERROR, TAG, message, error);
        } catch (Throwable ignored) {
        }
        try {
            Log.e(TAG, message, error);
        } catch (Throwable ignored) {
        }
    }
}
