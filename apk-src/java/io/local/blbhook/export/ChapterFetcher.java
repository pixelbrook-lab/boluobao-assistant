package io.local.blbhook.export;

import android.app.Application;
import android.util.Log;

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

    public interface LoaderBridge {
        boolean isAvailable();

        boolean isAutoOrderDisabled();

        String unavailableReason();

        void fetchChapter(long chapId, FetchCallback callback) throws Exception;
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
        // Probe7/probe8 only observed ChapterContent.setContent on Rx observer sa0.w0$a.onNext
        // and did not prove a callable host per-chapter loader with autoOrder=false guaranteed.
        // Fail closed per safety policy and fall back cleanly to cache-only export.
        if (application != null) {
            Log.i(TAG, "Chapter auto-fetch loader unresolved safely; cache-only fallback active");
        }
        return unavailable();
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
        try {
            bridge.fetchChapter(chapId, new FetchCallback() {
                @Override
                public void onComplete(boolean success, String failureReason) {
                    callbackSuccess.set(success);
                    callbackError.set(failureReason);
                    latch.countDown();
                }
            });
        } catch (Throwable error) {
            lastFetchAtMs = clock.nowMs();
            return new FetchResult(false, false, false, null, "未购买或无法获取");
        }

        long deadlineMs = clock.nowMs() + timeoutMs;
        boolean finished = false;
        while (!finished) {
            if (cancellation != null && cancellation.isCancelled()) {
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
                lastFetchAtMs = clock.nowMs();
                return new FetchResult(false, false, true, null, "已取消");
            }
        }
        lastFetchAtMs = clock.nowMs();

        if (!finished) {
            return new FetchResult(false, false, false, null, "下载超时");
        }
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
}
