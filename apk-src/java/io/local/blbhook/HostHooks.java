package io.local.blbhook;

import android.app.Application;
import android.util.Log;

import java.lang.reflect.Method;
import java.net.URI;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import io.github.libxposed.api.XposedModule;

public final class HostHooks {
    public static final long FRESH_MS = 120_000L;
    private static final String API_HOST = "api.sfacg.com";
    private static final ThreadLocal<Boolean> INTERNAL = new ThreadLocal<Boolean>();

    private static volatile SignedSnapshot snapshot;
    private static volatile Object apiClient;
    private static volatile Object directApiClient;
    private static volatile long lastNovelId;

    private final XposedModule module;
    private final AtomicBoolean requestBuildHooked = new AtomicBoolean(false);
    private final AtomicBoolean newCallHooked = new AtomicBoolean(false);
    private final AtomicBoolean clientBuildHooked = new AtomicBoolean(false);

    public HostHooks(XposedModule module) {
        this.module = module;
    }

    public void install(Application application) {
        if (application == null) {
            return;
        }
        ClassLoader loader = application.getClassLoader();
        installRequestBuild(loader);
        installNewCall(loader);
        installClientBuild(loader);
    }

    private void installRequestBuild(ClassLoader loader) {
        if (!requestBuildHooked.compareAndSet(false, true)) {
            return;
        }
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
                            observeNovelUrl(String.valueOf(url));
                            Object security = requestHeader.invoke(result, "SFSecurity");
                            String value = security == null ? null : String.valueOf(security);
                            if (value != null && !value.trim().isEmpty()) {
                                Object bestClient = directApiClient != null ? directApiClient : apiClient;
                                snapshot = new SignedSnapshot(result, bestClient, System.currentTimeMillis());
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
            requestBuildHooked.set(false);
            Log.e("BLBHook", "failed to hook request signing", t);
        }
    }

    private void installNewCall(ClassLoader loader) {
        if (!newCallHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> clientType = Class.forName("okhttp3.OkHttpClient", false, loader);
            Class<?> requestType = Class.forName("okhttp3.Request", false, loader);
            final Method requestUrl = requestType.getMethod("url");
            Method newCall = clientType.getDeclaredMethod("newCall", requestType);
            module.hook(newCall).setId("blbhook-api-client").intercept(chain -> {
                try {
                    if (!isInternal()) {
                        Object request = chain.getArg(0);
                        Object url = request == null ? null : requestUrl.invoke(request);
                        if (url != null && isApiUrl(String.valueOf(url))) {
                            Object client = chain.getThisObject();
                            if (client != null) {
                                boolean verified = isHostApiClient(client);
                                if (verified) {
                                    directApiClient = client;
                                    apiClient = client;
                                } else if (apiClient == null) {
                                    apiClient = client;
                                }
                                SignedSnapshot current = snapshot;
                                if (current != null && current.request == request && current.client == null) {
                                    Object bestClient = directApiClient != null ? directApiClient : client;
                                    snapshot = new SignedSnapshot(current.request, bestClient, current.capturedAtMs);
                                }
                            }
                        }
                    }
                } catch (Throwable t) {
                    Log.e("BLBHook", "API client observer failed", t);
                }
                return chain.proceed();
            });
            Log.i("BLBHook", "Host API client capture ready");
        } catch (Throwable t) {
            newCallHooked.set(false);
            Log.e("BLBHook", "failed to hook API client", t);
        }
    }

    /**
     * Captures the host's official API OkHttpClient as soon as Application.onCreate() builds it
     * (containing the host's SFSecurity signing interceptor + persistent CookieJar), so background
     * sign-in works even without an Activity triggering an API request first.
     */
    private void installClientBuild(ClassLoader loader) {
        if (!clientBuildHooked.compareAndSet(false, true)) {
            return;
        }
        try {
            Class<?> builderType = Class.forName("okhttp3.OkHttpClient$Builder", false, loader);
            Method build = builderType.getDeclaredMethod("build");
            module.hook(build).setId("blbhook-client-build").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    if (result != null && isHostApiClient(result)) {
                        directApiClient = result;
                        apiClient = result;
                    }
                } catch (Throwable ignored) {
                }
                return result;
            });
            Log.i("BLBHook", "Host OkHttpClient builder capture ready");
        } catch (Throwable t) {
            clientBuildHooked.set(false);
            Log.w("BLBHook", "optional OkHttpClient.Builder.build hook skipped: " + t.getClass().getSimpleName());
        }
    }

    private static boolean isHostApiClient(Object client) {
        try {
            Method interceptorsMethod = client.getClass().getMethod("interceptors");
            Object listObj = interceptorsMethod.invoke(client);
            if (!(listObj instanceof List)) {
                return false;
            }
            List<?> interceptors = (List<?>) listObj;
            boolean hasApiLogger = false;
            boolean hasExtraInterceptor = interceptors.size() >= 2;
            for (int i = 0; i < interceptors.size(); i++) {
                Object it = interceptors.get(i);
                if (it != null && it.getClass().getName().contains("SFApiLoggingInterceptor")) {
                    hasApiLogger = true;
                }
            }
            if (!hasApiLogger || !hasExtraInterceptor) {
                return false;
            }
            Method cookieJarMethod = client.getClass().getMethod("cookieJar");
            Object jar = cookieJarMethod.invoke(client);
            if (jar == null) {
                return false;
            }
            // Exclude OkHttp's default NO_COOKIES stub (okhttp3.CookieJar$Companion$NoCookies / CookieJar$1)
            String jarName = jar.getClass().getName();
            return !jarName.startsWith("okhttp3.");
        } catch (Throwable ignored) {
            return false;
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

    /**
     * Returns only a verified host API OkHttpClient containing both the host's signing
     * interceptor + SFApiLoggingInterceptor and a non-default persistent CookieJar.
     */
    public static Object verifiedApiClient() {
        return directApiClient;
    }

    public static Object directApiClient() {
        Object direct = directApiClient;
        return direct != null ? direct : apiClient;
    }

    public static long lastNovelId() {
        return lastNovelId;
    }

    private static void observeNovelUrl(String value) {
        try {
            String path = URI.create(value).getPath();
            if (path == null || !path.startsWith("/novels/")) {
                return;
            }
            String id = path.substring("/novels/".length());
            if (id.isEmpty() || id.indexOf('/') >= 0) {
                return;
            }
            long parsed = Long.parseLong(id);
            if (parsed > 0L) {
                lastNovelId = parsed;
            }
        } catch (Throwable ignored) {
        }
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
