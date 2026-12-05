package io.local.blbhook.purify;

import android.content.Context;
import android.content.res.Resources;
import android.util.Log;
import android.util.SparseArray;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Method;
import java.util.WeakHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

/**
 * Records exact layout resource entry names on inflated watched root views before DataBinding
 * can strip XML tags. Uses WeakHashMap so detached views are garbage-collected normally.
 */
public final class LayoutTracker {
    private static final String TAG = "BLBHook";
    private static final String MISS = "";

    private static final AtomicBoolean HOOKED = new AtomicBoolean(false);
    private static final SparseArray<String> NAME_CACHE = new SparseArray<String>();
    private static final WeakHashMap<View, String> VIEW_LAYOUTS = new WeakHashMap<View, String>();

    private LayoutTracker() {
    }

    public static void install(XposedModule module) {
        if (module == null || !HOOKED.compareAndSet(false, true)) {
            return;
        }
        try {
            Method inflate = LayoutInflater.class.getDeclaredMethod(
                    "inflate", int.class, ViewGroup.class, boolean.class);
            module.hook(inflate).setId("blbhook-layout-tracker").intercept(chain -> {
                Object arg0 = chain.getArg(0);
                Object arg1 = chain.getArg(1);
                Object arg2 = chain.getArg(2);
                int resId = (arg0 instanceof Integer) ? ((Integer) arg0).intValue() : 0;
                ViewGroup root = (arg1 instanceof ViewGroup) ? (ViewGroup) arg1 : null;
                boolean attachToRoot = Boolean.TRUE.equals(arg2);
                int beforeCount = (attachToRoot && root != null) ? root.getChildCount() : -1;

                Object result = chain.proceed();

                try {
                    if (resId != 0 && result instanceof View) {
                        LayoutInflater inflater = (chain.getThisObject() instanceof LayoutInflater)
                                ? (LayoutInflater) chain.getThisObject() : null;
                        String name = resolveLayoutName(inflater, (View) result, resId);
                        if (name != null && PurifySpec.isWatchedLayout(name)) {
                            recordInflated(result, root, attachToRoot, beforeCount, name);
                        }
                    }
                } catch (Throwable ignored) {
                    // Never disturb host inflation.
                }
                return result;
            });
            Log.i(TAG, "Layout tracker ready");
        } catch (Throwable error) {
            HOOKED.set(false);
            Log.e(TAG, "Failed to hook LayoutInflater.inflate", error);
        }
    }

    public static String layoutOf(View view) {
        if (view == null) {
            return null;
        }
        synchronized (VIEW_LAYOUTS) {
            return VIEW_LAYOUTS.get(view);
        }
    }

    private static void recordInflated(Object result, ViewGroup root, boolean attachToRoot,
                                       int beforeCount, String layoutName) {
        if (attachToRoot && root != null && beforeCount >= 0) {
            int after = root.getChildCount();
            if (after > beforeCount) {
                for (int i = beforeCount; i < after; i++) {
                    View child = root.getChildAt(i);
                    if (child != null) {
                        synchronized (VIEW_LAYOUTS) {
                            VIEW_LAYOUTS.put(child, layoutName);
                        }
                        notifyInflatedSafe(child, layoutName);
                    }
                }
                return;
            }
        }
        if (result instanceof View) {
            View view = (View) result;
            synchronized (VIEW_LAYOUTS) {
                VIEW_LAYOUTS.put(view, layoutName);
            }
            notifyInflatedSafe(view, layoutName);
        }
    }

    private static void notifyInflatedSafe(View view, String layoutName) {
        try {
            ViewSweeper.get().onWatchedLayoutInflated(view, layoutName);
        } catch (Throwable ignored) {
            // Never disturb host inflation.
        }
    }

    private static String resolveLayoutName(LayoutInflater inflater, View result, int resId) {
        synchronized (NAME_CACHE) {
            String cached = NAME_CACHE.get(resId);
            if (cached != null) {
                return cached.isEmpty() ? null : cached;
            }
        }
        String resolved = null;
        try {
            Context ctx = inflater != null ? inflater.getContext() : result.getContext();
            if (ctx != null) {
                Resources res = ctx.getResources();
                if (res != null) {
                    resolved = res.getResourceEntryName(resId);
                }
            }
        } catch (Throwable ignored) {
            resolved = null;
        }
        synchronized (NAME_CACHE) {
            NAME_CACHE.put(resId, resolved == null ? MISS : resolved);
        }
        return resolved;
    }
}
