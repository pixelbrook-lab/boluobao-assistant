package io.local.blbhook;

import android.app.Application;
import android.content.Context;
import android.content.pm.PackageInfo;
import android.util.Log;

import java.lang.reflect.Method;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface;

public final class HookEntry extends XposedModule {
    static final String TAG = "BLBHook";
    private static final String TARGET = "com.sfacg";

    private final AtomicBoolean attachHooked = new AtomicBoolean(false);
    private final Diag diag = new Diag(this);

    public HookEntry() {
        super();
    }

    @Override
    public void onModuleLoaded(XposedModuleInterface.ModuleLoadedParam param) {
        try {
            if (param.isSystemServer()) {
                return;
            }
            String process = param.getProcessName();
            if (isTargetProcess(process)) {
                diag.installCoreHooks();
                installAttachHook("onModuleLoaded:" + process);
            }
        } catch (Throwable t) {
            safeError("onModuleLoaded failed", t);
        }
    }

    @Override
    public void onPackageLoaded(XposedModuleInterface.PackageLoadedParam param) {
        try {
            if (!TARGET.equals(param.getPackageName())) {
                return;
            }
            noteLoaded("onPackageLoaded");
            diag.installCoreHooks();
            installAttachHook("onPackageLoaded");
        } catch (Throwable t) {
            safeError("onPackageLoaded failed", t);
        }
    }

    @Override
    public void onPackageReady(XposedModuleInterface.PackageReadyParam param) {
        try {
            if (!TARGET.equals(param.getPackageName())) {
                return;
            }
            noteLoaded("onPackageReady");
            diag.installCoreHooks();
            diag.onPackageReady(param.getClassLoader());
            installAttachHook("onPackageReady");
        } catch (Throwable t) {
            safeError("onPackageReady failed", t);
        }
    }

    private void noteLoaded(String stage) {
        safeInfo("BLBHook loaded in com.sfacg (version=" + hostVersion(null) + ") via " + stage);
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
                    if (self instanceof Context
                            && TARGET.equals(((Context) self).getPackageName())) {
                        if (self instanceof Application) {
                            diag.onApplicationAttach((Application) self);
                        }
                        safeInfo("BLBHook saw Application.attach in com.sfacg (version="
                                + hostVersion((Context) self) + ")");
                    }
                } catch (Throwable t) {
                    safeError("Application.attach observer failed", t);
                }
                return result;
            });
            safeInfo("Hooked android.app.Application.attach from " + from);
        } catch (Throwable t) {
            attachHooked.set(false);
            safeError("Failed to hook Application.attach from " + from, t);
        }
    }

    private static boolean isTargetProcess(String process) {
        return TARGET.equals(process) || (process != null && process.startsWith(TARGET + ":"));
    }

    private static String hostVersion(Context preferred) {
        Context app = preferred;
        if (app == null) {
            app = Prefs.getCurrentApplication();
        }
        if (app == null) {
            return "unknown";
        }
        try {
            PackageInfo pi = app.getPackageManager().getPackageInfo(TARGET, 0);
            if (pi.versionName != null && !pi.versionName.isEmpty()) {
                return pi.versionName;
            }
        } catch (Throwable ignored) {
        }
        return "unknown";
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
