package io.local.blbhook;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

public final class HostHooks {
    public static final long FRESH_MS = 120_000L;
    private static final String API_HOST = "api.sfacg.com";
    private static final ThreadLocal<Boolean> INTERNAL = new ThreadLocal<Boolean>();

    private static volatile SignedSnapshot snapshot;
    private static volatile Object apiClient;

    private final XposedModule module;
    private final AtomicBoolean installed = new AtomicBoolean(false);

    public HostHooks(XposedModule module) {
        this.module = module;
    }

    public void install(Application application) {
        if (application == null || !installed.compareAndSet(false, true)) {
            return;
        }
        ClassLoader loader = application.getClassLoader();
        installRequestBuild(loader);
        installNewCall(loader);
    }

    private void installRequestBuild(ClassLoader loader) {
        try {
            Class<?> builderType = Class.forName("okhttp3.Request$Builder", false, loader);
            Class<?> requestType = Class.forName("okhttp3.Request", false, loader);
            final Method requestUrl = requestType.getMethod("url");
            final Method requestHeader = requestType.getMethod("header", String.class);
            Method build = builderType.getDeclaredMethod("build");
            module.hook(build).setId("blbhook-signed-request").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if (result != null && !isInternal()) {
                        Object url = requestUrl.invoke(result);
                        if (isApiUrl(String.valueOf(url))) {
                            Object security = requestHeader.invoke(result, "SFSecurity");
                            String value = security == null ? null : String.valueOf(security);
                            if (value != null && !value.trim().isEmpty()) {
                                snapshot = new SignedSnapshot(result, apiClient, System.currentTimeMillis());
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.e("BLBHook", "signed request observer failed", t);
                }
                return result;
            });
            Log.i("BLBHook", "Host request signature capture ready");
        } catch (Throwable t) {
            installed.set(false);
            Log.e("BLBHook", "failed to hook request signing", t);
        }
    }

    private void installNewCall(ClassLoader loader) {
        try {
            Class<?> clientType = Class.forName("okhttp3.OkHttpClient", false, loader);
            Class<?> requestType = Class.forName("okhttp3.Request", false, loader);
            final Method requestUrl = requestType.getMethod("url");
            Method newCall = clientType.getDeclaredMethod("newCall", requestType);
            module.hook(newCall).setId("blbhook-api-client").intercept(chain -> {
                try {
                    Object request = chain.getArg(0);
                    Object url = request == null ? null : requestUrl.invoke(request);
                    if (url != null && isApiUrl(String.valueOf(url))) {
                        Object client = chain.getThisObject();
                        apiClient = client;
                        SignedSnapshot current = snapshot;
                        if (current != null && current.request == request && current.client == null) {
                            snapshot = new SignedSnapshot(current.request, client, current.capturedAtMs);
                        }
                    }
                } catch (Throwable t) {
                    Log.e("BLBHook", "API client observer failed", t);
                }
                return chain.proceed();
            });
            Log.i("BLBHook", "Host API client capture ready");
        } catch (Throwable t) {
            installed.set(false);
            Log.e("BLBHook", "failed to hook API client", t);
        }
    }

    private static boolean isApiUrl(String value) {
        try {
            return API_HOST.equals(URI.create(value).getHost());
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static boolean isInternal() {
        return Boolean.TRUE.equals(INTERNAL.get());
    }

    public static boolean enterInternal() {
        boolean previous = isInternal();
        INTERNAL.set(Boolean.TRUE);
        return previous;
    }

    public static void exitInternal(boolean previous) {
        if (previous) {
            INTERNAL.set(Boolean.TRUE);
        } else {
            INTERNAL.remove();
        }
    }

    public static SignedSnapshot currentSnapshot() {
        SignedSnapshot current = snapshot;
        if (current == null || current.request == null || current.client == null
                || System.currentTimeMillis() - current.capturedAtMs > FRESH_MS) {
            return null;
        }
        return current;
    }

    public static final class SignedSnapshot {
        private final Object request;
        private final Object client;
        private final long capturedAtMs;

        private SignedSnapshot(Object request, Object client, long capturedAtMs) {
            this.request = request;
            this.client = client;
            this.capturedAtMs = capturedAtMs;
        }

        public Object request() {
            return request;
        }

        public Object client() {
            return client;
        }

        public long capturedAtMs() {
            return capturedAtMs;
        }
    }
}
