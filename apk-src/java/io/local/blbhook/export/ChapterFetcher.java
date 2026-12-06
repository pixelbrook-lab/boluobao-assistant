package io.local.blbhook.export;

import android.app.Application;
import android.util.Log;

import java.io.IOException;
import java.lang.reflect.Field;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.lang.reflect.Proxy;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public final class ChapterFetcher {
    public static final String UNAVAILABLE_MESSAGE =
            "当前版本不支持自动下载，仅导出已缓存章节";
    public static final long DEFAULT_TIMEOUT_MS = 20_000L;
    public static final long MIN_PACING_GAP_MS = 600L;
    public static final long DEFAULT_BASE_GAP_MS = 750L;
    public static final long DEFAULT_JITTER_MS = 150L;

    private static final String TAG = "BLBHook";

    public interface FetchCallback {
        void onComplete(boolean success, String failureReason);
    }

    public interface CancelRegistrar {
        void onCancelAction(Runnable cancelAction);
    }

    public interface LoaderBridge {
        boolean isAvailable();

        boolean isAutoOrderDisabled();

        String unavailableReason();

        void fetchChapter(long chapId, FetchCallback callback) throws Exception;

        default void fetchChapter(long novelId, long chapId, FetchCallback callback)
                throws Exception {
            fetchChapter(chapId, callback);
        }
    }

    public interface Clock {
        long nowMs();
    }

    public interface Sleeper {
        void sleep(long millis) throws InterruptedException;
    }

    public interface JitterSource {
        long nextSignedOffset(long maxMagnitudeMs);
    }

    public static final class FetchResult {
        public final boolean fetched;
        public final boolean cachedWritten;
        public final boolean cancelled;
        public final String content;
        public final String failureReason;

        FetchResult(boolean fetched, boolean cachedWritten, boolean cancelled,
                    String content, String failureReason) {
            this.fetched = fetched;
            this.cachedWritten = cachedWritten;
            this.cancelled = cancelled;
            this.content = content;
            this.failureReason = failureReason;
        }
    }

    private final LoaderBridge bridge;
    private final ExportTask.ChapterLoader daoReader;
    private final long timeoutMs;
    private final long minGapMs;
    private final long baseGapMs;
    private final long jitterMs;
    private final Clock clock;
    private final Sleeper sleeper;
    private final JitterSource jitterSource;
    private long lastFetchAtMs = Long.MIN_VALUE;

    ChapterFetcher(LoaderBridge bridge, ExportTask.ChapterLoader daoReader, long timeoutMs,
                   long minGapMs, long baseGapMs, long jitterMs,
                   Clock clock, Sleeper sleeper, JitterSource jitterSource) {
        this.bridge = bridge;
        this.daoReader = daoReader;
        this.timeoutMs = timeoutMs > 0L ? timeoutMs : DEFAULT_TIMEOUT_MS;
        this.minGapMs = Math.max(0L, minGapMs);
        this.baseGapMs = Math.max(this.minGapMs, baseGapMs);
        this.jitterMs = Math.max(0L, jitterMs);
        this.clock = clock != null ? clock : System::currentTimeMillis;
        this.sleeper = sleeper != null ? sleeper : Thread::sleep;
        this.jitterSource = jitterSource != null ? jitterSource : new JitterSource() {
            @Override
            public long nextSignedOffset(long maxMagnitudeMs) {
                if (maxMagnitudeMs <= 0L) {
                    return 0L;
                }
                return ThreadLocalRandom.current().nextLong(-maxMagnitudeMs, maxMagnitudeMs + 1L);
            }
        };
    }

    public static ChapterFetcher unavailable() {
        return new ChapterFetcher(new UnavailableBridge(UNAVAILABLE_MESSAGE), null,
                DEFAULT_TIMEOUT_MS, MIN_PACING_GAP_MS, DEFAULT_BASE_GAP_MS, DEFAULT_JITTER_MS,
                null, null, null);
    }

    public static ChapterFetcher resolveRuntime(Application application) {
        if (application == null || application.getClassLoader() == null) {
            return unavailable();
        }
        try {
            HostManagerLoaderBridge bridge = HostManagerLoaderBridge.create(
                    application.getClassLoader());
            ExportTask.ChapterLoader daoReader = new ExportTask.ChapterLoader() {
                @Override
                public String load(long chapId) throws Exception {
                    return ChapterCacheAccess.contentOf(ChapterCacheAccess.load(chapId));
                }
            };
            Log.i(TAG, "Chapter official download bridge ready (zw.se.M5 autoOrder=false)");
            return new ChapterFetcher(bridge, daoReader, DEFAULT_TIMEOUT_MS,
                    MIN_PACING_GAP_MS, DEFAULT_BASE_GAP_MS, DEFAULT_JITTER_MS,
                    null, null, null);
        } catch (Throwable error) {
            Log.w(TAG, "Chapter official download bridge unavailable: "
                    + error.getClass().getSimpleName());
            return unavailable();
        }
    }

    public static ChapterFetcher forTesting(LoaderBridge bridge, ExportTask.ChapterLoader daoReader,
                                            long timeoutMs, Clock clock, Sleeper sleeper,
                                            JitterSource jitterSource) {
        return new ChapterFetcher(bridge, daoReader, timeoutMs,
                MIN_PACING_GAP_MS, DEFAULT_BASE_GAP_MS, DEFAULT_JITTER_MS,
                clock, sleeper, jitterSource);
    }

    public boolean isAvailable() {
        return bridge != null
                && bridge.isAvailable()
                && bridge.isAutoOrderDisabled()
                && daoReader != null;
    }

    public String unavailableMessage() {
        if (isAvailable()) {
            return "";
        }
        String reason = bridge == null ? null : bridge.unavailableReason();
        return reason == null || reason.trim().isEmpty() ? UNAVAILABLE_MESSAGE : reason;
    }

    public FetchResult fetchAndRead(long chapId, ExportTask.Cancellation cancellation) {
        return fetchAndRead(0L, chapId, cancellation);
    }

    public FetchResult fetchAndRead(long novelId, long chapId,
                                    ExportTask.Cancellation cancellation) {
        if (!isAvailable()) {
            throw new IllegalStateException("Auto-fetch bridge is unavailable");
        }
        if (cancellation != null && cancellation.isCancelled()) {
            return new FetchResult(false, false, true, null, "已取消");
        }
        if (!waitForPacingSlot(cancellation)) {
            return new FetchResult(false, false, true, null, "已取消");
        }
        if (cancellation != null && cancellation.isCancelled()) {
            return new FetchResult(false, false, true, null, "已取消");
        }

        final CountDownLatch latch = new CountDownLatch(1);
        final AtomicBoolean callbackSuccess = new AtomicBoolean(false);
        final AtomicReference<String> callbackError = new AtomicReference<String>(null);
        final AtomicBoolean finishedByCaller = new AtomicBoolean(false);
        final AtomicReference<Runnable> cancelHandle = new AtomicReference<Runnable>(null);
        class FetchObserver implements FetchCallback, CancelRegistrar {
            @Override
            public void onCancelAction(Runnable cancelAction) {
                if (cancelAction == null) {
                    return;
                }
                cancelHandle.set(cancelAction);
                if (finishedByCaller.get()) {
                    disposeInflight(finishedByCaller, cancelHandle);
                }
            }

            @Override
            public void onComplete(boolean success, String failureReason) {
                callbackSuccess.set(success);
                callbackError.set(failureReason);
                latch.countDown();
            }
        }
        try {
            bridge.fetchChapter(novelId, chapId, new FetchObserver());
        } catch (Throwable error) {
            lastFetchAtMs = clock.nowMs();
            return new FetchResult(false, false, false, null, "未购买或无法获取");
        }

        long deadlineMs = clock.nowMs() + timeoutMs;
        boolean finished = false;
        while (!finished) {
            if (cancellation != null && cancellation.isCancelled()) {
                disposeInflight(finishedByCaller, cancelHandle);
                lastFetchAtMs = clock.nowMs();
                return new FetchResult(false, false, true, null, "已取消");
            }
            long remainingMs = deadlineMs - clock.nowMs();
            if (remainingMs <= 0L) {
                break;
            }
            try {
                finished = latch.await(Math.min(50L, remainingMs), TimeUnit.MILLISECONDS);
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                disposeInflight(finishedByCaller, cancelHandle);
                lastFetchAtMs = clock.nowMs();
                return new FetchResult(false, false, true, null, "已取消");
            }
        }
        lastFetchAtMs = clock.nowMs();

        if (!finished) {
            disposeInflight(finishedByCaller, cancelHandle);
            return new FetchResult(false, false, false, null, "下载超时");
        }
        cancelHandle.set(null);
        if (!callbackSuccess.get()) {
            String reason = callbackError.get();
            return new FetchResult(false, false, false, null,
                    reason == null || reason.trim().isEmpty() ? "未购买或无法获取" : reason);
        }

        try {
            String cachedHtml = daoReader.load(chapId);
            if (cachedHtml == null || cachedHtml.trim().isEmpty()) {
                return new FetchResult(false, true, false, null, "未购买或无法获取");
            }
            return new FetchResult(true, true, false, cachedHtml, null);
        } catch (Exception error) {
            return new FetchResult(false, true, false, null, "读取失败");
        }
    }

    private boolean waitForPacingSlot(ExportTask.Cancellation cancellation) {
        if (lastFetchAtMs == Long.MIN_VALUE) {
            return true;
        }
        long offset = jitterSource.nextSignedOffset(jitterMs);
        long targetGap = Math.max(minGapMs, baseGapMs + offset);
        long elapsed = Math.max(0L, clock.nowMs() - lastFetchAtMs);
        long remaining = targetGap - elapsed;
        while (remaining > 0L) {
            if (cancellation != null && cancellation.isCancelled()) {
                return false;
            }
            try {
                sleeper.sleep(Math.min(50L, remaining));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                return false;
            }
            elapsed = Math.max(0L, clock.nowMs() - lastFetchAtMs);
            remaining = targetGap - elapsed;
        }
        return true;
    }

    private static final class UnavailableBridge implements LoaderBridge {
        private final String message;

        UnavailableBridge(String message) {
            this.message = message;
        }

        @Override
        public boolean isAvailable() {
            return false;
        }

        @Override
        public boolean isAutoOrderDisabled() {
            return true;
        }

        @Override
        public String unavailableReason() {
            return message;
        }

        @Override
        public void fetchChapter(long chapId, FetchCallback callback) {
            throw new IllegalStateException("Auto-fetch unavailable");
        }
    }

    private static void disposeInflight(AtomicBoolean finishedByCaller,
                                        AtomicReference<Runnable> cancelHandle) {
        finishedByCaller.set(true);
        Runnable action = cancelHandle.getAndSet(null);
        if (action != null) {
            try {
                action.run();
            } catch (Throwable ignored) {
            }
        }
    }

    private static final class HostManagerLoaderBridge implements LoaderBridge {
        private final ClassLoader loader;
        private final Class<?> seClass;
        private final Method getInstanceMethod;
        private final Field instanceField;
        private final Method fetchMethod;
        private final Class<?> observerInterface;
        private final Method subscribeMethod;
        private final Method disposeMethod;
        private final Method wrapperSuccessMethod;
        private final Method wrapperHttpResponseMethod;
        private final Method wrapperHttpCodeMethod;

        private HostManagerLoaderBridge(ClassLoader loader, Class<?> seClass,
                                        Method getInstanceMethod, Field instanceField,
                                        Method fetchMethod, Class<?> observerInterface,
                                        Method subscribeMethod, Method disposeMethod,
                                        Method wrapperSuccessMethod,
                                        Method wrapperHttpResponseMethod,
                                        Method wrapperHttpCodeMethod) {
            this.loader = loader;
            this.seClass = seClass;
            this.getInstanceMethod = getInstanceMethod;
            this.instanceField = instanceField;
            this.fetchMethod = fetchMethod;
            this.observerInterface = observerInterface;
            this.subscribeMethod = subscribeMethod;
            this.disposeMethod = disposeMethod;
            this.wrapperSuccessMethod = wrapperSuccessMethod;
            this.wrapperHttpResponseMethod = wrapperHttpResponseMethod;
            this.wrapperHttpCodeMethod = wrapperHttpCodeMethod;
        }

        static HostManagerLoaderBridge create(ClassLoader loader) throws Exception {
            Class<?> seClass = Class.forName("zw.se", false, loader);
            Method getInstance = seClass.getDeclaredMethod("T6");
            if (!Modifier.isStatic(getInstance.getModifiers())
                    || !seClass.isAssignableFrom(getInstance.getReturnType())) {
                throw new NoSuchMethodException("zw.se.T6():zw.se");
            }
            getInstance.setAccessible(true);

            Field instanceField = null;
            try {
                Field f = seClass.getDeclaredField("F");
                if (Modifier.isStatic(f.getModifiers()) && seClass.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    instanceField = f;
                }
            } catch (NoSuchFieldException ignored) {
            }

            Method fetchMethod = seClass.getDeclaredMethod("M5", long.class, long.class);
            Class<?>[] params = fetchMethod.getParameterTypes();
            if (Modifier.isStatic(fetchMethod.getModifiers()) || params.length != 2
                    || params[0] != long.class || params[1] != long.class) {
                throw new NoSuchMethodException("zw.se.M5(long, long)");
            }
            fetchMethod.setAccessible(true);

            Class<?> observableClass = fetchMethod.getReturnType();
            Class<?> observerInterface = Class.forName("ba0.g0", false, loader);
            if (!observerInterface.isInterface()) {
                throw new IllegalStateException("ba0.g0 is not an interface");
            }
            verifyObserverInterface(observerInterface);
            Method subscribeMethod = observableClass.getMethod("subscribe", observerInterface);
            subscribeMethod.setAccessible(true);

            Class<?> disposableClass = Class.forName("ga0.b", false, loader);
            Method disposeMethod = disposableClass.getMethod("dispose");
            disposeMethod.setAccessible(true);

            Class<?> responseWrapperClass = Class.forName("w60.b", false, loader);
            Method successMethod = responseWrapperClass.getMethod("m");
            if (!boolean.class.equals(successMethod.getReturnType())
                    && !Boolean.class.equals(successMethod.getReturnType())) {
                throw new NoSuchMethodException("w60.b.m():boolean");
            }
            successMethod.setAccessible(true);

            Method httpRespMethod = resolveOptionalMethod(responseWrapperClass, "k");
            Method httpCodeMethod = null;
            if (httpRespMethod != null) {
                httpRespMethod.setAccessible(true);
                httpCodeMethod = resolveOptionalMethod(httpRespMethod.getReturnType(), "code");
                if (httpCodeMethod != null) {
                    httpCodeMethod.setAccessible(true);
                }
            }

            return new HostManagerLoaderBridge(loader, seClass, getInstance, instanceField,
                    fetchMethod, observerInterface, subscribeMethod, disposeMethod,
                    successMethod, httpRespMethod, httpCodeMethod);
        }

        private static void verifyObserverInterface(Class<?> observerInterface)
                throws NoSuchMethodException {
            boolean hasNext = false;
            boolean hasError = false;
            boolean hasComplete = false;
            for (Method method : observerInterface.getMethods()) {
                String name = method.getName();
                int count = method.getParameterTypes().length;
                if ("onNext".equals(name) && count == 1) {
                    hasNext = true;
                } else if ("onError".equals(name) && count == 1) {
                    hasError = true;
                } else if ("onComplete".equals(name) && count == 0) {
                    hasComplete = true;
                }
            }
            if (!hasNext || !hasError || !hasComplete) {
                throw new NoSuchMethodException("ba0.g0 observer contract mismatch");
            }
        }

        private static Method resolveOptionalMethod(Class<?> type, String name) {
            try {
                return type.getMethod(name);
            } catch (Throwable ignored) {
                return null;
            }
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public boolean isAutoOrderDisabled() {
            Class<?>[] params = fetchMethod.getParameterTypes();
            return params.length == 2 && params[0] == long.class && params[1] == long.class;
        }

        @Override
        public String unavailableReason() {
            return "";
        }

        @Override
        public void fetchChapter(long chapId, FetchCallback callback) {
            throw new IllegalStateException("novelId is required for zw.se.M5");
        }

        @Override
        public void fetchChapter(long novelId, long chapId, final FetchCallback callback)
                throws Exception {
            if (novelId <= 0L || chapId <= 0L) {
                callback.onComplete(false, "未识别书籍");
                return;
            }
            Object manager = resolveManagerInstance();
            if (manager == null) {
                callback.onComplete(false, "下载通道尚未就绪");
                return;
            }
            final Object observable = invokeChecked(fetchMethod, manager, novelId, chapId);
            if (observable == null) {
                callback.onComplete(false, "下载通道响应为空");
                return;
            }
            final AtomicBoolean settled = new AtomicBoolean(false);
            final AtomicReference<Object> disposableRef = new AtomicReference<Object>(null);
            if (callback instanceof CancelRegistrar) {
                ((CancelRegistrar) callback).onCancelAction(new Runnable() {
                    @Override
                    public void run() {
                        settled.set(true);
                        disposeSafely(disposableRef.getAndSet(null));
                    }
                });
            }
            Object observerProxy = Proxy.newProxyInstance(loader,
                    new Class<?>[] {observerInterface},
                    new InvocationHandler() {
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            String name = method.getName();
                            if (method.getDeclaringClass() == Object.class) {
                                if ("equals".equals(name)) {
                                    return proxy == (args != null && args.length > 0 ? args[0] : null);
                                }
                                if ("hashCode".equals(name)) {
                                    return Integer.valueOf(System.identityHashCode(proxy));
                                }
                                if ("toString".equals(name)) {
                                    return "BLBHookObserverProxy";
                                }
                            }
                            if ("onSubscribe".equals(name)) {
                                Object disp = args != null && args.length > 0 ? args[0] : null;
                                disposableRef.set(disp);
                                if (settled.get()) {
                                    disposeSafely(disposableRef.getAndSet(null));
                                }
                                return null;
                            }
                            if ("onNext".equals(name)) {
                                disposableRef.set(null);
                                if (!settled.compareAndSet(false, true)) {
                                    return null;
                                }
                                Object item = args != null && args.length > 0 ? args[0] : null;
                                if (item == null) {
                                    callback.onComplete(false, "未购买或无法获取");
                                    return null;
                                }
                                try {
                                    boolean ok = Boolean.TRUE.equals(
                                            wrapperSuccessMethod.invoke(item));
                                    if (ok) {
                                        callback.onComplete(true, null);
                                    } else {
                                        callback.onComplete(false, classifyFailureWrapper(item));
                                    }
                                } catch (Throwable error) {
                                    callback.onComplete(false, "未购买或无法获取");
                                }
                                return null;
                            }
                            if ("onError".equals(name)) {
                                disposableRef.set(null);
                                if (settled.compareAndSet(false, true)) {
                                    Throwable err = args != null && args.length > 0
                                            && args[0] instanceof Throwable
                                            ? (Throwable) args[0] : null;
                                    callback.onComplete(false, classifyThrowable(err));
                                }
                                return null;
                            }
                            if ("onComplete".equals(name)) {
                                disposableRef.set(null);
                                if (settled.compareAndSet(false, true)) {
                                    callback.onComplete(false, "未购买或无法获取");
                                }
                                return null;
                            }
                            return null;
                        }
                    });
            try {
                invokeChecked(subscribeMethod, observable, observerProxy);
            } catch (Throwable error) {
                disposableRef.set(null);
                if (settled.compareAndSet(false, true)) {
                    callback.onComplete(false, classifyThrowable(error));
                }
            }
        }

        private Object resolveManagerInstance() throws Exception {
            Object existing = instanceField == null ? null : instanceField.get(null);
            if (existing != null) {
                return existing;
            }
            return invokeChecked(getInstanceMethod, null);
        }

        private String classifyFailureWrapper(Object item) {
            if (wrapperHttpResponseMethod != null && wrapperHttpCodeMethod != null) {
                try {
                    Object resp = wrapperHttpResponseMethod.invoke(item);
                    Object code = resp == null ? null : wrapperHttpCodeMethod.invoke(resp);
                    if (code instanceof Integer && ((Integer) code).intValue() == 401) {
                        return "登录状态已失效";
                    }
                } catch (Throwable ignored) {
                }
            }
            return "未购买或无法获取";
        }

        private static String classifyThrowable(Throwable error) {
            if (error == null) {
                return "未购买或无法获取";
            }
            Throwable root = error;
            while (root.getCause() != null && root.getCause() != root) {
                root = root.getCause();
            }
            if (root instanceof UnknownHostException || root instanceof SocketTimeoutException
                    || root instanceof IOException) {
                return "网络错误";
            }
            return "未购买或无法获取";
        }

        private void disposeSafely(Object disposable) {
            if (disposable == null) {
                return;
            }
            try {
                disposeMethod.invoke(disposable);
            } catch (Throwable ignored) {
            }
        }

        private static Object invokeChecked(Method method, Object receiver, Object... args)
                throws Exception {
            try {
                return method.invoke(receiver, args);
            } catch (InvocationTargetException error) {
                Throwable cause = error.getTargetException();
                if (cause instanceof Exception) {
                    throw (Exception) cause;
                }
                throw error;
            }
        }
    }
}
