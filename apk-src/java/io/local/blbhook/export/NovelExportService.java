package io.local.blbhook.export;

import android.app.Activity;
import android.app.Application;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.util.Log;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.OutputStreamWriter;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
        IDLE, PREPARING, READY, EXPORTING, COMPLETE, FAILED, CANCELLED
    }

    public static final class State {
        public final Stage stage;
        public final String message;
        public final ExportCatalog.Catalog catalog;
        public final ExportTask.Format format;
        public final int exported;
        public final int fetched;
        public final int skipped;
        public final int cleaned;
        public final int processed;
        public final int total;
        public final String outputFileName;
        public final long elapsedMs;

        State(Stage stage, String message, ExportCatalog.Catalog catalog,
              ExportTask.Format format, int exported, int fetched, int skipped, int cleaned,
              int processed, int total, String outputFileName, long elapsedMs) {
            this.stage = stage;
            this.message = message;
            this.catalog = catalog;
            this.format = format == null ? ExportTask.Format.TXT : format;
            this.exported = exported;
            this.fetched = fetched;
            this.skipped = skipped;
            this.cleaned = cleaned;
            this.processed = processed;
            this.total = total;
            this.outputFileName = outputFileName == null ? "" : outputFileName;
            this.elapsedMs = elapsedMs;
        }
    }

    public interface Listener {
        void onState(State state);
    }

    private static final String TAG = "BLBHook";
    private static final String DOWNLOAD_SUBDIR = "菠萝包助手";
    private static final String TEMP_DIR_NAME = "blbhook_export";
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
    private volatile ChapterFetcher chapterFetcher;
    private volatile Listener listener;
    private volatile State state = new State(Stage.IDLE, "", null, ExportTask.Format.TXT,
            0, 0, 0, 0, 0, 0, "", 0L);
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
        cleanStaleTempFiles(app);
        if (chapterFetcher == null) {
            synchronized (this) {
                if (chapterFetcher == null) {
                    chapterFetcher = ChapterFetcher.resolveRuntime(app);
                }
            }
        }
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

    public boolean isAutoFetchAvailable() {
        ChapterFetcher fetcher = currentFetcher();
        return fetcher != null && fetcher.isAvailable();
    }

    public String autoFetchStatusMessage() {
        ChapterFetcher fetcher = currentFetcher();
        if (fetcher != null && fetcher.isAvailable()) {
            return "未缓存的免费或已购章节将通过官方下载通道静默获取（不开启自动订阅）；未购买章节自动跳过";
        }
        return fetcher == null ? ChapterFetcher.UNAVAILABLE_MESSAGE : fetcher.unavailableMessage();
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
            updateState(new State(Stage.FAILED, "未识别书籍，请重新打开详情页", null,
                    state.format, 0, 0, 0, 0, 0, 0, "", 0L));
            return;
        }
        if (!busy.compareAndSet(false, true)) {
            return;
        }
        cancelled.set(false);
        updateState(new State(Stage.PREPARING, "正在读取书籍与目录…", null,
                state.format, 0, 0, 0, 0, 0, 0, "", 0L));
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
                catalog = ExportCatalog.parse(novelId, detail, dirs);
            } catch (IllegalArgumentException error) {
                throw new ExportFailure("书籍目录过大或格式不受支持");
            }
            Log.i(TAG, "Novel export catalog ready volumes=" + catalog.volumes.size()
                    + " chapters=" + catalog.chapterCount());
            updateState(new State(Stage.READY, "请选择导出范围与格式", catalog,
                    state.format, 0, 0, 0, 0, 0, 0, "", 0L));
        } catch (ExportCancelled ignored) {
            updateState(new State(Stage.CANCELLED, "已取消", null,
                    state.format, 0, 0, 0, 0, 0, 0, "", 0L));
        } catch (ExportFailure error) {
            updateState(new State(Stage.FAILED, error.getMessage(), null,
                    state.format, 0, 0, 0, 0, 0, 0, "", 0L));
        } catch (Throwable error) {
            Log.w(TAG, "Novel export catalog failed: " + error.getClass().getSimpleName());
            updateState(new State(Stage.FAILED, "网络错误", null,
                    state.format, 0, 0, 0, 0, 0, 0, "", 0L));
        } finally {
            busy.set(false);
        }
    }

    public void launch(Activity activity, final ExportCatalog.Catalog catalog,
                       Set<Integer> selectedVolumes, final ExportTask.Format format,
                       final boolean cleanupFetched) {
        if (activity == null || catalog == null || selectedVolumes == null
                || selectedVolumes.isEmpty() || format == null
                || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        initialize(activity.getApplication());
        if (!busy.compareAndSet(false, true)) {
            Toasts.show(activity, "已有小说导出任务正在进行");
            return;
        }
        cancelled.set(false);
        final Set<Integer> selection = new HashSet<Integer>(selectedVolumes);
        String volume = selection.size() == 1
                ? catalog.volumes.get(selection.iterator().next()).title : "全部";
        final String fileName = TxtExportWriter.suggestedFileName(
                catalog.title, volume, format.extension);
        updateState(new State(Stage.EXPORTING, "正在导出 " + format.extension.toUpperCase(Locale.ROOT)
                + "…", catalog, format, 0, 0, 0, 0, 0, 0, "", 0L));
        worker.execute(new Runnable() {
            @Override
            public void run() {
                runExport(catalog, selection, format, fileName, cleanupFetched);
            }
        });
    }

    public void cancel() {
        if (busy.get()) {
            cancelled.set(true);
            State current = state;
            updateState(new State(current.stage, "正在取消…", current.catalog,
                    current.format, current.exported, current.fetched, current.skipped,
                    current.cleaned, current.processed, current.total,
                    current.outputFileName, current.elapsedMs));
        }
    }

    private void runExport(ExportCatalog.Catalog catalog, Set<Integer> selectedVolumes,
                           ExportTask.Format format, String suggestedName,
                           boolean cleanupFetched) {
        long startedAt = System.currentTimeMillis();
        ExportTask.Result result = null;
        File tempFile = null;
        try {
            checkCancelled();
            if (!ChapterCacheAccess.isReady()) {
                String msg = ChapterCacheAccess.unavailableMessage();
                throw new ExportFailure(msg == null || msg.isEmpty() ? "缓存读取不可用" : msg);
            }
            Application app = application;
            if (app == null) {
                throw new ExportFailure("文件写入失败");
            }
            File tempDir = ensureTempDir(app);
            tempFile = new File(tempDir, "export-" + System.nanoTime() + "."
                    + format.extension + ".tmp");
            ExportTask task = buildTask(catalog, format);
            String exportedAt = OffsetDateTime.now(UTC8).format(EXPORT_TIME);
            if (format == ExportTask.Format.EPUB) {
                BufferedOutputStream stream = new BufferedOutputStream(
                        new FileOutputStream(tempFile), 32 * 1024);
                try {
                    result = task.runEpub(catalog, selectedVolumes, exportedAt, stream,
                            cleanupFetched);
                } finally {
                    try {
                        stream.close();
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                BufferedWriter writer = new BufferedWriter(new OutputStreamWriter(
                        new FileOutputStream(tempFile), StandardCharsets.UTF_8), 32 * 1024);
                try {
                    result = task.runTxt(catalog, selectedVolumes, exportedAt, writer,
                            cleanupFetched);
                } finally {
                    try {
                        writer.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
            long elapsed = System.currentTimeMillis() - startedAt;
            if (result.cancelled || cancelled.get()) {
                throw new ExportCancelled();
            }
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw new IOException("Empty export output");
            }
            long outputBytes = tempFile.length();
            String savedName = publishToDownloads(app, tempFile, suggestedName, format);
            String summary = buildSummary(app, savedName, result, elapsed);
            updateState(new State(Stage.COMPLETE, summary, catalog, format,
                    result.exported, result.fetched, result.skipped, result.cleaned,
                    result.exported + result.skipped, result.exported + result.skipped,
                    savedName, elapsed));
            notifyComplete(format, result);
            toast("已保存至 Download/" + DOWNLOAD_SUBDIR + "/（成功 "
                    + result.exported + " 章）");
            Log.i(TAG, "Novel export completed format=" + format.extension
                    + " exported=" + result.exported
                    + " fetched=" + result.fetched
                    + " skipped=" + result.skipped
                    + " cleaned=" + result.cleaned
                    + " bytes=" + outputBytes
                    + " elapsedMs=" + elapsed);
        } catch (ExportCancelled ignored) {
            long elapsed = System.currentTimeMillis() - startedAt;
            int cleaned = result == null ? 0 : result.cleaned;
            String cancelMsg = cleaned > 0
                    ? "已取消（已清理临时缓存 " + cleaned + " 章）" : "已取消";
            updateState(new State(Stage.CANCELLED, cancelMsg, catalog, format,
                    result == null ? 0 : result.exported,
                    result == null ? 0 : result.fetched,
                    result == null ? 0 : result.skipped,
                    cleaned, 0, 0, "", elapsed));
            toast("已取消");
        } catch (ExportFailure error) {
            long elapsed = System.currentTimeMillis() - startedAt;
            updateState(new State(Stage.FAILED, error.getMessage(), catalog, format,
                    0, 0, result == null ? 0 : result.skipped,
                    result == null ? 0 : result.cleaned, 0, 0, "", elapsed));
            toast("导出失败：" + error.getMessage());
        } catch (Throwable error) {
            long elapsed = System.currentTimeMillis() - startedAt;
            Log.w(TAG, "Novel export failed: " + error.getClass().getSimpleName());
            updateState(new State(Stage.FAILED, "文件写入或缓存读取失败", catalog, format,
                    0, 0, 0, result == null ? 0 : result.cleaned, 0, 0, "", elapsed));
            toast("导出失败：文件写入或缓存读取失败");
        } finally {
            deleteQuietly(tempFile);
            cancelNotification();
            busy.set(false);
        }
    }

    private ExportTask buildTask(final ExportCatalog.Catalog catalog,
                               final ExportTask.Format format) {
        final Map<Long, Integer> preDownloadChapStates =
                new ConcurrentHashMap<Long, Integer>();
        ExportTask.ChapterLoader loader = new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) throws Exception {
                Object chapter = ChapterCacheAccess.load(chapId);
                String content = ChapterCacheAccess.contentOf(chapter);
                if (content == null || content.trim().isEmpty()) {
                    if (!preDownloadChapStates.containsKey(chapId)) {
                        Integer snapshot = ChapterCacheAccess.snapshotChapterDownloadState(chapId);
                        if (snapshot != null) {
                            preDownloadChapStates.put(chapId, snapshot);
                        }
                    }
                } else if (histogramLogged.compareAndSet(false, true)) {
                    Log.d(TAG, "Novel export sample tag names="
                            + TxtExportWriter.tagHistogram(content));
                }
                return content;
            }
        };
        ExportTask.ChapterDeleter deleter = new ExportTask.ChapterDeleter() {
            @Override
            public boolean delete(long chapId) throws Exception {
                boolean deleted = ChapterCacheAccess.canDelete()
                        && ChapterCacheAccess.delete(chapId);
                Integer snapshot = preDownloadChapStates.remove(chapId);
                if (deleted && snapshot != null) {
                    ChapterCacheAccess.restoreChapterDownloadState(chapId, snapshot);
                }
                return deleted;
            }
        };
        return new ExportTask(loader, currentFetcher(), deleter, new ExportTask.Cancellation() {
            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        }, new ExportTask.ProgressListener() {
            @Override
            public void onProgress(ExportTask.Progress progress) {
                onChapterProgress(catalog, format, progress);
            }
        });
    }

    private void onChapterProgress(ExportCatalog.Catalog catalog, ExportTask.Format format,
                                   ExportTask.Progress progress) {
        String message = progress.volumeTitle + " / " + progress.chapterTitle
                + "\n已导出 " + progress.exported + "（临时下载 " + progress.fetched + "）"
                + " / 已跳过 " + progress.skipped
                + "（" + progress.processed + "/" + progress.total + "）";
        updateState(new State(Stage.EXPORTING, message, catalog, format,
                progress.exported, progress.fetched, progress.skipped, 0,
                progress.processed, progress.total, "", 0L));
        long now = System.currentTimeMillis();
        if (now - lastNotificationAtMs >= 500L || progress.processed == progress.total) {
            lastNotificationAtMs = now;
            notifyProgress(format, progress.processed, progress.total,
                    progress.exported, progress.fetched, progress.skipped);
        }
    }

    private String publishToDownloads(Application app, File source, String fileName,
                                      ExportTask.Format format)
            throws IOException, ExportCancelled {
        if (Build.VERSION.SDK_INT >= 29) {
            ContentResolver resolver = app.getContentResolver();
            ContentValues values = new ContentValues();
            values.put(MediaStore.MediaColumns.DISPLAY_NAME, fileName);
            values.put(MediaStore.MediaColumns.MIME_TYPE, format.mimeType);
            values.put(MediaStore.MediaColumns.RELATIVE_PATH,
                    Environment.DIRECTORY_DOWNLOADS + "/" + DOWNLOAD_SUBDIR);
            values.put(MediaStore.MediaColumns.IS_PENDING, 1);
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri == null) {
                throw new IOException("MediaStore insert returned null");
            }
            boolean committed = false;
            try {
                copyFileToStream(source, resolver.openOutputStream(uri, "w"));
                checkCancelled();
                ContentValues done = new ContentValues();
                done.put(MediaStore.MediaColumns.IS_PENDING, 0);
                resolver.update(uri, done, null, null);
                committed = true;
                return queryDisplayName(resolver, uri, fileName);
            } finally {
                if (!committed) {
                    deletePartial(uri);
                }
            }
        }
        File extDownloads = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (extDownloads == null) {
            throw new IOException("External downloads directory unavailable");
        }
        File targetDir = new File(extDownloads, DOWNLOAD_SUBDIR);
        if (!targetDir.exists() && !targetDir.mkdirs()) {
            throw new IOException("Unable to create export directory");
        }
        File target = new File(targetDir, fileName);
        copyFileToStream(source, new FileOutputStream(target));
        return target.getName();
    }

    private void copyFileToStream(File source, OutputStream target)
            throws IOException, ExportCancelled {
        if (target == null) {
            throw new IOException("Null output stream");
        }
        byte[] buffer = new byte[32 * 1024];
        try (InputStream in = new BufferedInputStream(new FileInputStream(source));
             OutputStream out = new BufferedOutputStream(target)) {
            int read;
            while ((read = in.read(buffer)) >= 0) {
                checkCancelled();
                if (read > 0) {
                    out.write(buffer, 0, read);
                }
            }
            out.flush();
        }
    }

    private static String queryDisplayName(ContentResolver resolver, Uri uri, String fallback) {
        try (Cursor cursor = resolver.query(uri,
                new String[] {MediaStore.MediaColumns.DISPLAY_NAME}, null, null, null)) {
            if (cursor != null && cursor.moveToFirst()) {
                String value = cursor.getString(0);
                if (value != null && !value.trim().isEmpty()) {
                    return value.trim();
                }
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private String buildSummary(Application app, String savedName,
                                ExportTask.Result result, long elapsedMs) {
        String prefix = Build.VERSION.SDK_INT >= 29
                ? "Download/" + DOWNLOAD_SUBDIR + "/" + savedName
                : DOWNLOAD_SUBDIR + "/" + savedName;
        StringBuilder sb = new StringBuilder();
        sb.append("已保存至 ").append(prefix).append('\n')
                .append("成功 ").append(result.exported)
                .append(" / 其中临时下载 ").append(result.fetched)
                .append(" / 跳过 ").append(result.skipped)
                .append(" / 清除缓存 ").append(result.cleaned).append(" 章")
                .append(" / 用时 ")
                .append(String.format(Locale.CHINA, "%.1f", elapsedMs / 1000.0))
                .append(" 秒");
        if (!areNotificationsEnabled(app)) {
            sb.append("\n提示：系统通知未开启，后台导出结果将显示于此");
        }
        return sb.toString();
    }

    private static boolean areNotificationsEnabled(Application app) {
        try {
            NotificationManager manager = (NotificationManager) app.getSystemService(
                    Context.NOTIFICATION_SERVICE);
            return manager != null && manager.areNotificationsEnabled();
        } catch (Throwable ignored) {
            return true;
        }
    }

    private ChapterFetcher currentFetcher() {
        ChapterFetcher current = chapterFetcher;
        if (current != null) {
            return current;
        }
        synchronized (this) {
            if (chapterFetcher == null) {
                chapterFetcher = ChapterFetcher.resolveRuntime(application);
            }
            return chapterFetcher;
        }
    }

    private static File ensureTempDir(Application app) throws IOException {
        File dir = new File(app.getCacheDir(), TEMP_DIR_NAME);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new IOException("Unable to create temp directory");
        }
        return dir;
    }

    private static void cleanStaleTempFiles(Application app) {
        try {
            File dir = new File(app.getCacheDir(), TEMP_DIR_NAME);
            if (!dir.isDirectory()) {
                return;
            }
            File[] files = dir.listFiles();
            if (files == null) {
                return;
            }
            for (File file : files) {
                if (file.isFile()) {
                    deleteQuietly(file);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static void deleteQuietly(File file) {
        try {
            if (file != null && file.exists()) {
                file.delete();
            }
        } catch (Throwable ignored) {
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

    private void notifyProgress(ExportTask.Format format, int processed, int total,
                                int exported, int fetched, int skipped) {
        Notification.Builder builder = notificationBuilder();
        if (builder == null) {
            return;
        }
        builder.setContentTitle("小说导出（" + format.extension.toUpperCase(Locale.ROOT) + "）")
                .setContentText("已导出 " + exported + "（临时下载 " + fetched
                        + "）/ 已跳过 " + skipped)
                .setProgress(total, processed, false)
                .setOngoing(true)
                .setAutoCancel(false);
        post(builder);
    }

    private void notifyComplete(ExportTask.Format format, ExportTask.Result result) {
        Notification.Builder builder = notificationBuilder();
        if (builder == null) {
            return;
        }
        builder.setContentTitle("小说导出完成（" + format.extension.toUpperCase(Locale.ROOT) + "）")
                .setContentText("成功 " + result.exported + " / 临时下载 " + result.fetched
                        + " / 跳过 " + result.skipped)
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
                channel.setDescription("个人小说 TXT 与 EPUB 导出进度与结果");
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

    private static final class ExportCancelled extends Exception {
    }

    private static final class ExportFailure extends Exception {
        ExportFailure(String message) {
            super(message);
        }
    }
}
