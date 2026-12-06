package io.local.blbhook.export;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.HashSet;
import java.util.Set;
import java.util.WeakHashMap;

import io.github.libxposed.api.XposedModule;
import io.local.blbhook.HostHooks;
import io.local.blbhook.Prefs;
import io.local.blbhook.purify.HostIds;
import io.local.blbhook.ui.Toasts;

public final class NovelDetailHooks {
    private static final String TAG = "BLBHook";
    private static final String[] DETAIL_ACTIVITIES = {
            "com.sf.ui.novel.detail.NovelDetailListActivity",
            "com.dy.sf.ui.novel.detail.NovelDetailListActivity"
    };
    private static final String[] ID_KEYS = {
            "novelId", "novelID", "novel_id", "bookId", "bookID", "id"
    };
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final Set<String> HOOKED_METHODS = new HashSet<String>();
    private static final Set<String> EXTRA_KEYS_LOGGED = new HashSet<String>();
    private static final WeakHashMap<View, Boolean> ATTACHED = new WeakHashMap<View, Boolean>();

    private static Activity currentDetail;
    private static long currentNovelId;
    private static boolean detailResumed;
    private static boolean installed;

    private NovelDetailHooks() {
    }

    public static synchronized void install(XposedModule module, Application application) {
        if (module == null || application == null || installed) {
            return;
        }
        installed = true;
        for (String className : DETAIL_ACTIVITIES) {
            try {
                Class<?> type = Class.forName(className, false, application.getClassLoader());
                hookLifecycle(module, type, "onResume");
                hookLifecycle(module, type, "onPause");
                hookLifecycle(module, type, "onDestroy");
            } catch (ClassNotFoundException ignored) {
            } catch (Throwable error) {
                Log.w(TAG, "Novel detail hook unavailable: " + error.getClass().getSimpleName());
            }
        }
    }

    private static void hookLifecycle(XposedModule module, Class<?> type, String name)
            throws NoSuchMethodException {
        Method method = resolveLifecycle(type, name);
        String signature = method.toString();
        synchronized (HOOKED_METHODS) {
            if (!HOOKED_METHODS.add(signature)) {
                return;
            }
        }
        module.hook(method).setId("blbhook-novel-detail-" + name + "-" + HOOKED_METHODS.size())
                .intercept(chain -> {
                    Object result = chain.proceed();
                    Object self = chain.getThisObject();
                    if (self instanceof Activity && isDetail((Activity) self)) {
                        if ("onResume".equals(name)) {
                            onDetailResumed((Activity) self);
                        } else if ("onPause".equals(name)) {
                            onDetailPaused((Activity) self);
                        } else {
                            onDetailDestroyed((Activity) self);
                        }
                    }
                    return result;
                });
    }

    private static Method resolveLifecycle(Class<?> type, String name) throws NoSuchMethodException {
        Class<?> current = type;
        while (current != null) {
            try {
                return current.getDeclaredMethod(name);
            } catch (NoSuchMethodException ignored) {
                current = current.getSuperclass();
            }
        }
        throw new NoSuchMethodException(type.getName() + "." + name);
    }

    private static boolean isDetail(Activity activity) {
        String name = activity.getClass().getName();
        for (String expected : DETAIL_ACTIVITIES) {
            if (expected.equals(name)) {
                return true;
            }
        }
        return false;
    }

    private static void onDetailResumed(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            currentDetail = activity;
            detailResumed = true;
            currentNovelId = resolveNovelId(activity);
        }
        logExtraSchemaOnce(activity);
        attachDownloadWhenReady(activity, 0);
    }

    private static void onDetailPaused(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            if (currentDetail == activity) {
                detailResumed = false;
            }
        }
    }

    private static void onDetailDestroyed(Activity activity) {
        synchronized (NovelDetailHooks.class) {
            if (currentDetail == activity) {
                currentDetail = null;
                currentNovelId = 0L;
                detailResumed = false;
            }
        }
    }

    public static Activity foregroundDetail() {
        synchronized (NovelDetailHooks.class) {
            if (!detailResumed || currentDetail == null || currentDetail.isFinishing()
                    || currentDetail.isDestroyed()) {
                return null;
            }
            return currentDetail;
        }
    }

    public static long currentNovelId() {
        synchronized (NovelDetailHooks.class) {
            return detailResumed ? currentNovelId : 0L;
        }
    }

    public static void openFromPanel(Activity panelActivity) {
        Activity detail = foregroundDetail();
        if (detail == null) {
            Toasts.show(panelActivity, "请先打开书籍详情页，长按「下载」导出");
            return;
        }
        NovelExportSheet.show(detail);
    }

    private static long resolveNovelId(Activity activity) {
        Intent intent = activity.getIntent();
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras != null) {
            for (String key : ID_KEYS) {
                if (extras.containsKey(key)) {
                    long value = positiveLong(extras.get(key));
                    if (value > 0L) {
                        return value;
                    }
                }
            }
        }
        Class<?> type = activity.getClass();
        while (type != null && type != Activity.class) {
            for (Field field : type.getDeclaredFields()) {
                for (String key : ID_KEYS) {
                    if (!key.equals(field.getName())) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        long value = positiveLong(field.get(activity));
                        if (value > 0L) {
                            return value;
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
            type = type.getSuperclass();
        }
        return HostHooks.lastNovelId();
    }

    private static long positiveLong(Object value) {
        try {
            if (value instanceof Number) {
                long result = ((Number) value).longValue();
                return result > 0L ? result : 0L;
            }
            if (value instanceof String) {
                long result = Long.parseLong((String) value);
                return result > 0L ? result : 0L;
            }
        } catch (NumberFormatException ignored) {
        }
        return 0L;
    }

    private static void logExtraSchemaOnce(Activity activity) {
        if (!Prefs.getBoolean(Prefs.DEBUG, false)) {
            return;
        }
        String className = activity.getClass().getName();
        synchronized (EXTRA_KEYS_LOGGED) {
            if (!EXTRA_KEYS_LOGGED.add(className)) {
                return;
            }
        }
        StringBuilder keys = new StringBuilder();
        Intent intent = activity.getIntent();
        Bundle extras = intent == null ? null : intent.getExtras();
        if (extras != null) {
            for (String key : extras.keySet()) {
                Object value = extras.get(key);
                if (keys.length() > 0) {
                    keys.append(',');
                }
                keys.append(key).append(':')
                        .append(value == null ? "null" : value.getClass().getSimpleName());
            }
        }
        Log.d(TAG, "Novel detail intent extra names/types=" + keys);
    }

    private static void attachDownloadWhenReady(final Activity activity, final int attempt) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        boolean attached = attach(activity, "cache_download") | attach(activity, "iv_download");
        if (!attached && attempt < 6) {
            MAIN.postDelayed(new Runnable() {
                @Override
                public void run() {
                    attachDownloadWhenReady(activity, attempt + 1);
                }
            }, 400L);
        }
    }

    private static boolean attach(Activity activity, String resourceName) {
        View view = HostIds.find(activity.getWindow().getDecorView(), activity, resourceName);
        if (view == null) {
            return false;
        }
        attachLongClick(view);
        if (view.getParent() instanceof View) {
            attachLongClick((View) view.getParent());
        }
        return true;
    }

    private static void attachLongClick(final View view) {
        synchronized (ATTACHED) {
            if (ATTACHED.containsKey(view)) {
                return;
            }
            ATTACHED.put(view, Boolean.TRUE);
        }
        final View.OnLongClickListener previous = currentLongClick(view);
        view.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (previous != null) {
                    try {
                        previous.onLongClick(v);
                    } catch (RuntimeException ignored) {
                    }
                }
                Activity activity = foregroundDetail();
                if (activity != null) {
                    NovelExportSheet.show(activity);
                } else {
                    Toasts.show(v.getContext(), "请重新打开书籍详情页后导出");
                }
                return true;
            }
        });
        view.setLongClickable(true);
    }

    private static View.OnLongClickListener currentLongClick(View view) {
        try {
            Field infoField = View.class.getDeclaredField("mListenerInfo");
            infoField.setAccessible(true);
            Object info = infoField.get(view);
            if (info == null) {
                return null;
            }
            Field longField = info.getClass().getDeclaredField("mOnLongClickListener");
            longField.setAccessible(true);
            Object listener = longField.get(info);
            return listener instanceof View.OnLongClickListener
                    ? (View.OnLongClickListener) listener : null;
        } catch (Throwable ignored) {
            return null;
        }
    }
}
