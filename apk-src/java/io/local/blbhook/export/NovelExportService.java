package io.local.blbhook.export;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.BufferedWriter;
import java.io.IOException;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

import io.local.blbhook.sfacg.HostTransport;
import io.local.blbhook.sfacg.MiniJson;
import io.local.blbhook.sfacg.SfClient;
import io.local.blbhook.ui.Toasts;

public final class NovelExportService {
    public enum Stage {
        IDLE, PREPARING, READY, PICKER, EXPORTING, COMPLETE, FAILED, CANCELLED
    }

    public static final class State {
        public final Stage stage;
        public final String message;
        public final ExportCatalog.Catalog catalog;
        public final int exported;
        public final int skipped;
        public final long elapsedMs;

        State(Stage stage, String message, ExportCatalog.Catalog catalog,
              int exported, int skipped, long elapsedMs) {
            this.stage = stage;
            this.message = message;
            this.catalog = catalog;
            this.exported = exported;
            this.skipped = skipped;
            this.elapsedMs = elapsedMs;
        }
    }

    public interface Listener {
        void onState(State state);
    }

    private static final String TAG = "BLBHook";
    private static final int REQUEST_TXT = 0x4E31;
    private static final int NOTIFY_ID = 0x424C4211;
    private static final String NOTIFY_CHANNEL_ID = "blbhook_novel_export";
    private static final long REQUEST_GAP_MS = 700L;
    private static final ZoneOffset UTC8 = ZoneOffset.ofHours(8);
    private static final DateTimeFormatter EXPORT_TIME =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss XXX");
    private static final NovelExportService INSTANCE = new NovelExportService();

    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "BLBHook-NovelExport");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);
    private final AtomicBoolean histogramLogged = new AtomicBoolean(false);

    private volatile Application application;
    private volatile HostTransport transport;
    private volatile Listener listener;
    private volatile State state = new State(Stage.IDLE, "", null, 0, 0, 0L);
    private PendingExport pending;
    private long lastRequestAtMs;
    private long lastNotificationAtMs;

    private NovelExportService() {
    }

    public static NovelExportService get() {
        return INSTANCE;
    }

    public void initialize(Application app) {
        if (app == null) {
            return;
        }
        application = app;
        if (transport != null) {
            return;
        }
        synchronized (this) {
            if (transport == null) {
                try {
                    transport = new HostTransport(app.getClassLoader(), null);
                } catch (Throwable error) {
                    Log.w(TAG, "Novel export transport unavailable: "
                            + error.getClass().getSimpleName());
                }
            }
        }
    }

    public State currentState() {
        return state;
    }

    public boolean isBusy() {
        return busy.get();
    }

    public void setListener(final Listener next) {
        listener = next;
        if (next != null) {
            main.post(new Runnable() {
                @Override
                public void run() {
                    Listener current = listener;
                    if (current == next) {
                        current.onState(state);
                    }
                }
            });
        }
    }

    public void prepare(final long novelId) {
        if (novelId <= 0L) {
            updateState(new State(Stage.FAILED, "未识别书籍，请重新打开详情页", null, 0, 0, 0L));
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            return;
        }
        cancelled.set(false);
        updateState(new State(Stage.PREPARING, "正在读取书籍与目录…", null, 0, 0, 0L));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                prepareOnWorker(novelId);
            }
        });
    }

    private void prepareOnWorker(long novelId) {
        try {
            checkCancelled();
            HostTransport currentTransport = transport;
            if (currentTransport == null) {
                throw new ExportFailure("网络错误");
            }
            String detail = getJson("/novels/" + novelId);
            String dirs = getJson("/novels/" + novelId + "/dirs");
            checkCancelled();
            final ExportCatalog.Catalog catalog;
            try {
                catalog = ExportCatalog.parse(detail, dirs);
            } catch (IllegalArgumentException error) {
                throw new ExportFailure("书籍目录过大或格式不受支持");
            }
            Log.i(TAG, "Novel export catalog ready volumes=" + catalog.volumes.size()
                    + " chapters=" + catalog.chapterCount());
            updateState(new State(Stage.READY, "请选择要导出的卷", catalog, 0, 0, 0L));
        } catch (ExportCancelled ignored) {
            updateState(new State(Stage.CANCELLED, "已取消", null, 0, 0, 0L));
        } catch (ExportFailure error) {
            updateState(new State(Stage.FAILED, error.getMessage(), null, 0, 0, 0L));
        } catch (Throwable error) {
            Log.w(TAG, "Novel export catalog failed: " + error.getClass().getSimpleName());
            updateState(new State(Stage.FAILED, "网络错误", null, 0, 0, 0L));
        } finally {
            busy.set(false);
        }
    }

    public void launch(Activity activity, ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes) {
        if (activity == null || catalog == null || selectedVolumes == null
                || selectedVolumes.isEmpty() || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        initialize(activity.getApplication());
        if (!busy.compareAndSet(false, true)) {
            Toasts.show(activity, "已有小说导出任务正在进行");
            return;
        }
        cancelled.set(false);
        String volume = selectedVolumes.size() == 1
                ? catalog.volumes.get(selectedVolumes.iterator().next()).title : "全部";
        String fileName = TxtExportWriter.suggestedFileName(catalog.title, volume);
        pending = new PendingExport(catalog, new HashSet<Integer>(selectedVolumes), fileName);
        updateState(new State(Stage.PICKER, "请选择 TXT 保存位置", catalog, 0, 0, 0L));
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType("text/plain");
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.putExtra(Intent.EXTRA_TITLE, fileName);
        try {
            activity.startActivityForResult(intent, REQUEST_TXT);
        } catch (Throwable error) {
            pending = null;
            busy.set(false);
            updateState(new State(Stage.FAILED, "无法打开系统文件选择器", catalog, 0, 0, 0L));
            Toasts.show(activity, "导出失败：无法打开系统文件选择器");
        }
    }

    public boolean handlesRequest(int requestCode) {
        return requestCode == REQUEST_TXT;
    }

    public void onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (!handlesRequest(requestCode)) {
            return;
        }
        final PendingExport request = pending;
        if (request == null) {
            return;
        }
        pending = null;
        Uri uri = data == null ? null : data.getData();
        Log.i(TAG, "Novel export picker result=" + resultCode + " uriPresent=" + (uri != null));
        if (resultCode != Activity.RESULT_OK || uri == null || cancelled.get()) {
            busy.set(false);
            updateState(new State(Stage.READY, "已取消，未创建导出文件", request.catalog, 0, 0, 0L));
            return;
        }
        updateState(new State(Stage.EXPORTING, "正在导出已缓存章节…", request.catalog, 0, 0, 0L));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                runExport(uri, request);
            }
        });
    }

    public void cancel() {
        if (busy.get()) {
            cancelled.set(true);
            State current = state;
            updateState(new State(current.stage, "正在取消…", current.catalog,
                    current.exported, current.skipped, current.elapsedMs));
        }
    }

    private void runExport(Uri uri, PendingExport request) {
        long startedAt = System.currentTimeMillis();
        ExportTask.Result result = null;
        boolean keepFile = false;
        try {
            checkCancelled();
            if (!ChapterCacheAccess.isReady()) {
                throw new ExportFailure("缓存读取不可用，请先打开任意章节一次");
            }
            Application app = application;
            if (app == null) {
                throw new ExportFailure("文件写入失败");
            }
            OutputStream stream = app.getContentResolver().openOutputStream(uri, "w");
            if (stream == null) {
                throw new IOException("null output stream");
            }
            BufferedWriter output = new BufferedWriter(new OutputStreamWriter(
                    stream, StandardCharsets.UTF_8), 32 * 1024);
            try {
                ExportTask task = new ExportTask(new ExportTask.ChapterLoader() {
                    @Override
                    public String load(long chapId) throws Exception {
                        Object chapter = ChapterCacheAccess.load(chapId);
                        String content = ChapterCacheAccess.contentOf(chapter);
                        if (content != null && !content.isEmpty()
                                && histogramLogged.compareAndSet(false, true)) {
                            Log.d(TAG, "Novel export sample tag names="
                                    + TxtExportWriter.tagHistogram(content));
                        }
                        return content;
                    }
                }, new ExportTask.Cancellation() {
                    @Override
                    public boolean isCancelled() {
                        return cancelled.get();
                    }
                }, new ExportTask.ProgressListener() {
                    @Override
                    public void onProgress(ExportTask.Progress progress) {
                        onChapterProgress(request.catalog, progress);
                    }
                });
                result = task.run(request.catalog, request.selectedVolumes,
                        OffsetDateTime.now(UTC8).format(EXPORT_TIME), output);
            } finally {
                try {
                    output.close();
                } catch (Throwable ignored) {
                }
            }
            long elapsed = System.currentTimeMillis() - startedAt;
            if (result.cancelled || cancelled.get()) {
                throw new ExportCancelled();
            }
            keepFile = true;
            String summary = summary(result.exported, result.skipped, elapsed);
            updateState(new State(Stage.COMPLETE, summary, request.catalog,
                    result.exported, result.skipped, elapsed));
            notifyComplete(result.exported, result.skipped);
            toast("小说导出完成：成功 " + result.exported + "，跳过 " + result.skipped);
            Log.i(TAG, "Novel export completed exported=" + result.exported
                    + " skipped=" + result.skipped + " elapsedMs=" + elapsed);
        } catch (ExportCancelled ignored) {
            updateState(new State(Stage.CANCELLED, "已取消", request.catalog,
                    result == null ? 0 : result.exported, result == null ? 0 : result.skipped,
                    System.currentTimeMillis() - startedAt));
            toast("已取消");
        } catch (ExportFailure error) {
            updateState(new State(Stage.FAILED, error.getMessage(), request.catalog,
                    0, 0, System.currentTimeMillis() - startedAt));
            toast("导出失败：" + error.getMessage());
        } catch (Throwable error) {
            Log.w(TAG, "Novel export failed: " + error.getClass().getSimpleName());
            updateState(new State(Stage.FAILED, "文件写入或缓存读取失败", request.catalog,
                    0, 0, System.currentTimeMillis() - startedAt));
            toast("导出失败：文件写入或缓存读取失败");
        } finally {
            if (!keepFile) {
                deletePartial(uri);
            }
            cancelNotification();
            busy.set(false);
        }
    }

    private void onChapterProgress(ExportCatalog.Catalog catalog, ExportTask.Progress progress) {
        String message = progress.volumeTitle + " / " + progress.chapterTitle
                + "\n已导出 " + progress.exported + " / 已跳过 " + progress.skipped
                + "（" + progress.processed + "/" + progress.total + "）";
        updateState(new State(Stage.EXPORTING, message, catalog,
                progress.exported, progress.skipped, 0L));
        long now = System.currentTimeMillis();
        if (now - lastNotificationAtMs >= 500L || progress.processed == progress.total) {
            lastNotificationAtMs = now;
            notifyProgress(progress.processed, progress.total, progress.exported, progress.skipped);
        }
    }

    private String getJson(String path) throws ExportFailure, ExportCancelled {
        checkCancelled();
        long wait = REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAtMs);
        while (wait > 0L) {
            checkCancelled();
            try {
                Thread.sleep(Math.min(50L, wait));
            } catch (InterruptedException error) {
                Thread.currentThread().interrupt();
                throw new ExportCancelled();
            }
            wait = REQUEST_GAP_MS - (System.currentTimeMillis() - lastRequestAtMs);
        }
        lastRequestAtMs = System.currentTimeMillis();
        SfClient.Response response = transport.get(path);
        if (response.code() == 401 || response.code() == 403) {
            throw new ExportFailure("未登录");
        }
        if (!response.isSuccessfulTransport()) {
            throw new ExportFailure("网络错误");
        }
        validateStatus(response.body());
        return response.body();
    }

    private void validateStatus(String body) throws ExportFailure {
        try {
            Object parsed = MiniJson.parse(body);
            if (!(parsed instanceof Map)) {
                throw new ExportFailure("网络错误");
            }
            Object status = ((Map<?, ?>) parsed).get("status");
            if (status instanceof Map) {
                Object code = ((Map<?, ?>) status).get("httpCode");
                if (code instanceof Number && ((Number) code).intValue() != 200) {
                    int value = ((Number) code).intValue();
                    throw new ExportFailure(value == 401 || value == 403 ? "未登录" : "网络错误");
                }
            }
        } catch (ExportFailure error) {
            throw error;
        } catch (Throwable error) {
            throw new ExportFailure("网络错误");
        }
    }

    private void checkCancelled() throws ExportCancelled {
        if (cancelled.get()) {
            throw new ExportCancelled();
        }
    }

    private void deletePartial(Uri uri) {
        try {
            Application app = application;
            if (app != null && uri != null) {
                app.getContentResolver().delete(uri, null, null);
            }
        } catch (Throwable error) {
            Log.w(TAG, "Incomplete novel export cleanup failed: "
                    + error.getClass().getSimpleName());
        }
    }

    private void updateState(final State next) {
        state = next;
        main.post(new Runnable() {
            @Override
            public void run() {
                Listener current = listener;
                if (current != null) {
                    current.onState(next);
                }
            }
        });
    }

    private void toast(final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                Toasts.show(application, message);
            }
        });
    }

    private static String summary(int exported, int skipped, long elapsedMs) {
        return "成功 " + exported + " / 跳过 " + skipped
                + " / 用时 " + String.format(java.util.Locale.CHINA, "%.1f", elapsedMs / 1000.0) + " 秒";
    }

    private void notifyProgress(int processed, int total, int exported, int skipped) {
        Notification.Builder builder = notificationBuilder();
        if (builder == null) {
            return;
        }
        builder.setContentTitle("小说导出（TXT）")
                .setContentText("已导出 " + exported + " / 已跳过 " + skipped)
                .setProgress(total, processed, false)
                .setOngoing(true)
                .setAutoCancel(false);
        post(builder);
    }

    private void notifyComplete(int exported, int skipped) {
        Notification.Builder builder = notificationBuilder();
        if (builder == null) {
            return;
        }
        builder.setContentTitle("小说导出完成")
                .setContentText("成功 " + exported + " / 跳过 " + skipped)
                .setProgress(0, 0, false)
                .setOngoing(false)
                .setAutoCancel(true);
        post(builder);
    }

    private Notification.Builder notificationBuilder() {
        try {
            Application app = application;
            if (app == null) {
                return null;
            }
            NotificationManager manager = (NotificationManager) app.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return null;
            }
            if (Build.VERSION.SDK_INT >= 26) {
                NotificationChannel channel = new NotificationChannel(NOTIFY_CHANNEL_ID,
                        "菠萝包助手 小说导出", NotificationManager.IMPORTANCE_LOW);
                channel.setDescription("个人缓存小说 TXT 导出进度与结果");
                manager.createNotificationChannel(channel);
                return new Notification.Builder(app, NOTIFY_CHANNEL_ID);
            }
            return new Notification.Builder(app);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private void post(Notification.Builder builder) {
        try {
            Application app = application;
            NotificationManager manager = app == null ? null
                    : (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager == null) {
                return;
            }
            int icon = app.getApplicationInfo().icon;
            builder.setSmallIcon(icon == 0 ? android.R.drawable.ic_dialog_info : icon);
            manager.notify(NOTIFY_ID, builder.build());
        } catch (Throwable ignored) {
        }
    }

    private void cancelNotification() {
        try {
            Application app = application;
            NotificationManager manager = app == null ? null
                    : (NotificationManager) app.getSystemService(Context.NOTIFICATION_SERVICE);
            if (manager != null && cancelled.get()) {
                manager.cancel(NOTIFY_ID);
            }
        } catch (Throwable ignored) {
        }
    }

    private static final class PendingExport {
        final ExportCatalog.Catalog catalog;
        final Set<Integer> selectedVolumes;
        final String fileName;

        PendingExport(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes, String fileName) {
            this.catalog = catalog;
            this.selectedVolumes = selectedVolumes;
            this.fileName = fileName;
        }
    }

    private static final class ExportCancelled extends Exception {
    }

    private static final class ExportFailure extends Exception {
        ExportFailure(String message) {
            super(message);
        }
    }
}
