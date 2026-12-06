package io.local.blbhook;

import android.app.Activity;
import android.app.Application;
import android.content.Intent;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import java.io.IOException;
import java.io.OutputStream;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicBoolean;

import io.local.blbhook.sfacg.HostTransport;
import io.local.blbhook.sfacg.MiniJson;
import io.local.blbhook.sfacg.SfClient;
import io.local.blbhook.sfacg.ShelfExport;
import io.local.blbhook.ui.Toasts;

public final class ShelfExportService {
    public enum Format {
        JSON("application/json", "json"),
        CSV("text/plain", "csv");

        final String mime;
        final String extension;

        Format(String mime, String extension) {
            this.mime = mime;
            this.extension = extension;
        }
    }

    public interface Listener {
        void onExportState(boolean busy, String message);
    }

    private static final int REQUEST_JSON = 0x4A31;
    private static final int REQUEST_CSV = 0x4A32;
    private static final long REQUEST_GAP_MS = 700L;
    private static final ZoneOffset UTC8 = ZoneOffset.ofHours(8);
    private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");
    private static final DateTimeFormatter EXPORT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final ShelfExportService INSTANCE = new ShelfExportService();

    private final ExecutorService worker = Executors.newSingleThreadExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable runnable) {
            Thread thread = new Thread(runnable, "BLBHook-ShelfExport");
            thread.setDaemon(true);
            return thread;
        }
    });
    private final Handler main = new Handler(Looper.getMainLooper());
    private final AtomicBoolean busy = new AtomicBoolean(false);
    private final AtomicBoolean cancelled = new AtomicBoolean(false);

    private volatile Application application;
    private volatile HostTransport transport;
    private volatile Listener listener;
    private volatile Format pendingFormat;
    private long lastRequestAtMs;

    private ShelfExportService() {
    }

    public static ShelfExportService get() {
        return INSTANCE;
    }

    public void initialize(Application app) {
        if (app == null) {
            return;
        }
        application = app;
        Prefs.init(app);
        if (transport != null) {
            return;
        }
        synchronized (this) {
            if (transport == null) {
                try {
                    transport = new HostTransport(app.getClassLoader(), null);
                } catch (Throwable error) {
                    Log.w("BLBHook", "Shelf export transport unavailable: "
                            + error.getClass().getSimpleName());
                }
            }
        }
    }

    public void setListener(Listener next) {
        listener = next;
    }

    public boolean isBusy() {
        return busy.get();
    }

    public void launch(Activity activity, Format format) {
        if (activity == null || format == null || activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        initialize(activity.getApplication());
        if (!busy.compareAndSet(false, true)) {
            toast("已有书架导出任务正在进行");
            return;
        }
        cancelled.set(false);
        pendingFormat = format;
        notifyState(true, "请选择书架清单保存位置");
        Intent intent = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);
        intent.setType(format.mime);
        intent.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
        intent.putExtra(Intent.EXTRA_TITLE, "菠萝包书架清单-"
                + OffsetDateTime.now(UTC8).format(FILE_TIME) + "." + format.extension);
        try {
            activity.startActivityForResult(intent,
                    format == Format.JSON ? REQUEST_JSON : REQUEST_CSV);
        } catch (Throwable error) {
            pendingFormat = null;
            busy.set(false);
            notifyState(false, "");
            toast("导出失败：无法打开系统文件选择器");
        }
    }

    public boolean handlesRequest(int requestCode) {
        return requestCode == REQUEST_JSON || requestCode == REQUEST_CSV;
    }

    public void onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (!handlesRequest(requestCode)) {
            return;
        }
        Format expected = requestCode == REQUEST_JSON ? Format.JSON : Format.CSV;
        Format format = pendingFormat;
        if (format == null) {
            return;
        }
        pendingFormat = null;
        Log.i("BLBHook", "Shelf export result accepted format=" + format + " result=" + resultCode);
        if (format != expected) {
            busy.set(false);
            notifyState(false, "");
            return;
        }
        Uri uri = data == null ? null : data.getData();
        if (resultCode != Activity.RESULT_OK || uri == null || cancelled.get()) {
            busy.set(false);
            notifyState(false, "");
            toast("已取消");
            return;
        }
        final Format activeFormat = format;
        worker.execute(new Runnable() {
            @Override
            public void run() {
                Log.i("BLBHook", "Shelf export worker started format=" + activeFormat);
                runExport(uri, activeFormat);
            }
        });
    }

    public void cancel() {
        if (busy.get()) {
            cancelled.set(true);
            notifyState(true, "正在取消…");
        }
    }

    private void runExport(Uri uri, Format format) {
        int count = 0;
        try {
            checkCancelled();
            if (transport == null) {
                throw new ExportFailure("网络错误");
            }
            notifyState(true, "正在读取书架分组…");
            Log.i("BLBHook", "Shelf export stage=pockets");
            String pockets = getJson(ShelfExport.POCKETS_PATH);
            notifyState(true, "正在读取阅读进度…");
            Log.i("BLBHook", "Shelf export stage=history");
            String history = getJson(ShelfExport.HISTORY_PATH);
            checkCancelled();
            notifyState(true, "正在合并书架与阅读进度…");
            List<ShelfExport.Book> books = ShelfExport.merge(pockets, history);
            Log.i("BLBHook", "Shelf export stage=merged rows=" + books.size());
            fillMissingTitlesAndAuthors(books);
            checkCancelled();
            count = books.size();
            Log.i("BLBHook", "Shelf export stage=write rows=" + count);
            notifyState(true, "正在写入 " + count + " 本…");
            byte[] bytes = format == Format.CSV ? ShelfExport.csvBytes(books)
                    : ShelfExport.json(books, OffsetDateTime.now(UTC8).format(EXPORT_TIME))
                            .getBytes(java.nio.charset.StandardCharsets.UTF_8);
            write(uri, bytes);
            checkCancelled();
            Log.i("BLBHook", "Shelf export completed format=" + format + " rows=" + count);
            toast("书架清单已导出：" + count + " 本（" + format + "）");
            notifyState(false, "");
        } catch (ExportCancelled ignored) {
            toast("已取消");
            notifyState(false, "");
        } catch (ExportFailure error) {
            toast("导出失败：" + error.getMessage());
            notifyState(false, "");
        } catch (Throwable error) {
            Log.w("BLBHook", "Shelf export failed: " + error.getClass().getSimpleName());
            toast("导出失败：网络错误");
            notifyState(false, "");
        } finally {
            busy.set(false);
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
        validateEnvelope(response.body());
        return response.body();
    }

    @SuppressWarnings("unchecked")
    private void validateEnvelope(String body) throws ExportFailure {
        Object parsed;
        try {
            parsed = MiniJson.parse(body);
        } catch (Throwable error) {
            throw new ExportFailure("网络错误");
        }
        if (!(parsed instanceof Map)) {
            throw new ExportFailure("网络错误");
        }
        Object data = ((Map<String, Object>) parsed).get("data");
        if (!(data instanceof List) && !(data instanceof Map)) {
            throw new ExportFailure("网络错误");
        }
        Object statusValue = ((Map<String, Object>) parsed).get("status");
        if (statusValue instanceof Map) {
            Object code = ((Map<?, ?>) statusValue).get("httpCode");
            if (code instanceof Number && ((Number) code).intValue() != 200) {
                int value = ((Number) code).intValue();
                throw new ExportFailure(value == 401 || value == 403 ? "未登录" : "网络错误");
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void fillMissingTitlesAndAuthors(List<ShelfExport.Book> books)
            throws ExportFailure, ExportCancelled {
        int missing = 0;
        for (ShelfExport.Book book : books) {
            checkCancelled();
            if (book.novelId.isEmpty() || (!book.title.isEmpty() && !book.author.isEmpty())) {
                continue;
            }
            missing++;
            Log.i("BLBHook", "Shelf export stage=detailFallback ordinal=" + missing);
            notifyState(true, "正在补充缺失的书籍信息…");
            String body = getJson("/novels/" + book.novelId);
            Object data = ((Map<String, Object>) MiniJson.parse(body)).get("data");
            if (data instanceof Map) {
                Map<String, Object> novel = (Map<String, Object>) data;
                if (book.title.isEmpty()) {
                    book.title = string(novel.get("novelName"));
                }
                if (book.author.isEmpty()) {
                    book.author = string(novel.get("authorName"));
                }
            }
        }
    }

    private void write(Uri uri, byte[] bytes) throws ExportFailure, ExportCancelled {
        checkCancelled();
        OutputStream output = null;
        try {
            output = application.getContentResolver().openOutputStream(uri, "w");
            if (output == null) {
                throw new IOException("null stream");
            }
            output.write(bytes);
            output.flush();
        } catch (Throwable error) {
            throw new ExportFailure("网络错误");
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    private void checkCancelled() throws ExportCancelled {
        if (cancelled.get()) {
            throw new ExportCancelled();
        }
    }

    private void notifyState(final boolean isBusy, final String message) {
        main.post(new Runnable() {
            @Override
            public void run() {
                Listener current = listener;
                if (current != null) {
                    current.onExportState(isBusy, message);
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

    private static String string(Object value) {
        return value == null ? "" : String.valueOf(value);
    }

    private static final class ExportCancelled extends Exception {
    }

    private static final class ExportFailure extends Exception {
        ExportFailure(String message) {
            super(message);
        }
    }
}
