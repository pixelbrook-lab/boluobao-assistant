package io.local.blbhook;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.FileInputStream;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;
import io.local.blbhook.probe.ChapterProbe;
import io.local.blbhook.export.ChapterCacheAccess;
import io.local.blbhook.export.NovelDetailHooks;
import io.local.blbhook.export.NovelExportService;
import io.local.blbhook.purify.LayoutTracker;
import io.local.blbhook.purify.PopupBlocker;
import io.local.blbhook.purify.ViewSweeper;
import io.local.blbhook.ui.EntryAnchor;
import io.local.blbhook.ui.NavBarOverlay;
import io.local.blbhook.ui.SettingsSheet;

public final class HookEntry extends XposedModule {
    static final String TAG = "BLBHook";
    private static final String TARGET = "com.sfacg";
    private static final String MAIN_ACTIVITY = "com.sf.ui.main.MainActivity";
    private static final String SPLASH_ACTIVITY = "com.sf.ui.launcher.SplashSecondActivity";

    private volatile String processName;
    private final AtomicBoolean attachHooked = new AtomicBoolean(false);
    private final AtomicBoolean onCreateHooked = new AtomicBoolean(false);
    private final AtomicBoolean activityHooked = new AtomicBoolean(false);
    private final AtomicBoolean readyLogged = new AtomicBoolean(false);
    private final AtomicBoolean hostResultHooked = new AtomicBoolean(false);
    private final HostHooks hostHooks = new HostHooks(this);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public HookEntry() {
        super();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        try {
            processName = param.getProcessName();
            if (!param.isSystemServer() && TARGET.equals(processName)) {
                installHooks("onModuleLoaded");
            }
        } catch (Throwable error) {
            safeError("onModuleLoaded failed", error);
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        try {
            if (TARGET.equals(param.getPackageName()) && isMainProcess()) {
                installHooks("onPackageLoaded");
            }
        } catch (Throwable error) {
            safeError("onPackageLoaded failed", error);
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        try {
            if (TARGET.equals(param.getPackageName()) && isMainProcess()) {
                installHooks("onPackageReady");
            }
        } catch (Throwable error) {
            safeError("onPackageReady failed", error);
        }
    }

    private void installHooks(String from) {
        installAttachHook(from);
        installOnCreateHook(from);
        installActivityHooks();
        ViewSweeper.get().installHooks(this);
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
                    if (self instanceof Application
                            && TARGET.equals(((Application) self).getPackageName())
                            && isMainProcess()) {
                        initInHostApplication((Application) self);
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

    private void installOnCreateHook(String from) {
        if (!onCreateHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Method onCreate = Application.class.getDeclaredMethod("onCreate");
            hook(onCreate).setId("blbhook-application-oncreate").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Application
                            && TARGET.equals(((Application) self).getPackageName())
                            && isMainProcess()) {
                        initInHostApplication((Application) self);
                    }
                } catch (Throwable error) {
                    safeError("Application.onCreate observer failed", error);
                }
                return result;
            });
        } catch (Throwable error) {
            onCreateHooked.set(false);
            safeError("Failed to hook Application.onCreate from " + from, error);
        }
    }

    private void initInHostApplication(Application app) {
        Prefs.init(app);
        hostHooks.install(app);
        ChapterCacheAccess.install(this, app);
        NovelDetailHooks.install(this, app);
        NovelExportService.get().initialize(app);
        ShelfExportService.get().initialize(app);
        installHostActivityResultHook(app.getClassLoader());
        ViewSweeper.get().installClassLoaderHooks(this, app.getClassLoader());
        if (ChapterProbe.ENABLED) {
            ChapterProbe.install(this, app);
        }
        SigninService.get().initialize(app);
        BgSigninWorker.install(this, app);
        if (readyLogged.compareAndSet(false, true)) {
            safeInfo("BLBHook " + moduleVersionName(app) + " ready in com.sfacg");
        }
    }

    private String moduleVersionName(Application app) {
        try {
            return app.getPackageManager().getPackageArchiveInfo(
                    getModuleApplicationInfo().sourceDir, 0).versionName;
        } catch (Throwable error) {
            return "unknown";
        }
    }

    private void installHostActivityResultHook(ClassLoader loader) {
        if (loader == null || !hostResultHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> mainType = Class.forName(MAIN_ACTIVITY, false, loader);
            Method declared = mainType.getDeclaredMethod(
                    "onActivityResult", int.class, int.class, android.content.Intent.class);
            hook(declared).setId("blbhook-main-activity-result").intercept(chain -> {
                Object result = chain.proceed();
                Object requestCode = chain.getArg(0);
                if (requestCode instanceof Integer
                        && ShelfExportService.get().handlesRequest((Integer) requestCode)
                        && chain.getThisObject() instanceof Activity) {
                    ShelfExportService.get().onActivityResult(
                            (Activity) chain.getThisObject(), (Integer) requestCode,
                            (Integer) chain.getArg(1), (android.content.Intent) chain.getArg(2));
                }
                return result;
            });
            safeInfo("Host activity result bridge ready");
        } catch (NoSuchMethodException ignored) {
        } catch (Throwable error) {
            safeError("Failed to hook MainActivity.onActivityResult", error);
        }
    }

    private boolean isMainProcess() {
        String name = processName;
        if (name != null && !name.isEmpty()) {
            return TARGET.equals(name);
        }
        if (Build.VERSION.SDK_INT >= 28) {
            try {
                String current = Application.getProcessName();
                if (current != null && !current.isEmpty()) {
                    processName = current;
                    return TARGET.equals(current);
                }
            } catch (Throwable ignored) {
            }
        }
        String cmdline = readProcessNameFromProc();
        if (cmdline != null && !cmdline.isEmpty()) {
            processName = cmdline;
            return TARGET.equals(cmdline);
        }
        return true;
    }

    private static String readProcessNameFromProc() {
        FileInputStream input = null;
        try {
            input = new FileInputStream("/proc/self/cmdline");
            byte[] buf = new byte[128];
            int count = input.read(buf);
            if (count <= 0) {
                return null;
            }
            int end = 0;
            while (end < count && buf[end] != 0) {
                end++;
            }
            return new String(buf, 0, end, StandardCharsets.UTF_8).trim();
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (input != null) {
                try {
                    input.close();
                } catch (Throwable ignored) {
                }
            }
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
            Method activityResult = Activity.class.getDeclaredMethod(
                    "onActivityResult", int.class, int.class, android.content.Intent.class);
            hook(activityResult).setId("blbhook-shelf-export-result").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object requestCode = chain.getArg(0);
                    if (requestCode instanceof Integer
                            && ShelfExportService.get().handlesRequest((Integer) requestCode)
                            && chain.getThisObject() instanceof Activity) {
                        ShelfExportService.get().onActivityResult(
                                (Activity) chain.getThisObject(), (Integer) requestCode,
                                (Integer) chain.getArg(1), (android.content.Intent) chain.getArg(2));
                    }
                } catch (Throwable error) {
                    safeError("Shelf export result observer failed", error);
                }
                return result;
            });
            Method dispatchKey = Activity.class.getDeclaredMethod(
                    "dispatchKeyEvent", android.view.KeyEvent.class);
            hook(dispatchKey).setId("blbhook-settings-dispatch-key").intercept(chain -> {
                Object self = chain.getThisObject();
                Object evObj = chain.getArg(0);
                if (self instanceof Activity && evObj instanceof android.view.KeyEvent) {
                    if (SettingsSheet.onActivityDispatchKeyEvent(
                            (Activity) self, (android.view.KeyEvent) evObj)) {
                        return Boolean.TRUE;
                    }
                }
                return chain.proceed();
            });
            Method onBack = Activity.class.getDeclaredMethod("onBackPressed");
            hook(onBack).setId("blbhook-settings-on-back").intercept(chain -> {
                Object self = chain.getThisObject();
                if (self instanceof Activity && SettingsSheet.handleActivityBack((Activity) self)) {
                    return null;
                }
                return chain.proceed();
            });
            Method onDestroy = Activity.class.getDeclaredMethod("onDestroy");
            hook(onDestroy).setId("blbhook-settings-on-destroy").intercept(chain -> {
                try {
                    Object self = chain.getThisObject();
                    if (self instanceof Activity) {
                        SettingsSheet.onActivityDestroyed((Activity) self);
                        NavBarOverlay.onActivityDestroyed((Activity) self);
                        ViewSweeper.get().onActivityDestroyed((Activity) self);
                    }
                } catch (Throwable ignored) {
                }
                return chain.proceed();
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
