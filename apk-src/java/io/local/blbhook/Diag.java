package io.local.blbhook;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.os.Bundle;
import android.util.Log;

import java.lang.annotation.Annotation;
import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.IdentityHashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexFile;
import io.github.libxposed.api.XposedModule;

final class Diag {
    private static final String TAG = "BLBHook";
    private static final String[] PREF_INTEREST = {
            "cookie", "token", "session", "sign", "welfare", "device", "security",
            "login", "uid", "user", "account"
    };
    private static final String[] CLASS_MARKERS = {
            "sign", "Sign", "checkin", "CheckIn", "welfare", "Welfare", "sfsecurity",
            "SfSecurity", "Security", "Interceptor", "ApiService", "ApiManager",
            "HttpHelper", "HttpService", "Retrofit", "NetworkManager", "LoginManager",
            "UserManager", "AccountManager", "CookieJar"
    };
    private static final String[] SF_MARKERS = {
            "Http", "Api", "Net", "Request", "Account", "Login", "User", "Mine",
            "Welfare", "Task", "Sign", "Security", "Cookie", "Interceptor",
            "ApiManager", "RetrofitHelper", "ApiHelper", "ApiService"
    };
    private static final String[] API_DUMP_TARGETS = {
            "com.sf.api.SignApi",
            "com.sf.api.WelfareApi",
            "com.sf.api.AccountApi",
            "com.sf.api.CommonApi",
            "com.logger.SFApiLoggingInterceptor"
    };
    private static final List<Object> CLIENTS = new ArrayList<>();
    private static final String[] SF_NETWORK_MARKERS = {
            "Net", "Http", "Request", "Security", "Cookie", "Interceptor", "ApiManager",
            "RetrofitHelper", "ApiHelper", "ApiService"
    };
    private static final String[] RESOLVE_TARGETS = {
            "okhttp3.OkHttpClient",
            "okhttp3.Request$Builder",
            "okhttp3.OkHttpClient$Builder",
            "retrofit2.Retrofit",
            "io.flutter.embedding.engine.FlutterJNI",
            "io.flutter.plugin.common.StandardMethodCodec",
            "com.sf.ui.launcher.SplashSecondActivity",
            "com.secneo.apkwrapper.ApplicationWrapper"
    };

    private final XposedModule module;
    private final AtomicBoolean coreHooked = new AtomicBoolean(false);
    private final AtomicBoolean runtimeStarted = new AtomicBoolean(false);
    private final AtomicBoolean apiDumpStarted = new AtomicBoolean(false);
    private final Set<String> prefFiles = ConcurrentHashMap.newKeySet();
    private final Set<String> prefKeys = ConcurrentHashMap.newKeySet();
    private final Set<String> pigeonChannels = ConcurrentHashMap.newKeySet();
    private final Map<String, HeaderStats> headerStats = new ConcurrentHashMap<>();
    private final LinkedHashMap<Integer, String> replyChannels = new LinkedHashMap<>();
    private final List<ClassLoader> loaders = new ArrayList<>();
    private final IdentityHashMap<ClassLoader, Boolean> loaderSet = new IdentityHashMap<>();

    private volatile Application application;
    private volatile String lastActivityEvent;
    private volatile boolean okHttpInstalled;
    private volatile boolean okHttpUnavailableLogged;
    private volatile boolean newCallInstalled;
    private volatile boolean clientBuildInstalled;
    private volatile boolean bridgeInstalled;
    private volatile boolean callServerInstalled;
    private volatile boolean flutterInstalled;
    private volatile boolean flutterUnavailableLogged;
    private volatile boolean flutterMethodsLogged;

    Diag(XposedModule module) {
        this.module = module;
    }

    void installCoreHooks() {
        if (!coreHooked.compareAndSet(false, true)) {
            return;
        }
        installPrefsHooks();
        installActivityHooks();
    }

    void onPackageReady(ClassLoader loader) {
        try {
            rememberLoader(loader);
        } catch (Throwable t) {
            safeError("[DEX] failed to save PackageReadyParam loader", t);
        }
    }

    void onApplicationAttach(Application app) {
        try {
            application = app;
            rememberLoader(app.getClassLoader());
            Context base = app.getBaseContext();
            if (base != null) {
                rememberLoader(base.getClassLoader());
            }
        } catch (Throwable t) {
            safeError("[INIT] failed to collect Application loaders", t);
        }
        installOkHttp("Application.attach");
        installFlutter("Application.attach");
    }

    private void installPrefsHooks() {
        try {
            Class<?> contextImpl = Class.forName("android.app.ContextImpl");
            Method getSharedPreferences = contextImpl.getDeclaredMethod(
                    "getSharedPreferences", String.class, int.class);
            module.hook(getSharedPreferences).setId("blbhook-diag-prefs-file").intercept(chain -> {
                try {
                    Object arg = chain.getArg(0);
                    String name = String.valueOf(arg);
                    if (prefFiles.add(name)) {
                        safeInfo("[PREF-FILE] " + name);
                    }
                } catch (Throwable t) {
                    safeError("[PREF-FILE] observer failed", t);
                }
                return chain.proceed();
            });
            safeInfo("[INIT] hooked ContextImpl.getSharedPreferences");
        } catch (Throwable t) {
            safeError("[INIT] failed to hook ContextImpl.getSharedPreferences", t);
        }

        try {
            Class<?> editor = Class.forName("android.app.SharedPreferencesImpl$EditorImpl");
            hookPrefPut(editor, "putString", String.class);
            hookPrefPut(editor, "putInt", int.class);
            hookPrefPut(editor, "putLong", long.class);
            hookPrefPut(editor, "putBoolean", boolean.class);
            hookPrefPut(editor, "putStringSet", Set.class);
            safeInfo("[INIT] hooked SharedPreferencesImpl.EditorImpl put methods");
        } catch (Throwable t) {
            safeError("[INIT] failed to hook SharedPreferencesImpl.EditorImpl", t);
        }
    }

    private void hookPrefPut(Class<?> editor, String name, Class<?> valueType) {
        try {
            Method method = editor.getDeclaredMethod(name, String.class, valueType);
            module.hook(method).setId("blbhook-diag-pref-" + name).intercept(chain -> {
                try {
                    Object keyArg = chain.getArg(0);
                    String key = String.valueOf(keyArg);
                    if (prefKeys.add(key)) {
                        Object value = chain.getArg(1);
                        safeInfo(prefPrefix(key) + " key=" + key + " type=" + name
                                + " value=" + prefValue(key, value));
                    }
                } catch (Throwable t) {
                    safeError("[PREF] observer failed for " + name, t);
                }
                return chain.proceed();
            });
        } catch (Throwable t) {
            safeError("[INIT] failed to hook EditorImpl." + name, t);
        }
    }

    private static String prefPrefix(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        for (String marker : PREF_INTEREST) {
            if (normalized.contains(marker)) {
                return "[PREF*]";
            }
        }
        return "[PREF]";
    }

    private static String prefValue(String key, Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Set) {
            StringBuilder out = new StringBuilder("{");
            int index = 0;
            for (Object item : (Set<?>) value) {
                if (index > 0) {
                    out.append(',');
                }
                if (index++ == 16) {
                    out.append("…");
                    break;
                }
                out.append(Mask.forKey(key, item == null ? null : String.valueOf(item)));
            }
            return out.append('}').toString();
        }
        if (value instanceof String) {
            return Mask.forKey(key, (String) value);
        }
        return String.valueOf(value);
    }

    private void installActivityHooks() {
        try {
            Method onCreate = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
            module.hook(onCreate).setId("blbhook-diag-activity-create").intercept(chain -> {
                Object result = chain.proceed();
                observeActivity("onCreate", chain.getThisObject());
                return result;
            });
            Method onResume = Activity.class.getDeclaredMethod("onResume");
            module.hook(onResume).setId("blbhook-diag-activity-resume").intercept(chain -> {
                Object result = chain.proceed();
                observeActivity("onResume", chain.getThisObject());
                startRuntimeDiscovery();
                return result;
            });
            safeInfo("[INIT] hooked Activity.onCreate/onResume");
        } catch (Throwable t) {
            safeError("[INIT] failed to hook Activity lifecycle", t);
        }
    }

    private void observeActivity(String event, Object self) {
        try {
            if (self == null) {
                return;
            }
            String name = self.getClass().getName();
            String current = event + ":" + name;
            if (!current.equals(lastActivityEvent)) {
                lastActivityEvent = current;
                safeInfo("[ACT] " + event + " " + name);
            }
            if ("onResume".equals(event) && "com.sf.ui.main.MainActivity".equals(name)) {
                startApiDump();
            }
        } catch (Throwable t) {
            safeError("[ACT] observer failed", t);
        }
    }

    private void startRuntimeDiscovery() {
        if (!runtimeStarted.compareAndSet(false, true)) {
            return;
        }
        installOkHttp("first Activity.onResume");
        installFlutter("first Activity.onResume");
        try {
            Thread thread = new Thread(this::dumpDexMapSafely, "BLBHook-DexMap");
            thread.start();
        } catch (Throwable t) {
            safeError("[DEX] failed to start dex inventory", t);
        }
    }

    private void startApiDump() {
        if (!apiDumpStarted.compareAndSet(false, true)) {
            return;
        }
        try {
            Thread thread = new Thread(this::dumpApiSignaturesSafely, "BLBHook-ApiMap");
            thread.start();
        } catch (Throwable t) {
            safeError("[API] failed to start reflection inventory", t);
        }
    }

    private void dumpApiSignaturesSafely() {
        Set<String> dumped = new LinkedHashSet<>();
        for (String target : API_DUMP_TARGETS) {
            try {
                Class<?> type = resolveHostClass(target);
                if (type == null) {
                    safeInfo("[API] class=" + target + " resolved=false");
                    continue;
                }
                dumpApiType(type, dumped);
                if ("com.sf.api.SignApi".equals(target) || "com.sf.api.WelfareApi".equals(target)) {
                    Class<?> parent = type.getSuperclass();
                    while (parent != null && parent != Object.class) {
                        dumpApiType(parent, dumped);
                        parent = parent.getSuperclass();
                    }
                }
            } catch (Throwable t) {
                safeError("[API] reflection failed for " + target, t);
            }
        }
        safeInfo("[API] reflection inventory complete");
    }

    private void dumpApiType(Class<?> type, Set<String> dumped) {
        if (!dumped.add(type.getName())) {
            return;
        }
        try {
            safeInfo("[API-CLASS] " + type.getName() + " superclass="
                    + (type.getSuperclass() == null ? "null" : type.getSuperclass().getName()));
            dumpAnnotations("class=" + type.getName(), type.getDeclaredAnnotations());
            for (Constructor<?> constructor : type.getDeclaredConstructors()) {
                safeInfo("[API-CTOR] class=" + type.getName() + " params="
                        + typeNames(constructor.getParameterTypes()));
                dumpAnnotations("ctor=" + type.getName() + typeNames(constructor.getParameterTypes()),
                        constructor.getDeclaredAnnotations());
            }
            for (Field field : type.getDeclaredFields()) {
                safeInfo("[API-FIELD] class=" + type.getName() + " " + field.getName()
                        + ": " + field.getType().getTypeName());
            }
            for (Method method : type.getDeclaredMethods()) {
                safeInfo("[API-METHOD] class=" + type.getName() + " " + method.getName()
                        + " params=" + typeNames(method.getParameterTypes())
                        + " return=" + method.getReturnType().getTypeName());
                dumpAnnotations("method=" + type.getName() + "." + method.getName()
                        + typeNames(method.getParameterTypes()), method.getDeclaredAnnotations());
            }
        } catch (Throwable t) {
            safeError("[API] member reflection failed for " + type.getName(), t);
        }
    }

    private static String typeNames(Class<?>[] types) {
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                out.append(", ");
            }
            out.append(types[i].getTypeName());
        }
        return out.append(')').toString();
    }

    private void dumpAnnotations(String target, Annotation[] annotations) {
        for (Annotation annotation : annotations) {
            try {
                Class<? extends Annotation> annotationType = annotation.annotationType();
                StringBuilder out = new StringBuilder("[API-ANNOTATION] ").append(target)
                        .append(" @").append(annotationType.getName());
                for (Method attribute : annotationType.getDeclaredMethods()) {
                    if (attribute.getParameterTypes().length != 0) {
                        continue;
                    }
                    try {
                        attribute.setAccessible(true);
                        out.append(' ').append(attribute.getName()).append('=')
                                .append(annotationValue(attribute.invoke(annotation)));
                    } catch (Throwable t) {
                        out.append(' ').append(attribute.getName()).append("=<")
                                .append(t.getClass().getSimpleName()).append('>');
                    }
                }
                safeInfo(out.toString());
            } catch (Throwable t) {
                safeError("[API] annotation reflection failed for " + target, t);
            }
        }
    }

    private static String annotationValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value.getClass().isArray()) {
            StringBuilder out = new StringBuilder("[");
            int length = Array.getLength(value);
            for (int i = 0; i < length; i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(annotationValue(Array.get(value, i)));
            }
            return out.append(']').toString();
        }
        if (value instanceof Class) {
            return ((Class<?>) value).getName();
        }
        String result = String.valueOf(value);
        return result.length() > 2000 ? result.substring(0, 2000) + "…" : result;
    }

    private synchronized void rememberLoader(ClassLoader loader) {
        if (loader != null && !loaderSet.containsKey(loader)) {
            loaderSet.put(loader, Boolean.TRUE);
            loaders.add(loader);
        }
    }

    private synchronized List<ClassLoader> loaderSnapshot() {
        return new ArrayList<>(loaders);
    }

    private static String loaderName(ClassLoader loader) {
        return loader.getClass().getName() + "@" + Integer.toHexString(System.identityHashCode(loader));
    }

    private Class<?> resolveHostClass(String name) {
        for (ClassLoader loader : loaderSnapshot()) {
            try {
                return Class.forName(name, false, loader);
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    private void dumpDexMapSafely() {
        try {
            List<ClassLoader> snapshot = loaderSnapshot();
            DexInventory inventory = new DexInventory();
            IdentityHashMap<DexFile, Boolean> seenDex = new IdentityHashMap<>();
            for (ClassLoader loader : snapshot) {
                safeInfo("[DEX] loader=" + loaderName(loader) + " parents=" + parentChain(loader));
                if (loader instanceof BaseDexClassLoader) {
                    inspectDexLoader(loader, inventory, seenDex);
                } else {
                    safeInfo("[DEX] loader=" + loaderName(loader) + " is not BaseDexClassLoader");
                }
            }
            inventory.logAll();
            for (ClassLoader loader : snapshot) {
                for (String target : RESOLVE_TARGETS) {
                    try {
                        Class.forName(target, false, loader);
                        safeInfo("[DEX-RESOLVE] loader=" + loaderName(loader)
                                + " class=" + target + " resolved=true");
                    } catch (Throwable t) {
                        safeInfo("[DEX-RESOLVE] loader=" + loaderName(loader)
                                + " class=" + target + " resolved=false error=" + t);
                    }
                }
            }
            safeInfo("[DEX] inventory complete");
        } catch (Throwable t) {
            safeError("[DEX] inventory failed", t);
        }
    }

    private static String parentChain(ClassLoader loader) {
        StringBuilder out = new StringBuilder();
        ClassLoader current = loader.getParent();
        while (current != null) {
            if (out.length() > 0) {
                out.append(" <- ");
            }
            out.append(loaderName(current));
            current = current.getParent();
        }
        return out.length() == 0 ? "<boot>" : out.toString();
    }

    private void inspectDexLoader(ClassLoader loader, DexInventory inventory,
                                  IdentityHashMap<DexFile, Boolean> seenDex) {
        try {
            Field pathListField = BaseDexClassLoader.class.getDeclaredField("pathList");
            pathListField.setAccessible(true);
            Object pathList = pathListField.get(loader);
            if (pathList == null) {
                safeInfo("[DEX] loader=" + loaderName(loader) + " pathList=null");
                return;
            }
            Field elementsField = pathList.getClass().getDeclaredField("dexElements");
            elementsField.setAccessible(true);
            Object elements = elementsField.get(pathList);
            if (!(elements instanceof Object[])) {
                safeInfo("[DEX] loader=" + loaderName(loader) + " dexElements=" + elements);
                return;
            }
            Object[] array = (Object[]) elements;
            safeInfo("[DEX] loader=" + loaderName(loader) + " dexElements=" + array.length);
            for (int i = 0; i < array.length; i++) {
                Object element = array[i];
                if (element == null) {
                    safeInfo("[DEX] loader=" + loaderName(loader) + " element[" + i + "]=null");
                    continue;
                }
                try {
                    Field dexFileField = element.getClass().getDeclaredField("dexFile");
                    dexFileField.setAccessible(true);
                    Object value = dexFileField.get(element);
                    if (!(value instanceof DexFile)) {
                        safeInfo("[DEX] loader=" + loaderName(loader) + " element[" + i
                                + "] dexFile=" + value);
                        continue;
                    }
                    DexFile dexFile = (DexFile) value;
                    if (seenDex.containsKey(dexFile)) {
                        safeInfo("[DEX] loader=" + loaderName(loader) + " element[" + i
                                + "] duplicate dexFile=" + dexFile.getName());
                        continue;
                    }
                    seenDex.put(dexFile, Boolean.TRUE);
                    enumerateDex(loader, i, dexFile, inventory);
                } catch (Throwable t) {
                    safeError("[DEX] loader=" + loaderName(loader) + " element[" + i
                            + "] reflection failed", t);
                }
            }
        } catch (Throwable t) {
            safeError("[DEX] loader=" + loaderName(loader) + " pathList reflection failed", t);
        }
    }

    private void enumerateDex(ClassLoader loader, int index, DexFile dexFile,
                              DexInventory inventory) {
        int count = 0;
        try {
            String name = dexFile.getName();
            Enumeration<String> entries = dexFile.entries();
            while (entries.hasMoreElements()) {
                String entry = entries.nextElement();
                count++;
                inventory.add(entry);
            }
            safeInfo("[DEX] loader=" + loaderName(loader) + " element[" + index
                    + "] dexFile=" + name + " entries=" + count);
        } catch (Throwable t) {
            safeError("[DEX] loader=" + loaderName(loader) + " element[" + index
                    + "] dexFile=" + safeDexName(dexFile) + " entries=" + count
                    + " enumeration failed", t);
        }
    }

    private static String safeDexName(DexFile dexFile) {
        try {
            return String.valueOf(dexFile.getName());
        } catch (Throwable t) {
            return "<getName failed: " + t + ">";
        }
    }

    private final class DexInventory {
        private final Set<String> matches = new LinkedHashSet<>();
        private final Set<String> secneo = new LinkedHashSet<>();
        private final Set<String> sf = new LinkedHashSet<>();
        private final Set<String> network = new LinkedHashSet<>();
        private final Set<String> api = new LinkedHashSet<>();

        void add(String name) {
            if (name == null) {
                return;
            }
            int dot = name.lastIndexOf('.');
            String simpleName = dot < 0 ? name : name.substring(dot + 1);
            if (matches.size() < 400 && containsAny(simpleName, CLASS_MARKERS)) {
                matches.add(name);
            }
            if (secneo.size() < 60 && name.startsWith("com.secneo.")) {
                secneo.add(name);
            }
            if (sf.size() < 400 && name.startsWith("com.sf.") && containsAny(name, SF_MARKERS)) {
                sf.add(name);
            }
            if (network.size() < 400 && name.startsWith("com.sf.")
                    && containsAny(name, SF_NETWORK_MARKERS)) {
                network.add(name);
            }
            if (name.startsWith("com.sf.api.")) {
                api.add(name);
            }
        }

        void logAll() {
            safeInfo("[DEX] match counts classes=" + matches.size() + " secneo=" + secneo.size()
                    + " sf=" + sf.size() + " network=" + network.size() + " api=" + api.size());
            logNames("[DEX-CLASS]", matches);
            logNames("[DEX-SECNEO]", secneo);
            logNames("[DEX-SF]", sf);
            logNames("[DEX-SF-NET]", network);
            logNames("[DEX-SF-API]", api);
        }

        private void logNames(String prefix, Set<String> names) {
            for (String name : names) {
                safeInfo(prefix + " " + name);
            }
        }
    }

    private static boolean containsAny(String value, String[] markers) {
        for (String marker : markers) {
            if (value.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private synchronized void installOkHttp(String stage) {
        installRequestBuild(stage);
        installNewCall(stage);
        installClientBuild(stage);
        installInterceptor(stage, true);
        installInterceptor(stage, false);
    }

    private void installRequestBuild(String stage) {
        if (okHttpInstalled) {
            return;
        }
        Class<?> builder = resolveHostClass("okhttp3.Request$Builder");
        if (builder == null) {
            if (!okHttpUnavailableLogged) {
                okHttpUnavailableLogged = true;
                safeInfo("[HTTP] okhttp3.Request$Builder is not resolvable at " + stage);
            }
            return;
        }
        try {
            Method build = builder.getDeclaredMethod("build");
            OkHttpAccessors accessors = new OkHttpAccessors(build.getReturnType());
            module.hook(build).setId("blbhook-diag-okhttp-build").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    observeRequest(result, accessors, "BUILD");
                } catch (Throwable t) {
                    safeError("[HTTP] Request.Builder observer failed", t);
                }
                return result;
            });
            okHttpInstalled = true;
            safeInfo("[INIT] hooked okhttp3.Request.Builder.build at " + stage);
        } catch (Throwable t) {
            safeError("[INIT] failed to hook okhttp3.Request.Builder.build at " + stage, t);
        }
    }

    private void installNewCall(String stage) {
        if (newCallInstalled) {
            return;
        }
        try {
            Class<?> clientType = resolveHostClass("okhttp3.OkHttpClient");
            Class<?> requestType = resolveHostClass("okhttp3.Request");
            if (clientType == null || requestType == null) {
                safeInfo("[HTTP] OkHttpClient.newCall classes unresolved at " + stage);
                return;
            }
            Method newCall = clientType.getDeclaredMethod("newCall", requestType);
            OkHttpAccessors accessors = new OkHttpAccessors(requestType);
            module.hook(newCall).setId("blbhook-diag-okhttp-newcall").intercept(chain -> {
                try {
                    Object request = chain.getArg(0);
                    observeRequest(request, accessors, "NEWCALL");
                    Object url = accessors.url.invoke(request);
                    if ("api.sfacg.com".equals(hostOf(String.valueOf(url)))) {
                        Object client = chain.getThisObject();
                        safeInfo("[HTTP-CLIENT] api.sfacg.com client=" + identity(client)
                                + " slot=" + clientSlot(client));
                    }
                } catch (Throwable t) {
                    safeError("[HTTP] OkHttpClient.newCall observer failed", t);
                }
                return chain.proceed();
            });
            newCallInstalled = true;
            safeInfo("[INIT] hooked okhttp3.OkHttpClient.newCall at " + stage);
        } catch (Throwable t) {
            safeError("[INIT] failed to hook OkHttpClient.newCall at " + stage, t);
        }
    }

    private void installClientBuild(String stage) {
        if (clientBuildInstalled) {
            return;
        }
        try {
            Class<?> builder = resolveHostClass("okhttp3.OkHttpClient$Builder");
            if (builder == null) {
                safeInfo("[HTTP] OkHttpClient.Builder unresolved at " + stage);
                return;
            }
            Method build = builder.getDeclaredMethod("build");
            ClientAccessors accessors = new ClientAccessors(build.getReturnType());
            module.hook(build).setId("blbhook-diag-okhttp-client-build").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    observeClient(result, accessors);
                } catch (Throwable t) {
                    safeError("[HTTP] client inventory observer failed", t);
                }
                return result;
            });
            clientBuildInstalled = true;
            safeInfo("[INIT] hooked okhttp3.OkHttpClient.Builder.build at " + stage);
        } catch (Throwable t) {
            safeError("[INIT] failed to hook OkHttpClient.Builder.build at " + stage, t);
        }
    }

    private void installInterceptor(String stage, boolean bridge) {
        if (bridge ? bridgeInstalled : callServerInstalled) {
            return;
        }
        String className = bridge ? "okhttp3.internal.http.BridgeInterceptor"
                : "okhttp3.internal.http.CallServerInterceptor";
        String point = bridge ? "BRIDGE" : "WIRE";
        try {
            Class<?> interceptor = resolveHostClass(className);
            Class<?> chainType = resolveHostClass("okhttp3.Interceptor$Chain");
            if (interceptor == null || chainType == null) {
                safeInfo("[HTTP] " + className + " unresolved at " + stage);
                return;
            }
            Method intercept = interceptor.getDeclaredMethod("intercept", chainType);
            Method requestMethod = chainType.getDeclaredMethod("request");
            OkHttpAccessors accessors = new OkHttpAccessors(requestMethod.getReturnType());
            module.hook(intercept).setId("blbhook-diag-okhttp-" + point.toLowerCase(Locale.ROOT))
                    .intercept(chain -> {
                        try {
                            Object request = requestMethod.invoke(chain.getArg(0));
                            observeRequest(request, accessors, point);
                        } catch (Throwable t) {
                            safeError("[HTTP] " + point + " observer failed", t);
                        }
                        return chain.proceed();
                    });
            if (bridge) {
                bridgeInstalled = true;
            } else {
                callServerInstalled = true;
            }
            safeInfo("[INIT] hooked " + className + ".intercept at " + stage);
        } catch (Throwable t) {
            safeError("[INIT] failed to hook " + className + ".intercept at " + stage, t);
        }
    }

    private void observeRequest(Object request, OkHttpAccessors accessors, String point) throws Exception {
        Object url = accessors.url.invoke(request);
        Object method = accessors.method.invoke(request);
        safeInfo("[HTTP] " + method + " " + Mask.url(String.valueOf(url)) + " point=" + point);
        Object headers = accessors.headers.invoke(request);
        if (headers == null) {
            safeInfo("[HTTP-H] point=" + point + " headers=null");
            return;
        }
        int size = (Integer) accessors.headerSize.invoke(headers);
        for (int i = 0; i < size; i++) {
            String name = String.valueOf(accessors.headerName.invoke(headers, i));
            String value = String.valueOf(accessors.headerValue.invoke(headers, i));
            String masked = Mask.header(name, value);
            HeaderStats stats = headerStats.computeIfAbsent(name.toLowerCase(Locale.ROOT),
                    ignored -> new HeaderStats());
            String stability = stats.record(name, value, masked);
            safeInfo("[HTTP-H] point=" + point + " " + name + ": " + masked + " | " + stability);
        }
    }

    private void observeClient(Object client, ClientAccessors accessors) throws Exception {
        int slot;
        synchronized (CLIENTS) {
            if (CLIENTS.size() == 16) {
                CLIENTS.remove(0);
            }
            CLIENTS.add(client);
            slot = clientSlot(client);
        }
        Object callFactory = accessors.callFactory == null ? null : accessors.callFactory.invoke(client);
        String callFactoryName = accessors.callFactory == null
                ? identity(client) + " (Call.Factory; callFactory() unavailable)"
                : identity(callFactory);
        safeInfo("[HTTP-CLIENT-BUILD] client=" + identity(client) + " slot=" + slot
                + " interceptors=" + classNames(accessors.interceptors.invoke(client))
                + " networkInterceptors=" + classNames(accessors.networkInterceptors.invoke(client))
                + " cookieJar=" + identity(accessors.cookieJar.invoke(client))
                + " callFactory=" + callFactoryName);
    }

    private static int clientSlot(Object client) {
        synchronized (CLIENTS) {
            for (int i = 0; i < CLIENTS.size(); i++) {
                if (CLIENTS.get(i) == client) {
                    return i;
                }
            }
            return -1;
        }
    }

    private static String classNames(Object value) {
        if (!(value instanceof Iterable)) {
            return String.valueOf(value);
        }
        StringBuilder out = new StringBuilder("[");
        int index = 0;
        for (Object item : (Iterable<?>) value) {
            if (index++ > 0) {
                out.append(", ");
            }
            out.append(item == null ? "null" : item.getClass().getName());
        }
        return out.append(']').toString();
    }

    private static String identity(Object value) {
        return value == null ? "null" : value.getClass().getName() + "@"
                + Integer.toHexString(System.identityHashCode(value));
    }

    private static String hostOf(String url) {
        try {
            return java.net.URI.create(url).getHost();
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static final class OkHttpAccessors {
        final Method url;
        final Method method;
        final Method headers;
        final Method headerSize;
        final Method headerName;
        final Method headerValue;

        OkHttpAccessors(Class<?> request) throws NoSuchMethodException {
            url = accessibleNoArg(request, "url");
            method = accessibleNoArg(request, "method");
            headers = accessibleNoArg(request, "headers");
            Class<?> headersType = headers.getReturnType();
            headerSize = headersType.getMethod("size");
            headerName = headersType.getMethod("name", int.class);
            headerValue = headersType.getMethod("value", int.class);
        }
    }

    private static final class ClientAccessors {
        final Method interceptors;
        final Method networkInterceptors;
        final Method cookieJar;
        final Method callFactory;

        ClientAccessors(Class<?> client) throws NoSuchMethodException {
            interceptors = client.getMethod("interceptors");
            networkInterceptors = client.getMethod("networkInterceptors");
            cookieJar = client.getMethod("cookieJar");
            Method callFactoryMethod = null;
            try {
                callFactoryMethod = accessibleNoArg(client, "callFactory");
            } catch (NoSuchMethodException ignored) {
            }
            callFactory = callFactoryMethod;
        }
    }

    private static Method accessibleNoArg(Class<?> type, String name) throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name);
        method.setAccessible(true);
        return method;
    }

    private static final class HeaderStats {
        private String name;
        private String first;
        private String firstRaw;
        private long identical;
        private long different;

        synchronized String record(String currentName, String raw, String masked) {
            if (first == null) {
                name = currentName;
                first = masked;
                firstRaw = raw;
            }
            if (firstRaw.equals(raw)) {
                identical++;
            } else {
                different++;
            }
            return "firstName=" + name + " first=" + first + " identical=" + identical
                    + " different=" + different;
        }
    }

    private synchronized void installFlutter(String stage) {
        if (flutterInstalled) {
            return;
        }
        Class<?> flutterJni = resolveHostClass("io.flutter.embedding.engine.FlutterJNI");
        if (flutterJni == null) {
            if (!flutterUnavailableLogged) {
                flutterUnavailableLogged = true;
                safeInfo("[FLUTTER] io.flutter.embedding.engine.FlutterJNI is not resolvable at " + stage);
            }
            return;
        }
        try {
            FlutterCodec codec = new FlutterCodec();
            int installed = 0;
            boolean logMethods = !flutterMethodsLogged;
            flutterMethodsLogged = true;
            for (Method method : flutterJni.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                String methodName = method.getName();
                if (logMethods) {
                    safeInfo("[FLUTTER-METHOD] " + methodName + " " + java.util.Arrays.toString(parameters));
                }
                if ("handlePlatformMessage".equals(methodName)
                        && (parameters.length == 3 || parameters.length == 4)
                        && parameters[0] == String.class
                        && parameters[1] == ByteBuffer.class
                        && parameters[2] == int.class
                        && (parameters.length == 3
                        || parameters[3] == int.class || parameters[3] == long.class)) {
                    module.hook(method).setId("blbhook-diag-flutter-message-" + parameters.length).intercept(chain -> {
                        try {
                            observeFlutterMessage((String) chain.getArg(0),
                                    (ByteBuffer) chain.getArg(1), (Integer) chain.getArg(2), codec);
                        } catch (Throwable t) {
                            safeError("[FLUTTER] message observer failed", t);
                        }
                        return chain.proceed();
                    });
                    installed++;
                }
                boolean responseMethod = "invokePlatformChannelResponseCallback".equals(methodName)
                        || "invokePlatformMessageResponseCallback".equals(methodName);
                if (responseMethod
                        && (parameters.length == 2 || parameters.length == 3)
                        && parameters[0] == int.class
                        && parameters[1] == ByteBuffer.class
                        && (parameters.length == 2
                        || parameters[2] == boolean.class || parameters[2] == int.class)) {
                    module.hook(method).setId("blbhook-diag-flutter-reply-" + methodName + "-" + parameters.length)
                            .intercept(chain -> {
                                try {
                                    observeFlutterReply((Integer) chain.getArg(0),
                                            (ByteBuffer) chain.getArg(1), codec);
                                } catch (Throwable t) {
                                    safeError("[FLUTTER] reply observer failed", t);
                                }
                                return chain.proceed();
                            });
                    installed++;
                }
            }
            if (installed == 0) {
                safeInfo("[FLUTTER] no matching FlutterJNI channel methods at " + stage);
                return;
            }
            flutterInstalled = true;
            safeInfo("[INIT] hooked FlutterJNI channel methods=" + installed + " at " + stage
                    + " codec=" + codec.available);
        } catch (Throwable t) {
            safeError("[INIT] failed to hook FlutterJNI at " + stage, t);
        }
    }

    private final class FlutterCodec {
        final boolean available;
        final Object codec;
        final Method decodeMethodCall;
        final Method decodeEnvelope;
        final Field methodField;
        final Field argumentsField;

        FlutterCodec() {
            Object codecValue = null;
            Method decodeCallValue = null;
            Method decodeEnvelopeValue = null;
            Field methodValue = null;
            Field argumentsValue = null;
            boolean ready = false;
            try {
                Class<?> codecClass = resolveHostClass("io.flutter.plugin.common.StandardMethodCodec");
                if (codecClass == null) {
                    throw new ClassNotFoundException("io.flutter.plugin.common.StandardMethodCodec");
                }
                Field instance = codecClass.getDeclaredField("INSTANCE");
                instance.setAccessible(true);
                codecValue = instance.get(null);
                decodeCallValue = codecClass.getMethod("decodeMethodCall", ByteBuffer.class);
                decodeEnvelopeValue = codecClass.getMethod("decodeEnvelope", ByteBuffer.class);
                Class<?> methodCall = resolveHostClass("io.flutter.plugin.common.MethodCall");
                if (methodCall == null) {
                    throw new ClassNotFoundException("io.flutter.plugin.common.MethodCall");
                }
                methodValue = methodCall.getDeclaredField("method");
                argumentsValue = methodCall.getDeclaredField("arguments");
                methodValue.setAccessible(true);
                argumentsValue.setAccessible(true);
                ready = codecValue != null;
            } catch (Throwable t) {
                safeInfo("[FLUTTER] StandardMethodCodec unavailable: " + t);
            }
            available = ready;
            codec = codecValue;
            decodeMethodCall = decodeCallValue;
            decodeEnvelope = decodeEnvelopeValue;
            methodField = methodValue;
            argumentsField = argumentsValue;
        }
    }

    private void observeFlutterMessage(String channel, ByteBuffer message, int replyId,
                                       FlutterCodec codec) {
        int bytes = remaining(message);
        rememberReply(replyId, channel);
        if (channel != null && channel.startsWith("dev.flutter.pigeon.")) {
            if (pigeonChannels.add(channel)) {
                safeInfo("[FLUTTER] channel=" + channel + " bytes=" + bytes);
            }
            return;
        }
        if (!codec.available) {
            safeInfo("[FLUTTER] channel=" + channel + " bytes=" + bytes + " decode-unavailable");
            return;
        }
        try {
            ByteBuffer copy = message == null ? null : message.duplicate();
            Object call = codec.decodeMethodCall.invoke(codec.codec, copy);
            Object method = codec.methodField.get(call);
            Object arguments = codec.argumentsField.get(call);
            safeInfo("[FLUTTER] channel=" + channel + " method=" + method
                    + " args=" + summarize(null, arguments, 0));
        } catch (Throwable t) {
            safeInfo("[FLUTTER] channel=" + channel + " bytes=" + bytes
                    + " decode-failed=" + t.getClass().getSimpleName());
        }
    }

    private void observeFlutterReply(int replyId, ByteBuffer encodedResult, FlutterCodec codec) {
        String channel;
        synchronized (replyChannels) {
            channel = replyChannels.remove(replyId);
        }
        String shownChannel = channel == null ? "<unknown>" : channel;
        int bytes = remaining(encodedResult);
        if (shownChannel.startsWith("dev.flutter.pigeon.")) {
            if (pigeonChannels.add(shownChannel)) {
                safeInfo("[FLUTTER-REPLY] channel=" + shownChannel + " bytes=" + bytes);
            }
            return;
        }
        if (encodedResult == null) {
            safeInfo("[FLUTTER-REPLY] channel=" + shownChannel + " result=<empty>");
            return;
        }
        if (!codec.available) {
            safeInfo("[FLUTTER-REPLY] channel=" + shownChannel + " bytes=" + bytes
                    + " decode-unavailable");
            return;
        }
        try {
            ByteBuffer copy = encodedResult.duplicate();
            Object result = codec.decodeEnvelope.invoke(codec.codec, copy);
            safeInfo("[FLUTTER-REPLY] channel=" + shownChannel + " result="
                    + summarize(null, result, 0));
        } catch (Throwable t) {
            safeInfo("[FLUTTER-REPLY] channel=" + shownChannel + " bytes=" + bytes
                    + " decode-failed=" + t.getClass().getSimpleName());
        }
    }

    private void rememberReply(int replyId, String channel) {
        synchronized (replyChannels) {
            replyChannels.remove(replyId);
            replyChannels.put(replyId, channel == null ? "<unknown>" : channel);
            while (replyChannels.size() > 64) {
                Iterator<Integer> iterator = replyChannels.keySet().iterator();
                iterator.next();
                iterator.remove();
            }
        }
    }

    private static int remaining(ByteBuffer buffer) {
        return buffer == null ? 0 : buffer.remaining();
    }

    private static String summarize(String key, Object value, int depth) {
        String result;
        if (value == null) {
            result = "null";
        } else if (value instanceof String) {
            result = Mask.forKey(key, (String) value);
        } else if (value instanceof Number || value instanceof Boolean || value instanceof Character) {
            result = String.valueOf(value);
        } else if (value instanceof ByteBuffer) {
            result = "ByteBuffer(remaining=" + ((ByteBuffer) value).remaining() + ")";
        } else if (value instanceof byte[]) {
            result = "byte[" + ((byte[]) value).length + "]";
        } else if (value instanceof Map && depth < 3) {
            StringBuilder out = new StringBuilder("{");
            int index = 0;
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                if (index > 0) {
                    out.append(", ");
                }
                if (index++ == 24) {
                    out.append("…");
                    break;
                }
                String entryKey = String.valueOf(entry.getKey());
                out.append(entryKey).append('=')
                        .append(summarize(entryKey, entry.getValue(), depth + 1));
            }
            result = out.append('}').toString();
        } else if (value instanceof Iterable && depth < 3) {
            StringBuilder out = new StringBuilder("[");
            int index = 0;
            for (Object item : (Iterable<?>) value) {
                if (index > 0) {
                    out.append(", ");
                }
                if (index++ == 8) {
                    out.append("…");
                    break;
                }
                out.append(summarize(key, item, depth + 1));
            }
            result = out.append(']').toString();
        } else if (value.getClass().isArray() && depth < 3) {
            StringBuilder out = new StringBuilder("[");
            int length = Array.getLength(value);
            int limit = Math.min(length, 8);
            for (int i = 0; i < limit; i++) {
                if (i > 0) {
                    out.append(", ");
                }
                out.append(summarize(key, Array.get(value, i), depth + 1));
            }
            if (length > limit) {
                out.append(", …");
            }
            result = out.append(']').toString();
        } else {
            result = "<" + value.getClass().getName() + ">";
        }
        if (result.length() > 2000) {
            return result.substring(0, 2000) + "…";
        }
        return result;
    }

    private void safeInfo(String message) {
        try {
            module.log(Log.INFO, TAG, message);
        } catch (Throwable ignored) {
        }
        try {
            Log.i(TAG, message);
        } catch (Throwable ignored) {
        }
    }

    private void safeError(String message, Throwable error) {
        try {
            module.log(Log.ERROR, TAG, message, error);
        } catch (Throwable ignored) {
        }
        try {
            Log.e(TAG, message, error);
        } catch (Throwable ignored) {
        }
    }
}
