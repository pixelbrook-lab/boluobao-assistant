package io.local.blbhook.sfacg;

import java.io.IOException;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.Collections;

import io.local.blbhook.HostHooks;
import io.local.blbhook.Mask;

public final class HostTransport implements SfTransport {
    private static final String[] LIFTED_HEADERS = {
            "Accept-Charset", "Authorization", "Accept", "User-Agent", "SFSecurity"
    };

    private final Accessors accessors;
    private final SfClient.Logger logger;

    public HostTransport(ClassLoader loader, SfClient.Logger logger) throws ReflectiveOperationException {
        if (loader == null) {
            throw new IllegalArgumentException("loader must not be null");
        }
        this.accessors = new Accessors(loader);
        this.logger = logger;
    }

    @Override
    public SfClient.Response get(String pathAndQuery) {
        return request("GET", pathAndQuery, null);
    }

    @Override
    public SfClient.Response put(String path, String jsonBody) {
        if (jsonBody == null) {
            throw new IllegalArgumentException("jsonBody must not be null");
        }
        return request("PUT", path, jsonBody);
    }

    private SfClient.Response request(String method, String pathAndQuery, String jsonBody) {
        if (pathAndQuery == null || !pathAndQuery.startsWith("/") || pathAndQuery.startsWith("//")) {
            throw new IllegalArgumentException("path must start with exactly one '/'");
        }
        boolean previous = HostHooks.enterInternal();
        try {
            HostHooks.SignedSnapshot snapshot = awaitSnapshot();
            Object clientToUse;
            Object builder = accessors.builderConstructor.newInstance();
            accessors.url.invoke(builder, SfClient.API_HOST + pathAndQuery);
            if (snapshot != null) {
                clientToUse = snapshot.client();
                for (String name : LIFTED_HEADERS) {
                    Object value = accessors.requestHeader.invoke(snapshot.request(), name);
                    if (value != null && !String.valueOf(value).isEmpty()) {
                        accessors.header.invoke(builder, name, value);
                    }
                }
            } else {
                clientToUse = HostHooks.directApiClient();
                if (clientToUse == null) {
                    throw new IOException("No fresh signed host request or API client available");
                }
                accessors.header.invoke(builder, "Accept-Charset", "UTF-8");
                accessors.header.invoke(builder, "Accept", "application/vnd.sfacg.api+json;version=1");
            }
            if (jsonBody != null) {
                Object body = createRequestBody(jsonBody);
                accessors.method.invoke(builder, method, body);
                accessors.header.invoke(builder, "Content-Type", "application/json; charset=UTF-8");
            } else {
                accessors.method.invoke(builder, method, null);
            }
            Object request = accessors.build.invoke(builder);
            Object call = accessors.newCall.invoke(clientToUse, request);
            Object response = null;
            try {
                response = accessors.execute.invoke(call);
                int code = (Integer) accessors.code.invoke(response);
                Object responseBody = accessors.body.invoke(response);
                String text = responseBody == null ? "" : String.valueOf(accessors.string.invoke(responseBody));
                debug("host transport (" + (snapshot != null ? "snapshot" : "direct")
                        + ") method=" + method + " path=" + pathAndQuery + " http=" + code);
                debug("response path=" + pathAndQuery + " json=" + Mask.json(text));
                return SfClient.Response.create(code, text,
                        Collections.<String, java.util.List<String>>emptyMap(), null);
            } finally {
                if (response != null) {
                    try {
                        accessors.close.invoke(response);
                    } catch (Throwable ignored) {
                    }
                }
            }
        } catch (Throwable error) {
            Throwable cause = unwrap(error);
            warn("host transport failed method=" + method + " path=" + pathAndQuery
                    + " type=" + cause.getClass().getSimpleName());
            IOException io = cause instanceof IOException
                    ? (IOException) cause : new IOException("Host transport failed", cause);
            return SfClient.Response.create(0, "",
                    Collections.<String, java.util.List<String>>emptyMap(), io);
        } finally {
            HostHooks.exitInternal(previous);
        }
    }

    private HostHooks.SignedSnapshot awaitSnapshot() throws InterruptedException {
        HostHooks.SignedSnapshot snapshot = HostHooks.currentSnapshot();
        if (snapshot != null) {
            return snapshot;
        }
        // If we already captured a verified host API OkHttpClient (signing interceptor + persistent
        // CookieJar), return immediately so background wakes (especially cached processes with stale
        // snapshots) do not burn 2.5s per request waiting for foreground traffic.
        if (HostHooks.verifiedApiClient() != null) {
            return null;
        }
        long start = System.currentTimeMillis();
        long deadline = start + 8_000L;
        long unverifiedFallbackAfter = start + 2_500L;
        while (System.currentTimeMillis() < deadline) {
            snapshot = HostHooks.currentSnapshot();
            if (snapshot != null) {
                return snapshot;
            }
            if (HostHooks.verifiedApiClient() != null) {
                return null;
            }
            if (HostHooks.directApiClient() != null && System.currentTimeMillis() >= unverifiedFallbackAfter) {
                return null;
            }
            Thread.sleep(150L);
        }
        return HostHooks.currentSnapshot();
    }

    private Object createRequestBody(String json) throws ReflectiveOperationException {
        Object mediaType = invokeFactory(accessors.mediaType, null,
                new String[] {"parse", "get"}, "application/json; charset=UTF-8");
        if (mediaType == null && accessors.mediaTypeCompanion != null) {
            mediaType = invokeFactory(accessors.mediaType, accessors.mediaTypeCompanion,
                    new String[] {"parse", "get"}, "application/json; charset=UTF-8");
        }
        if (mediaType == null) {
            throw new NoSuchMethodException("No MediaType factory for String");
        }
        Object body = invokeCreate(accessors.requestBody, null, mediaType, json);
        if (body == null && accessors.requestBodyCompanion != null) {
            body = invokeCreate(accessors.requestBodyCompanion.getClass(), accessors.requestBodyCompanion,
                    mediaType, json);
        }
        if (body == null) {
            throw new NoSuchMethodException("No RequestBody.create overload for String and MediaType");
        }
        return body;
    }

    private static Object invokeFactory(Class<?> type, Object receiver, String[] names, String value)
            throws ReflectiveOperationException {
        Object target = receiver == null ? type : receiver.getClass();
        for (String name : names) {
            try {
                Method method = ((Class<?>) target).getMethod(name, String.class);
                return method.invoke(receiver, value);
            } catch (NoSuchMethodException ignored) {
            }
        }
        return null;
    }

    private static Object invokeCreate(Class<?> type, Object receiver, Object mediaType, String json)
            throws ReflectiveOperationException {
        for (Method method : type.getMethods()) {
            if (!"create".equals(method.getName())) {
                continue;
            }
            Class<?>[] parameters = method.getParameterTypes();
            if (parameters.length != 2) {
                continue;
            }
            try {
                if (parameters[0] == String.class && parameters[1].isInstance(mediaType)) {
                    return method.invoke(receiver, json, mediaType);
                }
                if (parameters[1] == String.class && parameters[0].isInstance(mediaType)) {
                    return method.invoke(receiver, mediaType, json);
                }
            } catch (IllegalArgumentException ignored) {
            }
        }
        return null;
    }

    private static Throwable unwrap(Throwable error) {
        Throwable current = error;
        while (current instanceof InvocationTargetException
                && ((InvocationTargetException) current).getTargetException() != null) {
            current = ((InvocationTargetException) current).getTargetException();
        }
        return current;
    }

    private void debug(String message) {
        if (logger != null) {
            logger.debug(message);
        }
    }

    private void warn(String message) {
        if (logger != null) {
            logger.warn(message);
        }
    }

    private static final class Accessors {
        final Constructor<?> builderConstructor;
        final Method url;
        final Method header;
        final Method method;
        final Method build;
        final Method requestHeader;
        final Method newCall;
        final Method execute;
        final Method code;
        final Method body;
        final Method string;
        final Method close;
        final Class<?> mediaType;
        final Class<?> requestBody;
        final Object mediaTypeCompanion;
        final Object requestBodyCompanion;

        Accessors(ClassLoader loader) throws ReflectiveOperationException {
            Class<?> request = Class.forName("okhttp3.Request", false, loader);
            Class<?> builder = Class.forName("okhttp3.Request$Builder", false, loader);
            Class<?> client = Class.forName("okhttp3.OkHttpClient", false, loader);
            Class<?> call = Class.forName("okhttp3.Call", false, loader);
            Class<?> response = Class.forName("okhttp3.Response", false, loader);
            Class<?> responseBody = Class.forName("okhttp3.ResponseBody", false, loader);
            mediaType = Class.forName("okhttp3.MediaType", false, loader);
            requestBody = Class.forName("okhttp3.RequestBody", false, loader);
            mediaTypeCompanion = companion(mediaType, loader, "okhttp3.MediaType$Companion");
            requestBodyCompanion = companion(requestBody, loader, "okhttp3.RequestBody$Companion");

            builderConstructor = builder.getDeclaredConstructor();
            builderConstructor.setAccessible(true);
            url = builder.getMethod("url", String.class);
            header = builder.getMethod("header", String.class, String.class);
            method = builder.getMethod("method", String.class, requestBody);
            build = builder.getMethod("build");
            requestHeader = request.getMethod("header", String.class);
            newCall = client.getMethod("newCall", request);
            execute = call.getMethod("execute");
            code = response.getMethod("code");
            body = response.getMethod("body");
            string = responseBody.getMethod("string");
            close = response.getMethod("close");
        }

        private static Object companion(Class<?> owner, ClassLoader loader, String name) {
            try {
                java.lang.reflect.Field field = owner.getField("Companion");
                return field.get(null);
            } catch (Throwable ignored) {
            }
            try {
                Class<?> type = Class.forName(name, false, loader);
                java.lang.reflect.Field field = type.getField("INSTANCE");
                return field.get(null);
            } catch (Throwable ignored) {
                return null;
            }
        }
    }
}
