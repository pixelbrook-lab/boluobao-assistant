package io.local.blbhook.probe;

import android.app.Activity;
import android.app.Application;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.ContextWrapper;
import android.content.Intent;
import android.content.ServiceConnection;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RecordingCanvas;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.Layout;
import android.text.StaticLayout;
import android.text.TextPaint;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import dalvik.system.BaseDexClassLoader;
import dalvik.system.DexFile;
import io.github.libxposed.api.XposedModule;
import io.local.blbhook.HostHooks;
import io.local.blbhook.sfacg.MiniJson;

public final class ChapterProbe {
    public static final boolean ENABLED = false;

    private static final String TAG = "BLBHook";
    private static final String API_HOST = "api.sfacg.com";
    private static final long PEEK_CAP_BYTES = 4L * 1024L * 1024L;
    private static final int MAX_VIEW_DEPTH = 16;
    private static final int MAX_VIEWS = 6000;
    private static final int MAX_FONT_EVENTS = 100;
    private static final int MAX_RUNTIME_TEXT_EVENTS = 25;
    private static final int MAX_LAYOUT_EVENTS = 5;
    private static final int MAX_DRAW_STACK_EVENTS = 40;
    private static final int MAX_PAINT_EVENTS = 200;
    private static final int MAX_DECODE_CLASSES = 400;
    private static final int MAX_ACCESS_HOOKS = 120;
    private static final int MAX_REFLECTION_LINES = 150;
    private static final int MAX_CC_REFLECTION_LINES = 80;
    private static final int MAX_CC_EVENTS = 60;
    private static final int MAX_PRODUCER_CLASSES = 6;
    private static final int MAX_PRODUCER_METHOD_LINES = 120;
    private static final int MAX_LOADER_HOOKS = 20;
    private static final int MAX_LOADER_EVENTS_PER_METHOD = 6;
    private static final int MAX_FETCH_HOOKS = 100;
    private static final int MAX_FETCH_EVENTS_PER_METHOD = 8;
    private static final int MAX_LVM_REFLECTION_LINES = 150;
    private static final int MAX_LVM_HOOKS = 15;
    private static final int MAX_DL_METHOD_LINES = 400;
    private static final int MAX_DL_HOOKS = 200;
    private static final int MAX_DL_EVENTS_PER_METHOD = 12;
    private static final int MAX_DL_NET_CALL_EVENTS = 16;
    private static final long READER_WINDOW_MS = 25000L;
    private static final long DOWNLOAD_WINDOW_MS = 120000L;
    private static final String[] MANIFEST_DOWNLOAD_SERVICES = {
            "com.liulishuo.filedownloader.services.FileDownloadService$SharedMainProcessService",
            "com.liulishuo.filedownloader.services.FileDownloadService$SeparateProcessService",
            "com.anythink.china.common.service.ApkDownloadService",
            "com.beizi.ad.DownloadService",
            "com.beizi.fusion.asnp.adn.ad.download.service.DownloadService",
            "cj.mobile.fw.download.DownloadService",
            "cj.mobile.szy.base.services.ApkDownloadService",
            "com.smartdigimkt.dlopt.common.service.ApkDownloadService",
            "com.qq.e.comm.DownloadService",
            "com.ss.android.socialbase.appdownloader.DownloadHandlerService",
            "com.ss.android.socialbase.downloader.downloader.IndependentProcessDownloadService",
            "com.ss.android.socialbase.downloader.notification.DownloadNotificationService",
            "com.ss.android.socialbase.downloader.downloader.DownloadService",
            "com.ss.android.socialbase.downloader.impls.DownloadHandleService",
            "com.ss.android.socialbase.downloader.downloader.SqlDownloadCacheService",
            "com.ja.adx.qiming.biz.download.service.DownloadNoticeService",
            "com.fl.saas.adx.base.download.DownloadService",
            "com.sf.ui.my.novel.manage.SynchronizationService"
    };
    private static final String[] MANIFEST_DOWNLOAD_ACTIVITIES = {
            "com.sf.ui.novel.reader.download.DelNovelDownloadActivity",
            "com.sf.ui.novel.reader.download.ReaderDownloadActivity",
            "com.sf.ui.novel.reader.onekeycache.ReaderOneKeyCacheActivity",
            "com.sf.ui.novel.download.DownloadActivity",
            "com.sf.ui.album.download.AlbumChapterManageActivity",
            "com.sf.ui.album.download.AlbumChapterManageActivity2",
            "com.dy.sf.ui.novel.download.DownloadActivity",
            "com.dy.sf.ui.chat.novel.download.ChatNovelDownloadActivity",
            "com.dy.sf.ui.chat.novel.download.DelNovelDownloadActivity",
            "com.dy.sf.ui.chat.novel.download.ReaderDownloadActivity",
            "com.dy.sf.ui.chat.novel.download.ReaderOneKeyCacheActivity",
            "com.beizi.ad.internal.activity.DownloadAppInfoActivity",
            "com.beizi.ad.internal.activity.BeiZiDownloadDialogActivity",
            "com.beizi.fusion.asnp.adn.ad.widget.activity.ASNPDownloadPromptActivity",
            "cj.mobile.fw.component.dialogs.DownloadAppDialog",
            "cj.mobile.blk.base.view.AdDownloadDetailDialog",
            "com.ss.android.downloadlib.addownload.compliance.AppPrivacyPolicyActivity",
            "com.ss.android.downloadlib.addownload.compliance.AppDetailInfoActivity",
            "com.ss.android.downloadlib.activity.TTDelegateActivity",
            "com.ss.android.downloadlib.activity.JumpKllkActivity",
            "com.ss.android.socialbase.appdownloader.view.DownloadTaskDeleteActivity",
            "com.ss.android.socialbase.appdownloader.view.JumpUnknownSourceActivity",
            "cn.vlion.ad.inland.ad.view.dialog.VlionDownloadHoldDialogActivity",
            "cn.vlion.ad.inland.ad.view.dialog.VlionDownloadSecondConfirmActivity",
            "com.ja.adx.qiming.ad.activity.AdDownloadDetailActivity",
            "com.ja.adx.qiming.ad.activity.LandscapeAdDownloadDetailActivity",
            "com.ja.adx.qiming.ad.activity.DownloadListActivity"
    };
    private static final String[] MANIFEST_DOWNLOAD_RECEIVERS = {
            "cj.mobile.blk.base.common.DownloadAPK$NotificationActionReceiver",
            "com.ss.android.downloadlib.core.download.DownloadReceiver",
            "com.fl.saas.adx.base.download.DownloadActionReceiver"
    };
    private static final Pattern CHAP_PATH = Pattern.compile("^/Chaps/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern ACCESS_METHOD = Pattern.compile(
            "(?i).*(content|chapter|chap|decrypt|decode|text|novel).*");
    private static final Pattern CONTENT_SETTER = Pattern.compile(
            "(?i)(?:set.*(?:content|text)|^setContent$)");
    private static final Pattern CHAPTER_ID_FIELD = Pattern.compile(
            "(?i).*(?:chap|chapter).*id.*");
    private static final String[] DECODE_PREFIXES = {
            "com.sf.green", "com.sf.sfdata", "com.sf.data", "com.sf.cache",
            "com.sf.orm", "com.sf.util.security", "com.sf.security"
    };
    private static final String[] DECODE_SIMPLE_MARKERS = {
            "Decrypt", "Cipher", "Crypt", "ContentDao", "ChapterDao", "ChapContent",
            "ChapterContent"
    };
    private static final String[] LAYOUT_MEMBER_MARKERS = {
            "font", "Font", "size", "Size", "typeface", "Typeface",
            "refresh", "reload", "load", "chapter", "Chapter", "page", "Page",
            "layout", "Layout", "invalidate", "repaint", "setting", "Setting",
            "paint", "Paint"
    };
    private static final Pattern SHELF_PATH = Pattern.compile("^/user/(Pockets|NovelViews)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE_FILE = Pattern.compile("(?i)^.+\\.(jpg|jpeg|png|webp|gif|avif|bmp|heic|heif)$");
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object FONT_LOCK = new Object();
    private static final Set<String> LOGGED_FONT_EVENTS = new HashSet<String>();
    private static final Map<Typeface, String> TYPEFACE_SOURCES = new IdentityHashMap<Typeface, String>();
    private static final Map<Typeface.Builder, String> BUILDER_SOURCES = new IdentityHashMap<Typeface.Builder, String>();
    private static final Map<String, Integer> DRAW_HOOK_COUNTS = new LinkedHashMap<String, Integer>();
    private static final Object CANVAS_HOOK_LOCK = new Object();
    private static final Set<String> HOOKED_CANVAS_CLASSES = new HashSet<String>();
    private static final AtomicBoolean CANVAS_PROBE_LOGGED = new AtomicBoolean(false);
    private static final TextLayoutCensus TEXT_LAYOUT_CENSUS = new TextLayoutCensus();
    private static final Set<String> REFLECTION_HOST_CLASSES = new LinkedHashSet<String>();
    private static final AtomicBoolean DECODE_STARTED = new AtomicBoolean(false);
    private static final AtomicBoolean REFLECTION_DUMPED = new AtomicBoolean(false);
    private static final AtomicBoolean CC_STRUCTURE_DUMPED = new AtomicBoolean(false);
    private static final AtomicBoolean FONT_SWAP_USED = new AtomicBoolean(false);
    private static final Object EXPORT_LOADER_LOCK = new Object();
    private static final Set<String> PRODUCER_CLASSES = new LinkedHashSet<String>();
    private static final Map<String, Integer> LOADER_EVENT_COUNTS = new LinkedHashMap<String, Integer>();
    private static final Set<String> FETCH_HOOKED_CLASSES = new HashSet<String>();
    private static final Map<String, Integer> FETCH_EVENT_COUNTS = new LinkedHashMap<String, Integer>();
    private static final Object DL_LOCK = new Object();
    private static final AtomicInteger PROBE9_HOOK_SEQ = new AtomicInteger(0);
    private static final Set<String> DL_LIFECYCLE_HOOKED = new HashSet<String>();
    private static final Set<String> DL_DUMPED_CLASSES = new HashSet<String>();
    private static final Set<String> DL_HOOKED_CLASSES = new HashSet<String>();
    private static final Map<String, Integer> DL_CALL_COUNTS = new LinkedHashMap<String, Integer>();
    private static final Set<String> DL_NET_API_LOGGED = new HashSet<String>();
    private static final Set<Integer> DL_SEEN_DAO_INSTANCES = new HashSet<Integer>();
    private static final String[] DL_STRUCT_TARGETS = {
            "ba0.g0",
            "ba0.c0",
            "ja0.g",
            "ja0.a",
            "ja0.o",
            "ga0.b"
    };
    private static int dlRetrofitEvents;
    private static final ThreadLocal<Integer> CTX_HOOK_DEPTH = new ThreadLocal<Integer>();
    private static final Object DL_NET_LOCK = new Object();
    private static final Set<String> DL_NET_AUTO_ORDERS = new TreeSet<String>();
    private static final Set<Integer> DL_NET_CODES = new TreeSet<Integer>();
    private static int dlMethodLinesDumped;
    private static int dlHooksInstalled;
    private static int dlNetCallEvents;
    private static long dlNetWindowCount;
    private static long dlNetTotalCount;
    private static long dlNetMinBytes = Long.MAX_VALUE;
    private static long dlNetMaxBytes = -1L;
    private static long dlNetSumBytes;
    private static long dlNetLastHitMs;
    private static boolean dlNetWasActive;
    private static volatile long downloadWindowUntilMs;
    private static volatile long observedDetailNovelId;
    private static volatile Object chapterContentDaoInstance;
    private static volatile Method chapterContentDaoCountMethod;
    private static volatile Method chapterContentDaoCountNovelMethod;
    private static ScheduledExecutorService dlNetScheduler;
    private static volatile XposedModule probeModule;
    private static volatile Class<?> chapterContentType;
    private static volatile String layoutViewModelClassName;
    private static volatile WeakReference<Object> layoutViewModelInstance =
            new WeakReference<Object>(null);
    private static volatile WeakReference<Object> chapterLoaderInstance =
            new WeakReference<Object>(null);
    private static int ccEvents;
    private static int loaderHooks;
    private static int fetchHooks;
    private static int lvmHooks;
    private static boolean lvmInstanceLogged;
    private static final ThreadLocal<Boolean> INTERNAL_TYPEFACE_MUTATION = new ThreadLocal<Boolean>();
    private static volatile Application probeApplication;
    private static volatile ClassLoader hostClassLoader;
    private static volatile String fetchLoaderClassName;
    private static volatile String fetchCreatorClassName;
    private static volatile WeakReference<Activity> resumedReader = new WeakReference<Activity>(null);
    private static volatile ReaderSession activeReaderSession;
    private static volatile long shelfTraceUntilMs;

    private ChapterProbe() {
    }

    public static void install(XposedModule module, Application application) {
        if (!ENABLED || module == null || application == null
                || !INSTALLED.compareAndSet(false, true)) {
            return;
        }
        String network = "failed";
        String reader = "failed";
        String fonts = "failed";
        String draw = "failed";
        String runtimeCanvas = "failed";
        String textLayout = "failed";
        String paints = "failed";
        String measures = "failed";
        String decode = "failed";
        String exportLoader = "failed";
        String download = "failed";
        probeApplication = application;
        probeModule = module;
        hostClassLoader = application.getClassLoader();
        try {
            network = installNetwork(module, application.getClassLoader());
        } catch (Throwable error) {
            safeError("network hook failed", error);
        }
        try {
            reader = installReader(module);
        } catch (Throwable error) {
            safeError("reader hook failed", error);
        }
        try {
            fonts = installFontHooks(module);
        } catch (Throwable error) {
            safeError("font hook failed", error);
        }
        try {
            draw = installDrawHooks(module);
        } catch (Throwable error) {
            safeError("draw hook failed", error);
        }
        try {
            runtimeCanvas = installRuntimeCanvasHooks(module, application.getClassLoader());
        } catch (Throwable error) {
            safeError("runtime canvas hook failed", error);
        }
        try {
            textLayout = installTextLayoutHooks(module);
        } catch (Throwable error) {
            safeError("text layout hook failed", error);
        }
        try {
            paints = installPaintHooks(module);
        } catch (Throwable error) {
            safeError("paint hook failed", error);
        }
        try {
            measures = installMeasureHooks(module);
        } catch (Throwable error) {
            safeError("measure hook failed", error);
        }
        try {
            decode = installDecodeHooks(module, application);
        } catch (Throwable error) {
            safeError("decode hook failed", error);
        }
        try {
            exportLoader = prepareChapterContentProbe(module, application.getClassLoader());
        } catch (Throwable error) {
            safeError("chapter content producer hook failed", error);
        }
        try {
            download = installDownloadProbe(module, application);
        } catch (Throwable error) {
            safeError("download probe failed", error);
        }
        Log.i(TAG, "[CHAP-PROBE] hooks installed network=" + network
                + " reader=" + reader + " fonts=" + fonts + " draw=" + draw
                + " runtimeCanvas=" + runtimeCanvas + " textLayout=" + textLayout
                + " paints=" + paints + " measures=" + measures + " decode=" + decode
                + " exportLoader=" + exportLoader + " download=" + download);
    }

    private static String installNetwork(XposedModule module, ClassLoader loader) throws Exception {
        Class<?> interceptorType;
        try {
            interceptorType = Class.forName("okhttp3.internal.http.CallServerInterceptor", false, loader);
        } catch (ClassNotFoundException missing) {
            interceptorType = Class.forName("okhttp3.internal.http.BridgeInterceptor", false, loader);
        }
        Class<?> chainType = Class.forName("okhttp3.Interceptor$Chain", false, loader);
        Method intercept = interceptorType.getDeclaredMethod("intercept", chainType);
        module.hook(intercept).setId("blbhook-chapter-probe-network").intercept(chain -> {
            Object result = chain.proceed();
            try {
                inspectResponse(result);
            } catch (Throwable error) {
                safeError("response observation failed", error);
            }
            return result;
        });
        return interceptorType.getName();
    }

    private static void inspectResponse(Object response) throws Exception {
        if (response == null) {
            return;
        }
        Object request = response.getClass().getMethod("request").invoke(response);
        if (request == null) {
            return;
        }
        Object url = request.getClass().getMethod("url").invoke(request);
        if (url == null) {
            return;
        }
        URI uri = URI.create(String.valueOf(url));
        observeDownloadResponse(response, uri);
        if (isReaderWindowActive()) {
            inspectTracedResponse(response, uri);
        }
        if (!API_HOST.equals(uri.getHost())) {
            return;
        }
        String path = uri.getPath();
        long now = System.currentTimeMillis();
        if ("/user/Pockets".equalsIgnoreCase(path)) {
            shelfTraceUntilMs = now + 15_000L;
        }
        if (now <= shelfTraceUntilMs) {
            Log.i(TAG, "[SHELF-PATH] " + safeRequestTarget(URI.create(uri.getRawPath())));
        }
        Matcher chapterMatcher = path == null ? null : CHAP_PATH.matcher(path);
        Matcher shelfMatcher = path == null ? null : SHELF_PATH.matcher(path);
        boolean isChapter = chapterMatcher != null && chapterMatcher.find();
        boolean isShelf = !isChapter && shelfMatcher != null && shelfMatcher.find();
        if (!isChapter && !isShelf) {
            return;
        }
        if (isChapter && !isReaderWindowActive()) {
            return;
        }
        Object peeked = response.getClass().getMethod("peekBody", long.class)
                .invoke(response, PEEK_CAP_BYTES);
        String body = (String) peeked.getClass().getMethod("string").invoke(peeked);
        int code = ((Number) response.getClass().getMethod("code").invoke(response)).intValue();
        int bytes = body.getBytes(StandardCharsets.UTF_8).length;
        if (isChapter) {
            String id = chapterMatcher.group(1);
            Log.i(TAG, "[CHAP-PROBE] path=/Chaps/" + maskId(id) + " http=" + code + " bytes=" + bytes);
            inspectChapterJson(body);
        } else {
            String rawQuery = uri.getRawQuery();
            String safeFlag = "absent";
            if (rawQuery != null && rawQuery.startsWith("withUnreadCount")) {
                String value = rawQuery.contains("=") ? rawQuery.split("=", 2)[1] : "";
                if (value.isEmpty() || "true".equals(value) || "false".equals(value)) {
                    safeFlag = value.isEmpty() ? "empty" : value;
                }
            }
            String safeExpand = "absent";
            if (rawQuery != null && rawQuery.startsWith("expand")) {
                int equals = rawQuery.indexOf('=');
                String value = equals >= 0 ? rawQuery.substring(equals + 1) : "";
                if (value.isEmpty() || value.matches("[A-Za-z,._-]{1,200}")) {
                    safeExpand = value.isEmpty() ? "empty" : value;
                }
            }
            if ("/user/Pockets".equalsIgnoreCase(path)) {
                safeExpand += " raw=" + (rawQuery == null ? "null" : "len" + rawQuery.length());
            }
            Log.i(TAG, "[SHELF-PROBE] path=/user/" + shelfMatcher.group(1)
                    + " query=" + safeRequestTarget(uri) + " unreadFlag=" + safeFlag
                    + " expand=" + safeExpand + " http=" + code + " bytes=" + bytes);
            for (String line : shelfSchemaLines(body)) {
                Log.i(TAG, line);
            }
        }
    }

    private static void inspectTracedResponse(Object response, URI uri) throws Exception {
        String path = uri.getPath();
        if (path != null && CHAP_PATH.matcher(path).find()) {
            Log.i(TAG, "[FETCH-PROBE] " + autoOrderTrace(uri.toString()));
        }
        int code = ((Number) response.getClass().getMethod("code").invoke(response)).intValue();
        String contentType = (String) response.getClass().getMethod("header", String.class)
                .invoke(response, "Content-Type");
        Log.i(TAG, "[NET-PROBE] host=" + String.valueOf(uri.getHost())
                + " path=" + safeRequestTarget(uri)
                + " http=" + code + " bytes=" + responseByteLength(response)
                + " type=" + safeContentType(contentType));
    }

    private static long responseByteLength(Object response) throws Exception {
        String header = (String) response.getClass().getMethod("header", String.class)
                .invoke(response, "Content-Length");
        if (header != null) {
            try {
                long value = Long.parseLong(header);
                if (value >= 0) {
                    return value;
                }
            } catch (NumberFormatException ignored) {
            }
        }
        Object peeked = response.getClass().getMethod("peekBody", long.class)
                .invoke(response, PEEK_CAP_BYTES);
        Object length = peeked.getClass().getMethod("contentLength").invoke(peeked);
        return length instanceof Number ? ((Number) length).longValue() : -1L;
    }

    private static String safeContentType(String value) {
        if (value == null) {
            return "none";
        }
        String type = value.split(";", 2)[0].trim();
        return type.matches("[A-Za-z0-9!#$&^_.+-]+/[A-Za-z0-9!#$&^_.+-]+") ? type : "other";
    }

    public static String safeRequestTarget(String url) {
        try {
            return safeRequestTarget(URI.create(url));
        } catch (Throwable error) {
            return "<invalid-uri>";
        }
    }

    public static String autoOrderTrace(String url) {
        String autoOrder = "absent";
        StringBuilder keys = new StringBuilder("[");
        try {
            String rawQuery = URI.create(url).getRawQuery();
            if (rawQuery != null) {
                for (String part : rawQuery.split("&")) {
                    String[] pair = part.split("=", 2);
                    String key = safeQueryKey(pair[0]);
                    if (key.isEmpty()) {
                        continue;
                    }
                    if (keys.length() > 1) {
                        keys.append(',');
                    }
                    keys.append(key);
                    if ("autoOrder".equals(key)) {
                        String value = pair.length == 2 ? pair[1] : "";
                        autoOrder = "true".equals(value) || "false".equals(value)
                                ? value : "other";
                    }
                }
            }
        } catch (Throwable error) {
            return "autoOrder=unknown queryKeys=[]";
        }
        return "autoOrder=" + autoOrder + " queryKeys=" + keys.append(']');
    }

    public static String safeExpandParam(URI uri) {
        if (uri == null) {
            return "expand=absent";
        }
        String query = uri.getQuery();
        if (query == null || query.isEmpty()) {
            return "expand=absent";
        }
        for (String part : query.split("&")) {
            String[] pair = part.split("=", 2);
            if ("expand".equals(pair[0])) {
                String raw = pair.length == 2 ? pair[1] : "";
                StringBuilder safe = new StringBuilder();
                for (int i = 0; i < raw.length(); i++) {
                    char ch = raw.charAt(i);
                    if ((ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z')
                            || (ch >= '0' && ch <= '9') || ch == ',' || ch == '.'
                            || ch == '_' || ch == '-') {
                        safe.append(ch);
                    }
                }
                return "expand=" + (safe.length() == 0 ? "<empty>" : safe.toString());
            }
        }
        return "expand=absent";
    }

    private static String safeRequestTarget(URI uri) {
        String rawPath = uri.getRawPath();
        StringBuilder out = new StringBuilder();
        if (rawPath == null || rawPath.isEmpty()) {
            out.append('/');
        } else {
            String[] segments = rawPath.split("/", -1);
            for (int i = 0; i < segments.length; i++) {
                if (i > 0) {
                    out.append('/');
                }
                out.append(safePathSegment(segments[i]));
            }
        }
        String rawQuery = uri.getRawQuery();
        if (rawQuery != null) {
            StringBuilder keys = new StringBuilder();
            for (String part : rawQuery.split("&")) {
                String key = part.split("=", 2)[0];
                if (key.isEmpty()) {
                    continue;
                }
                if (keys.length() > 0) {
                    keys.append('&');
                }
                keys.append(safeQueryKey(key));
            }
            if (keys.length() > 0) {
                out.append('?').append(keys);
            }
        }
        return out.toString();
    }

    private static String safePathSegment(String segment) {
        if (segment.isEmpty()) {
            return segment;
        }
        Matcher image = IMAGE_FILE.matcher(segment);
        if (image.matches()) {
            int dot = segment.lastIndexOf('.');
            return "<image>." + segment.substring(dot + 1);
        }
        for (int i = 0; i < segment.length(); i++) {
            char c = segment.charAt(i);
            if (c == '%' || c < 0x20 || c > 0x7E) {
                return "<segment>";
            }
        }
        return maskNumericRuns(segment);
    }

    private static String maskNumericRuns(String value) {
        StringBuilder out = new StringBuilder();
        int i = 0;
        while (i < value.length()) {
            if (value.charAt(i) < '0' || value.charAt(i) > '9') {
                out.append(value.charAt(i++));
                continue;
            }
            int end = i + 1;
            while (end < value.length() && value.charAt(end) >= '0' && value.charAt(end) <= '9') {
                end++;
            }
            if (end - i >= 4) {
                out.append(value, i, i + 3).append('…').append(value, end - 2, end);
            } else {
                out.append(value, i, end);
            }
            i = end;
        }
        return out.toString();
    }

    private static String safeQueryKey(String key) {
        String safe = key.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        return safe.length() <= 64 ? safe : safe.substring(0, 64);
    }

    private static void inspectChapterJson(String body) {
        for (String line : chapterSchemaLines(body)) {
            Log.i(TAG, line);
        }
    }

    public static List<String> chapterSchemaLines(String body) {
        List<String> lines = new ArrayList<String>();
        Object parsed = MiniJson.parse(body);
        if (!(parsed instanceof Map)) {
            lines.add("[CHAP-PROBE] jsonRoot=" + typeName(parsed));
            return lines;
        }
        Map<?, ?> root = (Map<?, ?>) parsed;
        StringBuilder keys = new StringBuilder("[CHAP-PROBE] keys=[");
        appendKeyNames(keys, root);
        keys.append(']');
        lines.add(keys.toString());

        boolean wrapped = root.containsKey("status") && root.get("data") instanceof Map;
        Map<?, ?> source = wrapped ? (Map<?, ?>) root.get("data") : root;
        String prefix = wrapped ? "data" : "root";
        Object charCount = source.get("charCount");
        if (charCount instanceof Number) {
            lines.add("[CHAP-PROBE] charCount=" + ((Number) charCount).longValue());
        } else if (charCount instanceof String
                && ((String) charCount).matches("[0-9]{1,18}")) {
            lines.add("[CHAP-PROBE] charCount=" + Long.parseLong((String) charCount));
        }
        if (wrapped) {
            StringBuilder dataKeys = new StringBuilder("[CHAP-PROBE] data.keys=[");
            appendKeyNames(dataKeys, source);
            dataKeys.append(']');
            lines.add(dataKeys.toString());
            for (Map.Entry<?, ?> entry : source.entrySet()) {
                lines.add("[CHAP-PROBE] data.field key=" + String.valueOf(entry.getKey())
                        + " type=" + typeName(entry.getValue()));
            }
        }

        Object expandValue = source.get("expand");
        Map<?, ?> expand = expandValue instanceof Map ? (Map<?, ?>) expandValue : null;
        StringBuilder fields = new StringBuilder("[CHAP-PROBE] fields");
        appendField(fields, prefix + ".expand", source, "expand", true);
        appendField(fields, prefix + ".content", source, "content", true);
        appendField(fields, prefix + ".expand.content", expand, "content", expand != null);
        appendField(fields, prefix + ".isContentEncrypted", source, "isContentEncrypted", true);
        appendField(fields, prefix + ".expand.isContentEncrypted", expand, "isContentEncrypted", expand != null);
        appendField(fields, prefix + ".paragraphs", source, "paragraphs", true);
        appendField(fields, prefix + ".expand.paragraphs", expand, "paragraphs", expand != null);
        appendField(fields, prefix + ".title", source, "title", true);
        lines.add(fields.toString());

        StringBuilder ids = new StringBuilder("[CHAP-PROBE] ids");
        appendId(ids, prefix + ".chapId", source, "chapId");
        appendId(ids, prefix + ".novelId", source, "novelId");
        appendId(ids, prefix + ".volumeId", source, "volumeId");
        lines.add(ids.toString());

        String directContent = source.get("content") instanceof String
                ? (String) source.get("content") : null;
        String expandContent = expand != null && expand.get("content") instanceof String
                ? (String) expand.get("content") : null;
        if (directContent != null && directContent.length() > 0) {
            lines.add("[CHAP-PROBE] histogram source=" + prefix + ".content "
                    + rangeHistogram(directContent));
        }
        if (expandContent != null && expandContent.length() > 0) {
            lines.add("[CHAP-PROBE] histogram source=" + prefix + ".expand.content "
                    + rangeHistogram(expandContent));
        }
        StringBuilder concatenated = new StringBuilder();
        if (directContent != null) {
            concatenated.append(directContent);
        }
        if (expandContent != null) {
            concatenated.append(expandContent);
        }
        if (concatenated.length() > 0) {
            lines.add("[CHAP-PROBE] histogram source=" + prefix + ".content+"
                    + prefix + ".expand.content " + rangeHistogram(concatenated.toString()));
        }
        return lines;
    }

    public static List<String> shelfSchemaLines(String body) {
        List<String> lines = new ArrayList<String>();
        Object parsed = MiniJson.parse(body);
        if (!(parsed instanceof Map)) {
            lines.add("[SHELF-PROBE] jsonRoot=" + typeName(parsed));
            return lines;
        }
        Map<?, ?> root = (Map<?, ?>) parsed;
        StringBuilder rootKeys = new StringBuilder("[SHELF-PROBE] keys=[");
        appendKeyNames(rootKeys, root);
        rootKeys.append(']');
        lines.add(rootKeys.toString());

        boolean dataPresent = root.containsKey("data");
        Object data = dataPresent ? root.get("data") : null;
        lines.add("[SHELF-PROBE] data.present=" + dataPresent + " data.type=" + typeName(data));
        if (data instanceof Map) {
            Map<?, ?> dataMap = (Map<?, ?>) data;
            for (Object keyObject : dataMap.keySet()) {
                String key = String.valueOf(keyObject);
                lines.add("[SHELF-PROBE] data.field key=" + key
                        + " type=" + typeName(dataMap.get(key)));
            }
            for (Map.Entry<?, ?> entry : dataMap.entrySet()) {
                if (entry.getValue() instanceof List) {
                    appendArraySchema(lines, "data." + String.valueOf(entry.getKey()),
                            (List<?>) entry.getValue());
                }
            }
        } else if (data instanceof List) {
            appendArraySchema(lines, "data", (List<?>) data);
            appendPocketExpansions(lines, (List<?>) data);
        }
        return lines;
    }

    private static void appendPocketExpansions(List<String> lines, List<?> pockets) {
        for (int i = 0; i < pockets.size(); i++) {
            Object pocket = pockets.get(i);
            if (!(pocket instanceof Map)) {
                continue;
            }
            Object expand = ((Map<?, ?>) pocket).get("expand");
            if (!(expand instanceof Map)) {
                continue;
            }
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) expand).entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                String label = "data[" + i + "].expand." + key;
                lines.add("[SHELF-PROBE] " + label + ".type=" + typeName(value));
                if (value instanceof List) {
                    appendArraySchema(lines, label, (List<?>) value);
                }
            }
        }
    }

    private static void appendKeyNames(StringBuilder out, Map<?, ?> map) {
        boolean first = true;
        for (Object key : map.keySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(String.valueOf(key));
        }
    }

    private static void appendArraySchema(List<String> lines, String label, List<?> items) {
        lines.add("[SHELF-PROBE] " + label + ".count=" + items.size());
        if (items.isEmpty()) {
            return;
        }
        Object first = items.get(0);
        lines.add("[SHELF-PROBE] " + label + ".first.type=" + typeName(first));
        if (!(first instanceof Map)) {
            return;
        }
        Map<?, ?> firstMap = (Map<?, ?>) first;
        for (Map.Entry<?, ?> entry : firstMap.entrySet()) {
            String key = String.valueOf(entry.getKey());
            Object value = entry.getValue();
            StringBuilder field = new StringBuilder("[SHELF-PROBE] ")
                    .append(label).append(".first key=").append(key)
                    .append(" type=").append(typeName(value));
            if (value instanceof String) {
                String string = (String) value;
                field.append(" stringLength=").append(string.length());
                if (isProgressField(key)) {
                    field.append(" raw=").append(truncateRaw(string));
                }
            } else if (value instanceof Number) {
                field.append(" masked=").append(maskShelfNumber((Number) value));
            } else if (value instanceof Boolean) {
                field.append(" value=").append(value);
            }
            lines.add(field.toString());
        }
        Object expand = firstMap.get("expand");
        if (expand instanceof Map) {
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) expand).entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object value = entry.getValue();
                lines.add("[SHELF-PROBE] " + label + ".first.expand key=" + key
                        + " type=" + typeName(value));
                if (value instanceof List) {
                    appendArraySchema(lines, label + ".first.expand." + key, (List<?>) value);
                }
            }
        }
    }

    private static boolean isProgressField(String key) {
        return key.contains("time") || key.contains("Time") || key.contains("date")
                || key.contains("progress") || key.contains("record")
                || (key.contains("chapter") && key.contains("Id"));
    }

    private static String truncateRaw(String value) {
        String safe = value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        return safe.length() <= 40 ? safe : safe.substring(0, 40);
    }

    private static String maskShelfNumber(Number value) {
        String text = String.valueOf(value);
        StringBuilder masked = new StringBuilder();
        if (text.startsWith("-")) {
            masked.append('-');
        }
        int digits = 0;
        for (int i = 0; i < text.length() && digits < 2; i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                masked.append(c);
                digits++;
            }
        }
        return masked.append('…').toString();
    }

    private static void appendField(StringBuilder out, String label, Map<?, ?> map, String key,
            boolean parentPresent) {
        boolean present = parentPresent && map != null && map.containsKey(key);
        Object value = present ? map.get(key) : null;
        out.append(' ').append(label).append(".present=").append(present);
        if (!present) {
            return;
        }
        out.append(' ').append(label).append(".type=").append(typeName(value));
        if (value instanceof String || value instanceof List) {
            int length = value instanceof String
                    ? ((String) value).length() : ((List<?>) value).size();
            out.append(' ').append(label).append(".length=").append(length);
        }
        if (value instanceof Boolean) {
            out.append(' ').append(label).append(".value=").append(value);
        }
    }

    private static void appendId(StringBuilder out, String label, Map<?, ?> map, String key) {
        boolean present = map.containsKey(key);
        Object value = present ? map.get(key) : null;
        out.append(' ').append(label).append(".present=").append(present);
        if (present) {
            out.append(' ').append(label).append(".type=").append(typeName(value));
        }
        String string = value instanceof String ? (String) value : null;
        if (value instanceof Number || (string != null && string.matches("-?\\d+"))) {
            out.append(' ').append(label).append(".value=").append(maskId(String.valueOf(value)));
        }
    }

    private static String typeName(Object value) {
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    private static String maskId(String value) {
        if (value == null) {
            return "null";
        }
        if (value.length() <= 5) {
            return "…(digits=" + value.length() + ")";
        }
        return value.substring(0, 3) + "…" + value.substring(value.length() - 2);
    }

    private static String prepareChapterContentProbe(XposedModule module, ClassLoader loader)
            throws Exception {
        Class<?> type = Class.forName("com.sf.model.ChapterContent", false, loader);
        chapterContentType = type;
        try {
            installChapterDaoProbe(module, loader);
        } catch (Throwable error) {
            safeError("chapter DAO structure observation failed", error);
        }
        int installed = 0;
        int failures = 0;
        Constructor<?>[] constructors = type.getDeclaredConstructors();
        for (int index = 0; index < constructors.length; index++) {
            Constructor<?> constructor = constructors[index];
            Class<?>[] parameters = constructor.getParameterTypes();
            try {
                module.hook(constructor).setId("blbhook-probe7-cc-ctor-" + index).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object[] args = new Object[parameters.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        observeContentProducer("init", contentTarget(chain.getThisObject(), args),
                                parameters, args);
                    } catch (Throwable error) {
                        safeError("chapter content constructor observation failed", error);
                    }
                    return result;
                });
                installed++;
            } catch (Throwable error) {
                failures++;
                safeError("chapter content constructor hook failed", error);
            }
        }
        Method[] methods = type.getDeclaredMethods();
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!isContentSetterName(method.getName())) {
                continue;
            }
            Class<?>[] parameters = method.getParameterTypes();
            try {
                module.hook(method).setId("blbhook-probe7-cc-setter-" + index).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object[] args = new Object[parameters.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        observeContentProducer("method", contentTarget(chain.getThisObject(), args),
                                parameters, args);
                    } catch (Throwable error) {
                        safeError("chapter content setter observation failed", error);
                    }
                    return result;
                });
                installed++;
            } catch (Throwable error) {
                failures++;
                safeError("chapter content setter hook failed", error);
            }
        }
        return type.getName() + " constructors=" + constructors.length
                + " hooks=" + installed + " failures=" + failures;
    }

    private static void installChapterDaoProbe(XposedModule module, ClassLoader loader)
            throws Exception {
        Class<?> dao = Class.forName("com.sf.model.ChapterContentDao", false, loader);
        Class<?> base = findLoadDeclarer(dao);
        if (base != null) {
            dumpDaoMethods(base, "base");
        }
        dumpDaoMethods(dao, "concrete");
        Set<String> hooked = new HashSet<String>();
        if (base != null) {
            hookDaoWrites(module, base, hooked);
        }
        hookDaoWrites(module, dao, hooked);
        hookDownloadDaoOps(module, base, dao, hooked);
    }

    private static Class<?> findLoadDeclarer(Class<?> concrete) {
        Queue<Class<?>> pending = new ArrayDeque<Class<?>>();
        Set<Class<?>> visited = new HashSet<Class<?>>();
        pending.add(concrete);
        while (!pending.isEmpty()) {
            Class<?> current = pending.remove();
            if (current == null || !visited.add(current)) {
                continue;
            }
            for (Method method : current.getDeclaredMethods()) {
                Class<?>[] parameters = method.getParameterTypes();
                if ("load".equals(method.getName()) && parameters.length == 1
                        && parameters[0] == long.class) {
                    return current;
                }
            }
            if (current.getSuperclass() != null) {
                pending.add(current.getSuperclass());
            }
            Collections.addAll(pending, current.getInterfaces());
        }
        return null;
    }

    private static void dumpDaoMethods(Class<?> type, String role) {
        Method[] methods = type.getDeclaredMethods();
        for (Method method : methods) {
            Log.i(TAG, "[DAO-PROBE] role=" + role + " method/" + methodSignature(method));
        }
        Log.i(TAG, "[DAO-PROBE] role=" + role + " class=" + type.getName()
                + " declaredMethods=" + methods.length);
    }

    private static void hookDaoWrites(XposedModule module, Class<?> type, Set<String> hooked) {
        Method[] methods = type.getDeclaredMethods();
        for (int index = 0; index < methods.length; index++) {
            final Method method = methods[index];
            String lower = method.getName().toLowerCase(Locale.ROOT);
            if ((!lower.contains("insert") && !lower.contains("replace"))
                    || !hooked.add(methodSignature(method))) {
                continue;
            }
            try {
                module.hook(method).setId("blbhook-probe8-dao-write-" + type.getName() + '-' + index)
                        .intercept(chain -> {
                    Object self = chain.getThisObject();
                    Object result = chain.proceed();
                    try {
                        if (isReaderWindowActive()) {
                            Log.i(TAG, "[DOWNLOAD-PROBE] declaring=" + type.getName()
                                    + " receiver=" + (self == null ? "static" : self.getClass().getName())
                                    + " method=" + method.getName()
                                    + " stack=" + producerStackSummary(
                                    new Throwable().getStackTrace(), 6));
                        }
                        observeDaoOp(self, method.getName(), false, true,
                                method.getParameterTypes(), null, result);
                    } catch (Throwable error) {
                        safeError("DAO write observation failed", error);
                    }
                    return result;
                });
            } catch (Throwable error) {
                safeError("DAO write hook failed " + methodSignature(method), error);
            }
        }
    }

    public static boolean isContentSetterName(String name) {
        return name != null && CONTENT_SETTER.matcher(name).matches();
    }

    private static Object contentTarget(Object self, Object[] args) {
        Class<?> type = chapterContentType;
        if (type != null && type.isInstance(self)) {
            return self;
        }
        if (type != null && args != null) {
            for (Object arg : args) {
                if (type.isInstance(arg)) {
                    return arg;
                }
            }
        }
        return self;
    }

    private static void observeContentProducer(String operation, Object target,
            Class<?>[] parameters, Object[] args) {
        StackTraceElement[] frames = new Throwable().getStackTrace();
        discoverLayoutViewModel(frames);
        if ("method".equals(operation)) {
            discoverFetchLoader(frames);
            discoverDownloadFromStack(frames, "cc-setter");
        }
        synchronized (EXPORT_LOADER_LOCK) {
            if (ccEvents >= MAX_CC_EVENTS) {
                return;
            }
            ccEvents++;
        }
        Log.i(TAG, "[CC-PROBE] op=" + operation
                + " chapId=" + maskedChapterId(target, args)
                + " len=" + contentLengthOf(target)
                + " stack=" + producerStackSummary(frames, 12));
    }

    private static String maskedChapterId(Object target, Object[] args) {
        if (target != null) {
            Class<?> type = target.getClass();
            while (type != null) {
                for (Field field : type.getDeclaredFields()) {
                    if (!CHAPTER_ID_FIELD.matcher(field.getName()).matches()) {
                        continue;
                    }
                    try {
                        field.setAccessible(true);
                        Object value = field.get(target);
                        if (value instanceof Number) {
                            return maskNumeric((Number) value);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                type = type.getSuperclass();
            }
        }
        if (args != null) {
            for (Object arg : args) {
                if (arg instanceof Number) {
                    return maskNumeric((Number) arg);
                }
            }
        }
        return "unavailable";
    }

    private static int contentLengthOf(Object target) {
        if (target == null || chapterContentType == null
                || !chapterContentType.isInstance(target)) {
            return -1;
        }
        try {
            Method getter = chapterContentType.getDeclaredMethod("getContent");
            getter.setAccessible(true);
            Object content = getter.invoke(target);
            return content instanceof CharSequence ? ((CharSequence) content).length() : -1;
        } catch (Throwable error) {
            return -1;
        }
    }

    private static String maskNumeric(Number value) {
        if (value instanceof Byte || value instanceof Short
                || value instanceof Integer || value instanceof Long) {
            return maskId(Long.toString(value.longValue()));
        }
        return value.getClass().getSimpleName() + "(numeric)";
    }

    private static String probeArguments(Class<?>[] types, Object[] args) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(i).append('=');
            Object value = args != null && i < args.length ? args[i] : null;
            if (value instanceof Number) {
                out.append(maskNumeric((Number) value));
            } else if (value instanceof Boolean) {
                out.append(value);
            } else {
                out.append(types[i].getName());
            }
        }
        return out.append(']').toString();
    }

    public static String producerStackSummary(StackTraceElement[] frames, int limit) {
        List<StackTraceElement> host = new ArrayList<StackTraceElement>();
        List<StackTraceElement> rxOnly = new ArrayList<StackTraceElement>();
        for (StackTraceElement frame : frames) {
            if (isProducerHostFrame(frame)) {
                host.add(frame);
            } else if (isBasicProducerFrame(frame) && isRxFrame(frame.getClassName())) {
                rxOnly.add(frame);
            }
        }
        List<StackTraceElement> selected = host.isEmpty() ? rxOnly : host;
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (StackTraceElement frame : selected) {
            if (count > 0) {
                out.append('|');
            }
            out.append(frame.getClassName()).append('.').append(frame.getMethodName());
            if (++count >= limit) {
                break;
            }
        }
        return out.toString();
    }

    private static boolean isBasicProducerFrame(StackTraceElement frame) {
        String name = frame.getClassName();
        return !name.startsWith("org.matrix.")
                && !name.startsWith("io.local.blbhook.")
                && !name.startsWith("java.lang.reflect.")
                && !name.startsWith("de.robv")
                && !name.startsWith("LSPosed")
                && !name.startsWith("GeneratedProxy_");
    }

    private static boolean isRxFrame(String name) {
        return name.startsWith("yc0.") || name.startsWith("w20.")
                || name.startsWith("zw.") || name.startsWith("io.reactivex.")
                || name.startsWith("rx.");
    }

    private static boolean isProducerHostFrame(StackTraceElement frame) {
        String name = frame.getClassName();
        if (!isBasicProducerFrame(frame) || isRxFrame(name)
                || name.startsWith("java.") || name.startsWith("javax.")
                || name.startsWith("android.") || name.startsWith("androidx.")
                || name.startsWith("dalvik.") || name.startsWith("kotlin.")
                || name.startsWith("kotlinx.") || name.startsWith("okhttp3.")
                || name.startsWith("okio.") || name.startsWith("retrofit2.")
                || name.startsWith("com.tencent.wcdb.")
                || name.startsWith("com.google.") || name.startsWith("com.alibaba.")
                || name.startsWith("com.squareup.") || name.startsWith("com.bumptech.")
                || name.startsWith("org.")) {
            return false;
        }
        Class<?> contentType = chapterContentType;
        return contentType == null || !name.equals(contentType.getName());
    }

    private static void discoverFetchLoader(StackTraceElement[] frames) {
        if (fetchLoaderClassName != null) {
            return;
        }
        for (StackTraceElement frame : frames) {
            if (!isProducerHostFrame(frame)) {
                continue;
            }
            String name = frame.getClassName();
            fetchLoaderClassName = name;
            try {
                installFetchClass(name, false);
            } catch (Throwable error) {
                safeError("fetch loader observation failed " + name, error);
            }
            return;
        }
    }

    private static void installFetchClass(final String name, final boolean creator)
            throws Exception {
        synchronized (EXPORT_LOADER_LOCK) {
            if (!FETCH_HOOKED_CLASSES.add(name)) {
                return;
            }
        }
        XposedModule module = probeModule;
        ClassLoader loader = hostClassLoader;
        if (module == null || loader == null) {
            return;
        }
        final Class<?> type = Class.forName(name, false, loader);
        Method[] methods = type.getDeclaredMethods();
        Constructor<?>[] constructors = type.getDeclaredConstructors();
        for (Method method : methods) {
            Log.i(TAG, "[FETCH-PROBE] class=" + name + " method/" + methodSignature(method));
        }
        Log.i(TAG, "[FETCH-PROBE] class=" + name + " role=" + (creator ? "creator" : "loader")
                + " declaredMethods=" + methods.length + " constructors=" + constructors.length);
        for (int index = 0; index < constructors.length; index++) {
            Constructor<?> constructor = constructors[index];
            synchronized (EXPORT_LOADER_LOCK) {
                if (fetchHooks >= MAX_FETCH_HOOKS) {
                    break;
                }
                fetchHooks++;
            }
            final Class<?>[] parameters = constructor.getParameterTypes();
            try {
                module.hook(constructor).setId("blbhook-probe8-fetch-ctor-" + name + '-' + index)
                        .intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object[] args = new Object[parameters.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        StackTraceElement[] frames = new Throwable().getStackTrace();
                        Log.i(TAG, "[FETCH-PROBE] " + name + ".<init> args="
                                + probeArguments(parameters, args) + " stack="
                                + producerStackSummary(frames, 10));
                        if (!creator && fetchCreatorClassName == null) {
                            discoverFetchCreator(name, frames);
                        }
                    } catch (Throwable error) {
                        safeError("fetch constructor observation failed", error);
                    }
                    return result;
                });
            } catch (Throwable error) {
                safeError("fetch constructor hook failed " + name, error);
            }
        }
        for (int index = 0; index < methods.length; index++) {
            final Method method = methods[index];
            synchronized (EXPORT_LOADER_LOCK) {
                if (fetchHooks >= MAX_FETCH_HOOKS) {
                    break;
                }
                fetchHooks++;
            }
            final Class<?>[] parameters = method.getParameterTypes();
            try {
                module.hook(method).setId("blbhook-probe8-fetch-method-" + name + '-' + index)
                        .intercept(chain -> {
                    Object self = chain.getThisObject();
                    Object result = chain.proceed();
                    try {
                        Object[] args = new Object[parameters.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        String signature = methodSignature(method);
                        if (allowFetchEvent(signature)) {
                            Log.i(TAG, "[FETCH-PROBE] " + name + '.' + method.getName()
                                    + " args=" + probeArguments(parameters, args)
                                    + " return=" + (result == null ? "null" : result.getClass().getName())
                                    + " receiver=" + (self == null ? "static" : self.getClass().getName())
                                    + " stack=" + producerStackSummary(
                                    new Throwable().getStackTrace(), 6));
                        }
                    } catch (Throwable error) {
                        safeError("fetch method observation failed", error);
                    }
                    return result;
                });
            } catch (Throwable error) {
                safeError("fetch method hook failed " + methodSignature(method), error);
            }
        }
    }

    private static void discoverFetchCreator(String loaderName, StackTraceElement[] frames) {
        for (StackTraceElement frame : frames) {
            String name = frame.getClassName();
            if (!isProducerHostFrame(frame) || name.equals(loaderName)) {
                continue;
            }
            fetchCreatorClassName = name;
            try {
                installFetchClass(name, true);
            } catch (Throwable error) {
                safeError("fetch creator observation failed " + name, error);
            }
            return;
        }
    }

    private static boolean allowFetchEvent(String signature) {
        synchronized (EXPORT_LOADER_LOCK) {
            Integer count = FETCH_EVENT_COUNTS.get(signature);
            if (count != null && count >= MAX_FETCH_EVENTS_PER_METHOD) {
                return false;
            }
            FETCH_EVENT_COUNTS.put(signature, count == null ? 1 : count + 1);
            return true;
        }
    }

    private static void discoverProducerClasses(StackTraceElement[] frames) {
        for (StackTraceElement frame : frames) {
            if (!isProducerHostFrame(frame)) {
                continue;
            }
            String name = frame.getClassName();
            synchronized (EXPORT_LOADER_LOCK) {
                if (PRODUCER_CLASSES.contains(name)
                        || PRODUCER_CLASSES.size() >= MAX_PRODUCER_CLASSES) {
                    continue;
                }
                PRODUCER_CLASSES.add(name);
            }
            try {
                installProducerClass(name);
            } catch (Throwable error) {
                safeError("producer class observation failed " + name, error);
            }
        }
    }

    private static void installProducerClass(String name) throws Exception {
        XposedModule module = probeModule;
        ClassLoader loader = hostClassLoader;
        if (module == null || loader == null) {
            return;
        }
        Class<?> type = Class.forName(name, false, loader);
        Method[] methods = type.getDeclaredMethods();
        int dumped = 0;
        for (Method method : methods) {
            if (dumped >= MAX_PRODUCER_METHOD_LINES) {
                break;
            }
            Log.i(TAG, "[LOADER-PROBE] class=" + name + " method/" + methodSignature(method));
            dumped++;
        }
        Log.i(TAG, "[LOADER-PROBE] class=" + name + " declaredMethods=" + methods.length
                + " dumped=" + dumped);
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!isLoaderMethodCandidate(method)) {
                continue;
            }
            synchronized (EXPORT_LOADER_LOCK) {
                if (loaderHooks >= MAX_LOADER_HOOKS) {
                    break;
                }
                try {
                    installLoaderMethodHook(module, method, loaderHooks);
                    loaderHooks++;
                } catch (Throwable error) {
                    safeError("loader method hook failed " + methodSignature(method), error);
                }
            }
        }
    }

    private static boolean isLoaderMethodCandidate(Method method) {
        boolean numeric = false;
        for (Class<?> parameter : method.getParameterTypes()) {
            numeric |= parameter == int.class || parameter == long.class;
        }
        Class<?> result = method.getReturnType();
        Class<?> contentType = chapterContentType;
        boolean wantedResult = (contentType != null && result == contentType)
                || result == Object.class || result == void.class || isRxType(result);
        return numeric && wantedResult;
    }

    private static boolean isRxType(Class<?> type) {
        String name = type.getName();
        String simple = type.getSimpleName();
        return isRxFrame(name) || simple.contains("Observable") || simple.contains("Flowable")
                || simple.equals("Single") || simple.equals("Maybe")
                || simple.equals("Completable");
    }

    private static void installLoaderMethodHook(XposedModule module, Method method, int index) {
        Class<?>[] parameters = method.getParameterTypes();
        String signature = methodSignature(method);
        module.hook(method).setId("blbhook-probe7-loader-" + index).intercept(chain -> {
            Object self = chain.getThisObject();
            if (self != null) {
                chapterLoaderInstance = new WeakReference<Object>(self);
            }
            Object result = chain.proceed();
            try {
                Object[] args = new Object[parameters.length];
                for (int i = 0; i < args.length; i++) {
                    args[i] = chain.getArg(i);
                }
                if (allowLoaderEvent(signature)) {
                    StringBuilder line = new StringBuilder("[LOADER-PROBE] ")
                            .append(method.getDeclaringClass().getName()).append('.')
                            .append(method.getName()).append(" args=")
                            .append(probeArguments(parameters, args))
                            .append(" receiver=")
                            .append(self == null ? "static" : self.getClass().getName()
                                    + '@' + identityHash(self))
                            .append(" stack=")
                            .append(producerStackSummary(new Throwable().getStackTrace(), 6));
                    if (method.getReturnType() != void.class) {
                        line.append(" return=")
                                .append(result == null ? "null" : result.getClass().getName());
                        if (result != null && chapterContentType != null
                                && chapterContentType.isInstance(result)) {
                            line.append(" len=").append(contentLengthOf(result));
                        }
                    }
                    Log.i(TAG, line.toString());
                }
            } catch (Throwable error) {
                safeError("loader method observation failed", error);
            }
            return result;
        });
    }

    private static boolean allowLoaderEvent(String signature) {
        synchronized (EXPORT_LOADER_LOCK) {
            Integer count = LOADER_EVENT_COUNTS.get(signature);
            if (count != null && count >= MAX_LOADER_EVENTS_PER_METHOD) {
                return false;
            }
            LOADER_EVENT_COUNTS.put(signature, count == null ? 1 : count + 1);
            return true;
        }
    }

    private static void discoverLayoutViewModel(StackTraceElement[] frames) {
        if (layoutViewModelClassName != null) {
            return;
        }
        for (StackTraceElement frame : frames) {
            String name = frame.getClassName();
            if (!name.startsWith("com.sf.")
                    || (!name.equals("LayoutViewModel") && !name.endsWith(".LayoutViewModel"))) {
                continue;
            }
            try {
                installLayoutViewModelProbe(name);
            } catch (Throwable error) {
                safeError("LayoutViewModel observation failed " + name, error);
            }
            return;
        }
    }

    private static void installLayoutViewModelProbe(String name) throws Exception {
        synchronized (EXPORT_LOADER_LOCK) {
            if (layoutViewModelClassName != null) {
                return;
            }
        }
        XposedModule module = probeModule;
        ClassLoader loader = hostClassLoader;
        if (module == null || loader == null) {
            return;
        }
        Class<?> type = Class.forName(name, false, loader);
        synchronized (EXPORT_LOADER_LOCK) {
            if (layoutViewModelClassName != null) {
                return;
            }
            layoutViewModelClassName = name;
        }
        int dumped = 0;
        for (Field field : type.getDeclaredFields()) {
            if (dumped >= MAX_LVM_REFLECTION_LINES) {
                break;
            }
            Log.i(TAG, "[LVM-PROBE] field/" + field.getName() + ':' + field.getType().getTypeName());
            dumped++;
        }
        Method[] methods = type.getDeclaredMethods();
        for (Method method : methods) {
            if (dumped >= MAX_LVM_REFLECTION_LINES) {
                break;
            }
            Log.i(TAG, "[LVM-PROBE] method/" + methodSignature(method));
            dumped++;
        }
        Log.i(TAG, "[LVM-PROBE] class=" + name + " reflected=" + dumped
                + " declaredMethods=" + methods.length);
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!hasNumericParameter(method)) {
                continue;
            }
            synchronized (EXPORT_LOADER_LOCK) {
                if (lvmHooks >= MAX_LVM_HOOKS) {
                    break;
                }
                try {
                    installLayoutViewModelMethodHook(module, method, lvmHooks);
                    lvmHooks++;
                } catch (Throwable error) {
                    safeError("LayoutViewModel method hook failed " + methodSignature(method), error);
                }
            }
        }
    }

    private static boolean hasNumericParameter(Method method) {
        for (Class<?> parameter : method.getParameterTypes()) {
            if (parameter == int.class || parameter == long.class
                    || parameter == Integer.class || parameter == Long.class) {
                return true;
            }
        }
        return false;
    }

    private static void installLayoutViewModelMethodHook(XposedModule module,
            Method method, int index) {
        Class<?>[] parameters = method.getParameterTypes();
        String signature = methodSignature(method);
        module.hook(method).setId("blbhook-probe7-lvm-" + index).intercept(chain -> {
            Object self = chain.getThisObject();
            if (self != null) {
                layoutViewModelInstance = new WeakReference<Object>(self);
                synchronized (EXPORT_LOADER_LOCK) {
                    if (!lvmInstanceLogged) {
                        lvmInstanceLogged = true;
                        Log.i(TAG, "[LVM-PROBE] instance class=" + self.getClass().getName()
                                + " identity=" + identityHash(self)
                                + " method=" + method.getName());
                    }
                }
            }
            Object[] args = new Object[parameters.length];
            for (int i = 0; i < args.length; i++) {
                args[i] = chain.getArg(i);
            }
            if (allowLoaderEvent(signature)) {
                Log.i(TAG, "[LVM-PROBE] method=" + method.getName()
                        + " args=" + probeArguments(parameters, args)
                        + " receiver=" + (self == null ? "static" : self.getClass().getName()
                        + '@' + identityHash(self))
                        + " stack=" + producerStackSummary(new Throwable().getStackTrace(), 6));
            }
            return chain.proceed();
        });
    }

    private static void dumpChapterContentStructure() {
        if (!CC_STRUCTURE_DUMPED.compareAndSet(false, true)) {
            return;
        }
        Class<?> type = chapterContentType;
        if (type == null) {
            Log.i(TAG, "[CC-PROBE] structure unavailable");
            return;
        }
        int lines = 0;
        for (Field field : type.getDeclaredFields()) {
            if (lines >= MAX_CC_REFLECTION_LINES) {
                break;
            }
            Log.i(TAG, "[CC-PROBE] field/" + field.getName() + ':' + field.getType().getTypeName());
            lines++;
        }
        for (Method method : type.getDeclaredMethods()) {
            if (lines >= MAX_CC_REFLECTION_LINES) {
                break;
            }
            Log.i(TAG, "[CC-PROBE] method/" + methodSignature(method));
            lines++;
        }
        Log.i(TAG, "[CC-PROBE] structure class=" + type.getName() + " lines=" + lines);
    }

    private static String installReader(XposedModule module) throws Exception {
        Method onCreate = Activity.class.getDeclaredMethod("onCreate", Bundle.class);
        module.hook(onCreate).setId("blbhook-chapter-probe6-reader-create").intercept(chain -> {
            Object result = chain.proceed();
            try {
                observeReader(chain.getThisObject());
                observeLifecycleEvent("Activity", "onCreate", chain.getThisObject(), null);
            } catch (Throwable error) {
                safeError("reader create observation failed", error);
            }
            return result;
        });
        Method onResume = Activity.class.getDeclaredMethod("onResume");
        module.hook(onResume).setId("blbhook-chapter-probe-reader").intercept(chain -> {
            Object result = chain.proceed();
            try {
                observeReader(chain.getThisObject());
                observeLifecycleEvent("Activity", "onResume", chain.getThisObject(), null);
            } catch (Throwable error) {
                safeError("reader observation scheduling failed", error);
            }
            return result;
        });
        Method onPause = Activity.class.getDeclaredMethod("onPause");
        module.hook(onPause).setId("blbhook-chapter-probe-reader-pause").intercept(chain -> {
            try {
                clearReader(chain.getThisObject());
            } catch (Throwable error) {
                safeError("reader pause observation failed", error);
            }
            return chain.proceed();
        });
        return "Activity.onCreate/onResume/onPause";
    }

    private static String installFontHooks(XposedModule module) throws Exception {
        int assetHooks = 0;
        for (Method method : Typeface.class.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!method.getName().equals("createFromAsset") || parameters.length != 2
                    || !AssetManager.class.isAssignableFrom(parameters[0])
                    || parameters[1] != String.class) {
                continue;
            }
            module.hook(method).setId("blbhook-chapter-probe-font-asset-" + assetHooks).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object path = chain.getArg(1);
                    String source = "asset=" + safeFontLabel(String.valueOf(path));
                    observeCreatedTypeface(result, source, source);
                } catch (Throwable error) {
                    safeError("font asset observation failed", error);
                }
                return result;
            });
            assetHooks++;
        }

        int builderConstructors = 0;
        for (Constructor<?> constructor : Typeface.Builder.class.getDeclaredConstructors()) {
            final int constructorIndex = builderConstructors;
            try {
                module.hook(constructor).setId("blbhook-chapter-probe-font-builder-ctor-" + constructorIndex)
                        .intercept(chain -> {
                            Object result = chain.proceed();
                            try {
                                Class<?>[] types = constructor.getParameterTypes();
                                Object[] args = new Object[types.length];
                                for (int i = 0; i < types.length; i++) {
                                    args[i] = chain.getArg(i);
                                }
                                String argument = builderArgument(types, args);
                                if (chain.getThisObject() instanceof Typeface.Builder) {
                                    synchronized (FONT_LOCK) {
                                        BUILDER_SOURCES.put((Typeface.Builder) chain.getThisObject(), argument);
                                    }
                                }
                                logFontEvent("builder(" + typeList(types) + ") arg=" + argument);
                            } catch (Throwable error) {
                                safeError("font builder constructor observation failed", error);
                            }
                            return result;
                        });
                builderConstructors++;
            } catch (Throwable error) {
                safeError("font builder constructor hook failed", error);
            }
        }

        Method build = Typeface.Builder.class.getDeclaredMethod("build");
        module.hook(build).setId("blbhook-chapter-probe-font-builder").intercept(chain -> {
            Object result = chain.proceed();
            try {
                String source = "unknown";
                if (chain.getThisObject() instanceof Typeface.Builder) {
                    synchronized (FONT_LOCK) {
                        String known = BUILDER_SOURCES.remove(chain.getThisObject());
                        if (known != null) {
                            source = known;
                        }
                    }
                }
                observeCreatedTypeface(result, "builder:" + source,
                        "builder.build source=" + source);
            } catch (Throwable error) {
                safeError("font builder observation failed", error);
            }
            return result;
        });

        int fileHooks = 0;
        for (Method method : Typeface.class.getDeclaredMethods()) {
            Class<?>[] parameters = method.getParameterTypes();
            if (!method.getName().equals("createFromFile") || parameters.length != 1
                    || (parameters[0] != String.class && parameters[0] != File.class)) {
                continue;
            }
            module.hook(method).setId("blbhook-chapter-probe-font-file-" + fileHooks).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    String argument = "File:" + fileName(chain.getArg(0));
                    observeCreatedTypeface(result, "file:" + fileName(chain.getArg(0)),
                            "createFromFile(" + parameters[0].getSimpleName() + ") arg=" + argument);
                } catch (Throwable error) {
                    safeError("font file observation failed", error);
                }
                return result;
            });
            fileHooks++;
        }

        Method create = Typeface.class.getDeclaredMethod("create", String.class, int.class);
        module.hook(create).setId("blbhook-chapter-probe-font-create").intercept(chain -> {
            Object result = chain.proceed();
            try {
                String family = safeFontLabel(String.valueOf(chain.getArg(0)));
                observeCreatedTypeface(result, "family:" + family,
                        "create(String,int) arg=family:" + family);
            } catch (Throwable error) {
                safeError("font family observation failed", error);
            }
            return result;
        });
        return "createFromAsset=" + assetHooks + " builderConstructors=" + builderConstructors
                + " Builder.build createFromFile=" + fileHooks + " create(String,int)";
    }

    private static String installPaintHooks(XposedModule module) {
        int constructors = 0;
        Class<?>[] paintTypes = {Paint.class, TextPaint.class};
        for (Class<?> paintType : paintTypes) {
            for (Constructor<?> constructor : paintType.getDeclaredConstructors()) {
                Class<?>[] parameters = constructor.getParameterTypes();
                boolean wanted = parameters.length == 0
                        || (parameters.length == 1 && parameters[0] == int.class)
                        || (parameters.length == 1 && parameters[0] == Paint.class);
                if (!wanted) {
                    continue;
                }
                try {
                    module.hook(constructor).setId("blbhook-probe6-paint-ctor-" + constructors)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    observePaintOperation("init", chain.getThisObject());
                                } catch (Throwable error) {
                                    safeError("paint constructor observation failed", error);
                                }
                                return result;
                            });
                    constructors++;
                } catch (Throwable error) {
                    safeError("paint constructor hook failed", error);
                }
            }
        }
        try {
            Method setTypeface = Paint.class.getDeclaredMethod("setTypeface", Typeface.class);
            module.hook(setTypeface).setId("blbhook-probe6-paint-set-typeface").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    observePaintOperation("setTypeface", chain.getThisObject());
                } catch (Throwable error) {
                    safeError("paint setTypeface observation failed", error);
                }
                return result;
            });
            return "constructors=" + constructors + " setTypeface=1";
        } catch (Throwable error) {
            safeError("paint setTypeface hook failed", error);
            return "constructors=" + constructors + " setTypeface=0";
        }
    }

    private static void observePaintOperation(String operation, Object self) {
        if (!(self instanceof Paint) || Boolean.TRUE.equals(INTERNAL_TYPEFACE_MUTATION.get())) {
            return;
        }
        StackTraceElement[] frames = new Throwable().getStackTrace();
        if (!containsReaderFrame(frames)) {
            return;
        }
        collectReflectionClasses(frames);
        ReaderSession session = currentReaderSession();
        if (session == null || session.paintEvents >= MAX_PAINT_EVENTS) {
            return;
        }
        session.paintEvents++;
        Paint paint = (Paint) self;
        Log.i(TAG, "[PAINT-PROBE] op=" + operation
                + " paint=" + identityHash(paint)
                + " typeface=" + runtimeTypefaceLabel(paint)
                + " sizePx=" + paint.getTextSize()
                + " stack=" + drawStackSummary(frames, 6));
    }

    private static String installMeasureHooks(XposedModule module) {
        int installed = 0;
        int failures = 0;
        Method[] methods = Paint.class.getDeclaredMethods();
        for (int index = 0; index < methods.length; index++) {
            Method method = methods[index];
            if (!isMeasureMethod(method.getName())) {
                continue;
            }
            try {
                module.hook(method).setId("blbhook-probe6-measure-" + index).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        ReaderSession session = currentReaderSession();
                        StackTraceElement[] frames = new Throwable().getStackTrace();
                        if (session != null && containsReaderFrame(frames)) {
                            collectReflectionClasses(frames);
                            incrementCount(session.measureCalls, methodSignature(method));
                        }
                    } catch (Throwable error) {
                        safeError("measure observation failed", error);
                    }
                    return result;
                });
                installed++;
            } catch (Throwable error) {
                failures++;
                safeError("measure hook install failed", error);
            }
        }
        return "hooks=" + installed + " failures=" + failures;
    }

    private static boolean isMeasureMethod(String name) {
        return "measureText".equals(name) || "getTextWidths".equals(name)
                || "getTextBounds".equals(name) || "getTextRunCursor".equals(name)
                || "getTextPath".equals(name);
    }

    private static boolean containsReaderFrame(StackTraceElement[] frames) {
        for (StackTraceElement frame : frames) {
            if (frame.getClassName().startsWith("com.sf.ui.novel.reader.")) {
                return true;
            }
        }
        return false;
    }

    private static void collectReflectionClasses(StackTraceElement[] frames) {
        discoverLayoutViewModel(frames);
        synchronized (REFLECTION_HOST_CLASSES) {
            for (StackTraceElement frame : frames) {
                String name = frame.getClassName();
                if (name.startsWith("com.sf.") && REFLECTION_HOST_CLASSES.size() < 8) {
                    REFLECTION_HOST_CLASSES.add(name);
                }
            }
        }
    }

    private static void incrementCount(Map<String, Long> counts, String key) {
        synchronized (counts) {
            Long count = counts.get(key);
            counts.put(key, count == null ? 1L : count + 1L);
        }
    }

    private static String methodSignature(Method method) {
        return method.getDeclaringClass().getName() + '.' + method.getName()
                + '(' + typeList(method.getParameterTypes()) + "):"
                + method.getReturnType().getTypeName();
    }

    private static String identityHash(Object value) {
        return Integer.toHexString(System.identityHashCode(value));
    }

    private static String builderArgument(Class<?>[] types, Object[] args) {
        for (int i = 0; i < types.length; i++) {
            if (AssetManager.class.isAssignableFrom(types[i])) {
                String path = i + 1 < args.length && args[i + 1] instanceof String
                        ? (String) args[i + 1] : "unknown";
                return "AssetManager:" + safeFontLabel(path);
            }
            if (types[i] == File.class || types[i] == String.class) {
                return "File:" + fileName(args[i]);
            }
        }
        return types.length == 0 ? "none" : types[0].getSimpleName();
    }

    private static String fileName(Object value) {
        if (value instanceof File) {
            return safeFontLabel(((File) value).getName());
        }
        if (value instanceof String) {
            return safeFontLabel(new File((String) value).getName());
        }
        return value == null ? "null" : value.getClass().getSimpleName();
    }

    private static String typeList(Class<?>[] types) {
        StringBuilder out = new StringBuilder();
        for (Class<?> type : types) {
            if (out.length() > 0) {
                out.append(',');
            }
            out.append(type.getSimpleName());
        }
        return out.toString();
    }

    private static String safeFontLabel(String value) {
        String safe = value.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        return safe.length() <= 120 ? safe : safe.substring(0, 120);
    }

    private static void observeCreatedTypeface(Object result, String source, String event) {
        if (result instanceof Typeface) {
            synchronized (FONT_LOCK) {
                TYPEFACE_SOURCES.put((Typeface) result, source);
            }
        }
        logFontEvent(event);
    }

    private static void logFontEvent(String event) {
        String stack = stackSummary(new Throwable().getStackTrace());
        String key = event + '|' + stack;
        synchronized (FONT_LOCK) {
            if (LOGGED_FONT_EVENTS.contains(key) || LOGGED_FONT_EVENTS.size() >= MAX_FONT_EVENTS) {
                return;
            }
            LOGGED_FONT_EVENTS.add(key);
        }
        Log.i(TAG, "[FONT-PROBE] " + event + " stack=" + stack);
    }

    public static String stackSummary(StackTraceElement[] frames) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (StackTraceElement frame : frames) {
            String className = frame.getClassName();
            if (className.startsWith("org.matrix.")
                    || className.startsWith("io.local.blbhook")
                    || className.startsWith("java.lang.reflect")
                    || className.startsWith("de.robv")
                    || className.startsWith("LSPosed")
                    || className.startsWith("android.graphics.Typeface")) {
                continue;
            }
            if (count > 0) {
                out.append('|');
            }
            out.append(className).append('.').append(frame.getMethodName());
            count++;
            if (count == 8) {
                break;
            }
        }
        return out.toString();
    }

    public static String drawStackSummary(StackTraceElement[] frames) {
        return drawStackSummary(frames, 10);
    }

    private static String drawStackSummary(StackTraceElement[] frames, int limit) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (StackTraceElement frame : frames) {
            String className = frame.getClassName();
            if (className.startsWith("org.matrix.")
                    || className.startsWith("io.local.blbhook.")
                    || className.startsWith("java.lang.reflect.")
                    || className.startsWith("de.robv")
                    || className.startsWith("LSPosed")
                    || className.startsWith("android.view.")
                    || className.startsWith("android.graphics.")) {
                continue;
            }
            if (count > 0) {
                out.append('|');
            }
            out.append(className).append('.').append(frame.getMethodName());
            count++;
            if (count == limit) {
                break;
            }
        }
        return out.toString();
    }

    public static boolean isRuntimeDrawMethod(String name) {
        return "drawText".equals(name)
                || "drawTextRun".equals(name)
                || "drawTextOnPath".equals(name)
                || "drawGlyphs".equals(name)
                || "drawBitmap".equals(name)
                || "drawPicture".equals(name);
    }

    public static String textCensus(CharSequence text) {
        String histogram = rangeHistogram(text == null ? "" : text.toString());
        int shareIndex = histogram.indexOf(" asciiPm=");
        String ranges = shareIndex >= 0 ? histogram.substring(0, shareIndex) : histogram;
        return "length=" + (text == null ? 0 : text.length()) + ' ' + ranges;
    }

    private static String installDrawHooks(XposedModule module) {
        DRAW_HOOK_COUNTS.clear();
        int hooks = 0;
        int failures = 0;
        Class<?>[] stringText = {String.class, float.class, float.class, Paint.class};
        Class<?>[] sequenceText = {CharSequence.class, int.class, int.class,
                float.class, float.class, Paint.class};
        Class<?>[] arrayText = {char[].class, int.class, int.class,
                float.class, float.class, Paint.class};
        Class<?>[] runPrefix = {String.class, int.class, int.class, int.class, int.class,
                float.class, float.class, boolean.class, Paint.class};
        int count = installDrawHook(module, "drawText", stringText, DrawKind.TEXT);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        count = installDrawHook(module, "drawText", sequenceText, DrawKind.TEXT_RANGE);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        count = installDrawHook(module, "drawText", arrayText, DrawKind.TEXT_ARRAY);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        int stringRun = installDrawHook(module, "drawTextRun", runPrefix, DrawKind.TEXT_RUN_RANGE);
        hooks += stringRun;
        runPrefix[0] = CharSequence.class;
        count = installDrawHook(module, "drawTextRun", runPrefix, DrawKind.TEXT_RUN_RANGE);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        runPrefix[0] = char[].class;
        count = installDrawHook(module, "drawTextRun", runPrefix, DrawKind.TEXT_RUN_ARRAY);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        Class<?>[] bitmapXY = {Bitmap.class, float.class, float.class, Paint.class};
        Class<?>[] bitmapRects = {Bitmap.class, Rect.class, Rect.class, Paint.class};
        count = installDrawHook(module, "drawBitmap", bitmapXY, DrawKind.BITMAP);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        count = installDrawHook(module, "drawBitmap", bitmapRects, DrawKind.BITMAP);
        hooks += count;
        if (count == 0) {
            failures++;
        }
        boolean layoutDrawText = installLayoutDrawHook(module);
        return "hooks=" + hooks + " failures=" + failures + " stringRun=" + stringRun
                + " classes=" + DRAW_HOOK_COUNTS + " layoutDrawText=" + layoutDrawText;
    }

    private static boolean installLayoutDrawHook(XposedModule module) {
        try {
            Method drawText = Layout.class.getDeclaredMethod("drawText", Canvas.class);
            module.hook(drawText).setId("blbhook-chapter-probe-layout-draw-text").intercept(chain -> {
                Object result = chain.proceed();
                try {
                    ReaderSession session = currentReaderSession();
                    if (session != null && chain.getThisObject() instanceof Layout) {
                        Layout layout = (Layout) chain.getThisObject();
                        session.layoutCensus.addText(layout.getText(), 0,
                                layout.getText() == null ? 0 : layout.getText().length(), layout.getPaint());
                    }
                } catch (Throwable error) {
                    safeError("layout draw observation failed", error);
                }
                return result;
            });
            return true;
        } catch (Throwable error) {
            safeError("layout draw hook install failed", error);
            return false;
        }
    }

    private static int installDrawHook(XposedModule module, String name,
            Class<?>[] parameters, DrawKind kind) {
        int hooks = 0;
        List<Class<?>> canvasTypes = new ArrayList<Class<?>>();
        canvasTypes.add(Canvas.class);
        canvasTypes.add(RecordingCanvas.class);
        try {
            canvasTypes.add(Class.forName("android.graphics.BaseCanvas"));
        } catch (Throwable ignored) {
        }
        for (Class<?> canvasType : canvasTypes) {
            try {
                Method method = canvasType.getDeclaredMethod(name, parameters);
                module.hook(method).setId("blbhook-chapter-probe-draw-" + canvasType.getSimpleName()
                        + '-' + name + '-' + kind).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        ReaderSession session = currentReaderSession();
                        if (session == null) {
                            return result;
                        }
                        Paint paint = (Paint) chain.getArg(parameters.length - 1);
                        switch (kind) {
                            case TEXT:
                                session.census.addText((String) chain.getArg(0), paint);
                                break;
                            case TEXT_RANGE:
                            case TEXT_RUN_RANGE:
                                session.census.addText((CharSequence) chain.getArg(0),
                                        ((Number) chain.getArg(1)).intValue(),
                                        ((Number) chain.getArg(2)).intValue(), paint);
                                break;
                            case TEXT_ARRAY:
                                session.census.addText((char[]) chain.getArg(0),
                                        ((Number) chain.getArg(1)).intValue(),
                                        ((Number) chain.getArg(1)).intValue()
                                                + ((Number) chain.getArg(2)).intValue(), paint);
                                break;
                            case TEXT_RUN_ARRAY:
                                session.census.addText((char[]) chain.getArg(0),
                                        ((Number) chain.getArg(1)).intValue(),
                                        ((Number) chain.getArg(2)).intValue(), paint);
                                break;
                            case BITMAP:
                                session.census.addBitmap(paint);
                                break;
                        }
                    } catch (Throwable error) {
                        safeError("draw observation failed", error);
                    }
                    return result;
                });
                hooks++;
                String className = canvasType.getSimpleName();
                Integer classCount = DRAW_HOOK_COUNTS.get(className);
                DRAW_HOOK_COUNTS.put(className, classCount == null ? 1 : classCount + 1);
            } catch (NoSuchMethodException missing) {
            } catch (Throwable error) {
                safeError("draw hook install failed", error);
            }
        }
        return hooks;
    }

    private static String installRuntimeCanvasHooks(XposedModule module, ClassLoader loader)
            throws Exception {
        Method onDraw;
        boolean fallback;
        try {
            Class<?> pagerView = Class.forName(
                    "com.sf.ui.novel.reader.single.PagerView", false, loader);
            onDraw = pagerView.getDeclaredMethod("onDraw", Canvas.class);
            fallback = false;
        } catch (Throwable missing) {
            onDraw = View.class.getDeclaredMethod("onDraw", Canvas.class);
            fallback = true;
        }
        final boolean genericFallback = fallback;
        module.hook(onDraw).setId("blbhook-chapter-probe5-pager-on-draw").intercept(chain -> {
            Object self = chain.getThisObject();
            if (genericFallback && (!(self instanceof View)
                    || !self.getClass().getName().startsWith("com.sf.ui.novel.reader."))) {
                return chain.proceed();
            }
            ReaderSession session = currentReaderSession();
            Object arg0 = chain.getArg(0);
            if (session != null && arg0 instanceof Canvas) {
                try {
                    discoverRuntimeCanvas(module, (Canvas) arg0);
                } catch (Throwable error) {
                    safeError("runtime canvas discovery failed", error);
                }
            }
            return chain.proceed();
        });
        return fallback ? "View.onDraw(fallback)"
                : "com.sf.ui.novel.reader.single.PagerView.onDraw";
    }

    private static void discoverRuntimeCanvas(XposedModule module, Canvas canvas) {
        Class<?> runtimeType = canvas.getClass();
        String runtimeName = runtimeType.getName();
        synchronized (CANVAS_HOOK_LOCK) {
            if (HOOKED_CANVAS_CLASSES.contains(runtimeName)) {
                return;
            }
            HOOKED_CANVAS_CLASSES.add(runtimeName);
        }
        List<Class<?>> hookTypes = new ArrayList<Class<?>>();
        hookTypes.add(runtimeType);
        if (declaredDrawCount(runtimeType) == 0) {
            Class<?> parent = runtimeType.getSuperclass();
            while (parent != null && Canvas.class.isAssignableFrom(parent)) {
                hookTypes.add(parent);
                if (declaredDrawCount(parent) > 0) {
                    break;
                }
                parent = parent.getSuperclass();
            }
        }
        int candidates = 0;
        int installed = 0;
        int failures = 0;
        StringBuilder hierarchy = new StringBuilder();
        for (Class<?> hookType : hookTypes) {
            if (hierarchy.length() > 0) {
                hierarchy.append('|');
            }
            hierarchy.append(hookType.getName());
            Method[] methods = hookType.getDeclaredMethods();
            for (int index = 0; index < methods.length; index++) {
                Method method = methods[index];
                if (!isRuntimeDrawMethod(method.getName())) {
                    continue;
                }
                candidates++;
                try {
                    final int methodIndex = index;
                    module.hook(method).setId("blbhook-chapter-probe5-runtime-"
                            + hookType.getName() + '-' + methodIndex).intercept(chain -> {
                        Object[] args = new Object[method.getParameterTypes().length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        try {
                            prepareFontSwap(method, args);
                        } catch (Throwable error) {
                            safeError("font swap preparation failed", error);
                        }
                        Object result = chain.proceed();
                        try {
                            observeRuntimeDraw(method, args);
                        } catch (Throwable error) {
                            safeError("runtime draw observation failed", error);
                        }
                        return result;
                    });
                    installed++;
                } catch (Throwable error) {
                    failures++;
                    safeError("runtime draw hook install failed", error);
                }
            }
        }
        if (CANVAS_PROBE_LOGGED.compareAndSet(false, true)) {
            Log.i(TAG, "[CANVAS-PROBE] class=" + runtimeName
                    + " width=" + canvas.getWidth() + " height=" + canvas.getHeight()
                    + " hardware=" + canvas.isHardwareAccelerated()
                    + " hierarchy=" + hierarchy
                    + " candidates=" + candidates + " hooks=" + installed
                    + " failures=" + failures);
        } else {
            Log.i(TAG, "[CANVAS-PROBE] additionalClass=" + runtimeName
                    + " hierarchy=" + hierarchy
                    + " candidates=" + candidates + " hooks=" + installed
                    + " failures=" + failures);
        }
    }

    private static int declaredDrawCount(Class<?> type) {
        int count = 0;
        for (Method method : type.getDeclaredMethods()) {
            if (isRuntimeDrawMethod(method.getName())) {
                count++;
            }
        }
        return count;
    }

    private static void observeRuntimeDraw(Method method, Object[] args) {
        ReaderSession session = currentReaderSession();
        if (session == null) {
            return;
        }
        String name = method.getName();
        Paint paint = findPaint(method.getParameterTypes(), args);
        if ("drawText".equals(name) || "drawTextRun".equals(name)
                || "drawTextOnPath".equals(name)) {
            Object text = args.length == 0 ? null : args[0];
            int start = 0;
            int end = text instanceof CharSequence ? ((CharSequence) text).length()
                    : text instanceof char[] ? ((char[]) text).length : 0;
            Class<?>[] types = method.getParameterTypes();
            if (types.length > 2 && types[1] == int.class && types[2] == int.class) {
                start = ((Number) args[1]).intValue();
                int second = ((Number) args[2]).intValue();
                end = text instanceof char[] ? start + second : second;
            }
            long event = session.runtimeCensus.addText(name, text, start, end, paint);
            StackTraceElement[] frames = new Throwable().getStackTrace();
            collectReflectionClasses(frames);
            if (paint != null) {
                incrementPaintCount(session.paintDrawCounts, paint);
            }
            if (event <= MAX_DRAW_STACK_EVENTS) {
                Log.i(TAG, "[DRAW-STACK] paint=" + identityHash(paint)
                        + " sizePx=" + (paint == null ? "null" : paint.getTextSize())
                        + " typeface=" + runtimeTypefaceLabel(paint)
                        + " stack=" + drawStackSummary(frames, 10));
            }
            if (event <= MAX_RUNTIME_TEXT_EVENTS) {
                String census = text instanceof CharSequence || text instanceof char[]
                        ? runtimeTextCensus(text, start, end) : "text=unavailable";
                Log.i(TAG, "[DRAW-PROBE] event=" + event + " method=" + method.toGenericString()
                        + ' ' + census + " typeface=" + runtimeTypefaceLabel(paint)
                        + " textSize=" + (paint == null ? "null" : paint.getTextSize())
                        + " stack=" + drawStackSummary(frames));
            }
            return;
        }
        if ("drawGlyphs".equals(name)) {
            int glyphCount = args.length > 4 && args[4] instanceof Number
                    ? ((Number) args[4]).intValue()
                    : args.length > 0 && args[0] instanceof int[] ? ((int[]) args[0]).length : 0;
            long event = session.runtimeCensus.addGlyphs(name, glyphCount, paint);
            if (event <= MAX_RUNTIME_TEXT_EVENTS) {
                Log.i(TAG, "[DRAW-PROBE] event=" + event + " method=" + method.toGenericString()
                        + " glyphCount=" + glyphCount
                        + " typeface=" + runtimeTypefaceLabel(paint)
                        + " textSize=" + (paint == null ? "null" : paint.getTextSize())
                        + " stack=" + drawStackSummary(new Throwable().getStackTrace()));
            }
            return;
        }
        session.runtimeCensus.addOther(name, paint);
    }

    private static Paint findPaint(Class<?>[] types, Object[] args) {
        for (int i = types.length - 1; i >= 0; i--) {
            if (Paint.class.isAssignableFrom(types[i]) && args[i] instanceof Paint) {
                return (Paint) args[i];
            }
        }
        return null;
    }

    private static String runtimeTextCensus(Object text, int start, int end) {
        if (text instanceof CharSequence) {
            CharSequence chars = (CharSequence) text;
            int safeStart = Math.max(0, Math.min(start, chars.length()));
            int safeEnd = Math.max(safeStart, Math.min(end, chars.length()));
            return textCensus(chars.subSequence(safeStart, safeEnd));
        }
        if (text instanceof char[]) {
            char[] chars = (char[]) text;
            int safeStart = Math.max(0, Math.min(start, chars.length));
            int safeEnd = Math.max(safeStart, Math.min(end, chars.length));
            return textCensus(new String(chars, safeStart, safeEnd - safeStart));
        }
        return "text=unavailable";
    }

    private static void prepareFontSwap(Method method, Object[] args) {
        String name = method.getName();
        if (!"drawText".equals(name) && !"drawTextRun".equals(name)
                && !"drawTextOnPath".equals(name)) {
            return;
        }
        ReaderSession session = currentReaderSession();
        if (session == null) {
            return;
        }
        if (session.firstTextDrawAtMs == 0L) {
            session.firstTextDrawAtMs = System.currentTimeMillis();
            if (FONT_SWAP_USED.compareAndSet(false, true)) {
                session.swapScheduled = true;
                View decor = session.activity.getWindow().getDecorView();
                decor.postDelayed(() -> beginFontSwap(session), 4000L);
                decor.postDelayed(() -> restoreFontSwaps(session, "window-end"), 10000L);
                Log.i(TAG, "[FONT-SWAP] scheduled startDelayMs=4000 durationMs=6000");
            }
        }
        if (!session.swapActive) {
            return;
        }
        Paint paint = findPaint(method.getParameterTypes(), args);
        if (paint == null || paint.getTextSize() < 40.0f || !isSystemDefault(paint.getTypeface())) {
            return;
        }
        synchronized (session.swapLock) {
            if (!session.originalTypefaces.containsKey(paint)) {
                session.originalTypefaces.put(paint, paint.getTypeface());
            }
            setTypefaceInternally(paint, Typeface.MONOSPACE);
        }
    }

    private static boolean isSystemDefault(Typeface typeface) {
        return typeface == null || typeface == Typeface.DEFAULT;
    }

    private static void beginFontSwap(ReaderSession session) {
        if (!session.swapScheduled || session.swapRestored || activeReaderSession != session) {
            return;
        }
        session.swapActive = true;
        Log.i(TAG, "[FONT-SWAP] active target=MONOSPACE minSizePx=40 durationMs=6000");
        pulseFontSwap(session);
    }

    private static void pulseFontSwap(ReaderSession session) {
        if (!session.swapActive || activeReaderSession != session) {
            return;
        }
        View decor = session.activity.getWindow().getDecorView();
        View pager = session.pagerView.get();
        if (pager != null) {
            pager.invalidate();
            pager.postDelayed(() -> pulseFontSwap(session), 400L);
        } else {
            decor.invalidate();
            decor.postDelayed(() -> pulseFontSwap(session), 400L);
        }
    }

    private static void setTypefaceInternally(Paint paint, Typeface typeface) {
        INTERNAL_TYPEFACE_MUTATION.set(Boolean.TRUE);
        try {
            paint.setTypeface(typeface);
        } finally {
            INTERNAL_TYPEFACE_MUTATION.remove();
        }
    }

    private static void restoreFontSwaps(ReaderSession session, String reason) {
        if (session.swapRestored) {
            return;
        }
        int restored = 0;
        synchronized (session.swapLock) {
            session.swapActive = false;
            for (Map.Entry<Paint, Typeface> entry : session.originalTypefaces.entrySet()) {
                setTypefaceInternally(entry.getKey(), entry.getValue());
                restored++;
            }
            session.originalTypefaces.clear();
            if (session.swapScheduled) {
                session.swapRestored = true;
            }
        }
        if (session.swapScheduled) {
            View decor = session.activity.getWindow().getDecorView();
            View pager = session.pagerView.get();
            if (pager != null) {
                pager.invalidate();
                pager.postDelayed(pager::invalidate, 400L);
            } else {
                decor.invalidate();
            }
            Log.i(TAG, "[FONT-SWAP] restored paints=" + restored + " reason=" + reason
                    + " redrawTarget=" + (pager == null ? "decor" : "pager"));
        }
    }

    private static void incrementPaintCount(IdentityHashMap<Paint, Long> counts, Paint paint) {
        Long count = counts.get(paint);
        counts.put(paint, count == null ? 1L : count + 1L);
    }

    private static String paintDrawSummary(ReaderSession session) {
        StringBuilder out = new StringBuilder("[PAINT-CENSUS] distinct=")
                .append(session.paintDrawCounts.size()).append(" paints=[");
        boolean first = true;
        for (Map.Entry<Paint, Long> entry : session.paintDrawCounts.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(identityHash(entry.getKey())).append('=').append(entry.getValue());
        }
        return out.append(']').toString();
    }

    private static String runtimeTypefaceLabel(Paint paint) {
        Typeface typeface = paint == null ? null : paint.getTypeface();
        if (typeface == null) {
            return "system default(null)";
        }
        if (typeface == Typeface.DEFAULT) {
            return "system default(DEFAULT)";
        }
        if (typeface == Typeface.DEFAULT_BOLD) {
            return "system(DEFAULT_BOLD)";
        }
        if (typeface == Typeface.SERIF) {
            return "system(SERIF)";
        }
        if (typeface == Typeface.SANS_SERIF) {
            return "system(SANS_SERIF)";
        }
        if (typeface == Typeface.MONOSPACE) {
            return "system(MONOSPACE)";
        }
        String source;
        synchronized (FONT_LOCK) {
            source = TYPEFACE_SOURCES.get(typeface);
        }
        if (source != null && source.startsWith("asset=")) {
            return "asset(" + source.substring(6) + ')';
        }
        if (source != null && source.startsWith("family:")) {
            return "family(" + source.substring(7) + ')';
        }
        if (source != null && source.startsWith("file:")) {
            return "file(" + source.substring(5) + ')';
        }
        return "other(" + typeface.getClass().getName() + '@'
                + Integer.toHexString(System.identityHashCode(typeface))
                + (source == null ? "" : ":" + source) + ')';
    }

    private static String installTextLayoutHooks(XposedModule module) {
        int builderHooks = 0;
        int constructorHooks = 0;
        int lineBreakerHooks = 0;
        try {
            Method setText = StaticLayout.Builder.class.getDeclaredMethod("setText", CharSequence.class);
            module.hook(setText).setId("blbhook-chapter-probe5-static-layout-set-text")
                    .intercept(chain -> {
                        Object result = chain.proceed();
                        try {
                            Object text = chain.getArg(0);
                            observeLayoutText(text instanceof CharSequence ? (CharSequence) text : null,
                                    "StaticLayout.Builder.setText");
                        } catch (Throwable error) {
                            safeError("layout builder observation failed", error);
                        }
                        return result;
                    });
            builderHooks++;
        } catch (Throwable error) {
            safeError("layout builder hook install failed", error);
        }
        for (Constructor<?> constructor : StaticLayout.class.getDeclaredConstructors()) {
            Class<?>[] types = constructor.getParameterTypes();
            int textIndex = -1;
            for (int i = 0; i < types.length; i++) {
                if (types[i] == CharSequence.class) {
                    textIndex = i;
                    break;
                }
            }
            if (textIndex < 0) {
                continue;
            }
            final int capturedTextIndex = textIndex;
            try {
                module.hook(constructor).setId("blbhook-chapter-probe5-static-layout-ctor-"
                        + constructorHooks).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        Object text = chain.getArg(capturedTextIndex);
                        observeLayoutText(text instanceof CharSequence ? (CharSequence) text : null,
                                "StaticLayout.constructor");
                    } catch (Throwable error) {
                        safeError("layout constructor observation failed", error);
                    }
                    return result;
                });
                constructorHooks++;
            } catch (Throwable error) {
                safeError("layout constructor hook install failed", error);
            }
        }
        try {
            Class<?> lineBreaker = Class.forName("android.graphics.text.LineBreaker");
            for (Method method : lineBreaker.getDeclaredMethods()) {
                if (!("setText".equals(method.getName()) || "set_TEXT".equals(method.getName())
                        || "makeLineBreaker".equals(method.getName()))) {
                    continue;
                }
                boolean hasText = false;
                for (Class<?> type : method.getParameterTypes()) {
                    hasText |= type == CharSequence.class || type == char[].class;
                }
                if (!hasText) {
                    continue;
                }
                module.hook(method).setId("blbhook-chapter-probe5-line-breaker-"
                        + lineBreakerHooks).intercept(chain -> {
                    Object result = chain.proceed();
                    try {
                        for (int i = 0; i < method.getParameterTypes().length; i++) {
                            Object text = chain.getArg(i);
                            if (text instanceof CharSequence) {
                                observeLayoutText((CharSequence) text, "LineBreaker." + method.getName());
                                break;
                            }
                            if (text instanceof char[]) {
                                observeLayoutText(new String((char[]) text),
                                        "LineBreaker." + method.getName());
                                break;
                            }
                        }
                    } catch (Throwable error) {
                        safeError("line breaker observation failed", error);
                    }
                    return result;
                });
                lineBreakerHooks++;
            }
        } catch (Throwable error) {
            safeError("line breaker hook install failed", error);
        }
        return "builder=" + builderHooks + " constructors=" + constructorHooks
                + " lineBreaker=" + lineBreakerHooks;
    }

    private static void observeLayoutText(CharSequence text, String source) {
        String stack = drawStackSummary(new Throwable().getStackTrace());
        if (currentReaderSession() == null
                && !stack.contains("com.sf.ui.novel.reader.")
                && !stack.contains("com.sf.view.activity.ReaderMainActivity")) {
            return;
        }
        long event = TEXT_LAYOUT_CENSUS.add(text);
        if (event <= MAX_LAYOUT_EVENTS) {
            Log.i(TAG, "[LAYOUT-PROBE] event=" + event + " source=" + source
                    + ' ' + textCensus(text) + " stack=" + stack);
        }
    }

    private static ReaderSession currentReaderSession() {
        ReaderSession session = activeReaderSession;
        if (session == null || System.currentTimeMillis() >= session.endAt
                || resumedReader.get() != session.activity) {
            return null;
        }
        return session;
    }

    private static boolean isReaderWindowActive() {
        return currentReaderSession() != null;
    }

    private static void observeReader(Object self) {
        if (!(self instanceof Activity)) {
            return;
        }
        Activity activity = (Activity) self;
        if (!isReaderActivity(activity.getClass().getName())) {
            return;
        }
        dumpChapterContentStructure();
        resumedReader = new WeakReference<Activity>(activity);
        ReaderSession existing = activeReaderSession;
        if (existing != null && existing.activity == activity
                && System.currentTimeMillis() < existing.endAt) {
            return;
        }
        ReaderSession session = new ReaderSession(activity, System.currentTimeMillis() + READER_WINDOW_MS);
        activeReaderSession = session;
        View decor = activity.getWindow().getDecorView();
        decor.postDelayed(() -> inspectReader(activity), 1500L);
        decor.postDelayed(() -> inspectReader(activity), 4000L);
        for (int second = 5; second <= 25; second += 5) {
            final int elapsed = second;
            decor.postDelayed(() -> summarizeReader(session, elapsed), second * 1000L);
        }
    }

    private static void clearReader(Object self) {
        if (!(self instanceof Activity)) {
            return;
        }
        Activity activity = (Activity) self;
        Activity reader = resumedReader.get();
        if (reader == activity) {
            resumedReader = new WeakReference<Activity>(null);
            ReaderSession session = activeReaderSession;
            if (session != null && session.activity == activity) {
                restoreFontSwaps(session, "reader-pause");
                logMeasureSummary(session, "reader-pause");
                activeReaderSession = null;
            }
        }
    }

    private static void summarizeReader(ReaderSession session, int elapsedSeconds) {
        if (activeReaderSession != session || resumedReader.get() != session.activity) {
            return;
        }
        Log.i(TAG, session.census.summary(elapsedSeconds, session.layoutCensus));
        Log.i(TAG, session.runtimeCensus.summary(elapsedSeconds));
        Log.i(TAG, TEXT_LAYOUT_CENSUS.summary(elapsedSeconds));
        Log.i(TAG, paintDrawSummary(session));
        if (elapsedSeconds == 20) {
            dumpLayoutReflection();
            logMeasureSummary(session, "20s");
        }
        if (elapsedSeconds == 25) {
            activeReaderSession = null;
        }
    }

    private static void logMeasureSummary(ReaderSession session, String point) {
        if (session.measureLogged) {
            return;
        }
        session.measureLogged = true;
        Map<String, Long> snapshot;
        synchronized (session.measureCalls) {
            snapshot = new LinkedHashMap<String, Long>(session.measureCalls);
        }
        Log.i(TAG, "[MEASURE-PROBE] point=" + point + " calls=" + snapshot);
    }

    private static void dumpLayoutReflection() {
        if (!REFLECTION_DUMPED.compareAndSet(false, true) || hostClassLoader == null) {
            return;
        }
        Set<String> names = new LinkedHashSet<String>();
        names.add("com.sf.ui.novel.reader.single.PagerView");
        synchronized (REFLECTION_HOST_CLASSES) {
            names.addAll(REFLECTION_HOST_CLASSES);
        }
        names.add("com.sf.ui.novel.reader.ReaderActivity");
        List<String> lines = new ArrayList<String>();
        for (String name : names) {
            if (lines.size() >= MAX_REFLECTION_LINES) {
                break;
            }
            try {
                Class<?> type = Class.forName(name, false, hostClassLoader);
                for (Field field : type.getDeclaredFields()) {
                    if (isLayoutMemberName(field.getName())
                            && lines.size() < MAX_REFLECTION_LINES) {
                        lines.add("[REFLECT-PROBE] class=" + name + " field=" + field.getName()
                                + ':' + field.getType().getTypeName());
                    }
                }
                for (Method method : type.getDeclaredMethods()) {
                    if (isLayoutMemberName(method.getName())
                            && lines.size() < MAX_REFLECTION_LINES) {
                        lines.add("[REFLECT-PROBE] " + methodSignature(method));
                    }
                }
            } catch (Throwable error) {
                if (lines.size() < MAX_REFLECTION_LINES) {
                    lines.add("[REFLECT-PROBE] class=" + name + " error="
                            + error.getClass().getSimpleName());
                }
            }
        }
        for (String line : lines) {
            Log.i(TAG, line);
        }
        writeProbeFile("20-layout-reflection.txt", lines);
        Log.i(TAG, "[REFLECT-PROBE] classes=" + names.size() + " lines=" + lines.size());
    }

    public static boolean isLayoutMemberName(String name) {
        if (name == null) {
            return false;
        }
        for (String marker : LAYOUT_MEMBER_MARKERS) {
            if (name.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static void writeProbeFile(String name, List<String> lines) {
        Application application = probeApplication;
        if (application == null) {
            return;
        }
        File directory = new File(application.getFilesDir(), "blbhook-probe6");
        if (!directory.exists() && !directory.mkdirs()) {
            safeError("probe output mkdir failed", new Exception("mkdirs=false"));
            return;
        }
        File output = new File(directory, name);
        try (Writer writer = new OutputStreamWriter(new FileOutputStream(output, false),
                StandardCharsets.UTF_8)) {
            for (String line : lines) {
                writer.write(line);
                writer.write('\n');
            }
            Log.i(TAG, "[PROBE-FILE] name=" + name + " lines=" + lines.size());
        } catch (Throwable error) {
            safeError("probe output failed name=" + name, error);
        }
    }

    private static boolean isReaderActivity(String name) {
        return name.startsWith("com.sf.ui.novel.reader.")
                || name.equals("com.sf.view.activity.ReaderMainActivity")
                || name.startsWith("com.sf.ui.comic.reader.");
    }

    private static void inspectReader(Activity activity) {
        try {
            if (activity.isFinishing() || activity.isDestroyed()) {
                return;
            }
            View decor = activity.getWindow().getDecorView();
            ArrayDeque<ViewNode> queue = new ArrayDeque<ViewNode>();
            queue.add(new ViewNode(decor, 0));
            Map<String, Integer> classCounts = new LinkedHashMap<String, Integer>();
            List<TextLength> textLengths = new ArrayList<TextLength>();
            int visited = 0;
            while (!queue.isEmpty() && visited < MAX_VIEWS) {
                ViewNode node = queue.removeFirst();
                visited++;
                View view = node.view;
                String className = view.getClass().getName();
                ReaderSession session = activeReaderSession;
                if (session != null && session.activity == activity
                        && "com.sf.ui.novel.reader.single.PagerView".equals(className)) {
                    session.pagerView = new WeakReference<View>(view);
                }
                Integer count = classCounts.get(className);
                classCounts.put(className, count == null ? 1 : count + 1);
                if (view instanceof TextView) {
                    CharSequence chars = ((TextView) view).getText();
                    textLengths.add(new TextLength(className, chars == null ? 0 : chars.length()));
                }
                if (view instanceof ViewGroup && node.depth < MAX_VIEW_DEPTH) {
                    ViewGroup group = (ViewGroup) view;
                    for (int i = 0; i < group.getChildCount(); i++) {
                        View child = group.getChildAt(i);
                        if (child != null) {
                            queue.addLast(new ViewNode(child, node.depth + 1));
                        }
                    }
                }
            }
            Log.i(TAG, "[READER-PROBE] activity=" + activity.getClass().getName()
                    + " visited=" + visited + " depthLimit=" + MAX_VIEW_DEPTH
                    + " viewLimit=" + MAX_VIEWS + " truncated=" + !queue.isEmpty());

            List<Map.Entry<String, Integer>> classes =
                    new ArrayList<Map.Entry<String, Integer>>(classCounts.entrySet());
            Collections.sort(classes, new Comparator<Map.Entry<String, Integer>>() {
                @Override
                public int compare(Map.Entry<String, Integer> left, Map.Entry<String, Integer> right) {
                    int byCount = right.getValue().compareTo(left.getValue());
                    return byCount != 0 ? byCount : left.getKey().compareTo(right.getKey());
                }
            });
            StringBuilder census = new StringBuilder("[READER-PROBE] classCensus=[");
            for (int i = 0; i < classes.size() && i < 25; i++) {
                if (i > 0) {
                    census.append(',');
                }
                Map.Entry<String, Integer> entry = classes.get(i);
                census.append(entry.getKey()).append('=').append(entry.getValue());
            }
            census.append(']');
            Log.i(TAG, census.toString());

            Collections.sort(textLengths, new Comparator<TextLength>() {
                @Override
                public int compare(TextLength left, TextLength right) {
                    int byLength = Integer.compare(right.length, left.length);
                    return byLength != 0 ? byLength : left.className.compareTo(right.className);
                }
            });
            StringBuilder lengths = new StringBuilder("[READER-PROBE] textLengths=[");
            for (int i = 0; i < textLengths.size() && i < 10; i++) {
                if (i > 0) {
                    lengths.append(',');
                }
                TextLength item = textLengths.get(i);
                lengths.append(item.className).append(':').append(item.length);
            }
            lengths.append(']');
            Log.i(TAG, lengths.toString());
        } catch (Throwable error) {
            safeError("reader view observation failed", error);
        }
    }

    private static String installDecodeHooks(XposedModule module, Application application) {
        if (!DECODE_STARTED.compareAndSet(false, true)) {
            return "already-started";
        }
        Thread thread = new Thread(() -> discoverDecodeMethodsSafely(module, application),
                "BLBHook-Probe6-DecodeMap");
        thread.start();
        return "discovery-started";
    }

    private static void discoverDecodeMethodsSafely(XposedModule module, Application application) {
        try {
            ClassLoader loader = application.getClassLoader();
            Set<String> prioritized = new TreeSet<String>();
            Set<String> prefixed = new TreeSet<String>();
            Set<String> breakLayouts = new TreeSet<String>();
            if (loader instanceof BaseDexClassLoader) {
                Field pathListField = BaseDexClassLoader.class.getDeclaredField("pathList");
                pathListField.setAccessible(true);
                Object pathList = pathListField.get(loader);
                Field elementsField = pathList.getClass().getDeclaredField("dexElements");
                elementsField.setAccessible(true);
                Object[] elements = (Object[]) elementsField.get(pathList);
                for (Object element : elements) {
                    if (element == null) {
                        continue;
                    }
                    Field dexFileField = element.getClass().getDeclaredField("dexFile");
                    dexFileField.setAccessible(true);
                    Object value = dexFileField.get(element);
                    if (!(value instanceof DexFile)) {
                        continue;
                    }
                    Enumeration<String> entries = ((DexFile) value).entries();
                    while (entries.hasMoreElements()) {
                        String name = entries.nextElement();
                        String simpleName = simpleClassName(name);
                        if (simpleName.contains("BreakLayout")) {
                            breakLayouts.add(name);
                        }
                        if (hasDecodeMarker(simpleName)) {
                            prioritized.add(name);
                        } else if (hasDecodePrefix(name)) {
                            prefixed.add(name);
                        }
                    }
                }
            }
            List<String> selected = new ArrayList<String>();
            for (String name : prioritized) {
                if (selected.size() < MAX_DECODE_CLASSES) {
                    selected.add(name);
                }
            }
            for (String name : prefixed) {
                if (selected.size() < MAX_DECODE_CLASSES && !selected.contains(name)) {
                    selected.add(name);
                }
            }
            writeProbeFile("20-decode-classes.txt", selected);
            List<String> methodLines = new ArrayList<String>();
            int hooked = 0;
            int failures = 0;
            for (String name : selected) {
                try {
                    Class<?> type = Class.forName(name, false, loader);
                    Method[] methods = type.getDeclaredMethods();
                    for (int index = 0; index < methods.length; index++) {
                        Method method = methods[index];
                        methodLines.add("[ACCESS-METHOD] " + methodSignature(method));
                        if (hooked >= MAX_ACCESS_HOOKS || !isAccessMethod(method)) {
                            continue;
                        }
                        try {
                            installAccessHook(module, method, hooked);
                            hooked++;
                        } catch (Throwable error) {
                            failures++;
                            safeError("access hook install failed " + methodSignature(method), error);
                        }
                    }
                } catch (Throwable error) {
                    methodLines.add("[ACCESS-METHOD] class=" + name + " error="
                            + error.getClass().getSimpleName());
                }
            }
            writeProbeFile("20-decode-methods.txt", methodLines);
            int breakHooks = installBreakLayoutHooks(module, loader, breakLayouts);
            Log.i(TAG, "[ACCESS-PROBE] discovery classes=" + selected.size()
                    + " priority=" + prioritized.size() + " prefixed=" + prefixed.size()
                    + " methods=" + methodLines.size() + " hooks=" + hooked
                    + " failures=" + failures + " breakLayoutClasses=" + breakLayouts.size()
                    + " breakLayoutHooks=" + breakHooks);
        } catch (Throwable error) {
            safeError("decode discovery failed", error);
        }
    }

    private static String simpleClassName(String name) {
        int dot = name.lastIndexOf('.');
        return dot < 0 ? name : name.substring(dot + 1);
    }

    private static boolean hasDecodePrefix(String name) {
        for (String prefix : DECODE_PREFIXES) {
            if (name.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasDecodeMarker(String simpleName) {
        for (String marker : DECODE_SIMPLE_MARKERS) {
            if (simpleName.contains(marker)) {
                return true;
            }
        }
        return false;
    }

    private static boolean isAccessMethod(Method method) {
        Class<?> result = method.getReturnType();
        boolean wantedResult = result == String.class || result == CharSequence.class
                || result == char[].class || result == byte[].class;
        return wantedResult && isAccessMethodName(method.getName());
    }

    public static boolean isAccessMethodName(String name) {
        return name != null && ACCESS_METHOD.matcher(name).matches();
    }

    private static void installAccessHook(XposedModule module, Method method, int index) {
        final String signature = methodSignature(method);
        module.hook(method).setId("blbhook-probe6-access-" + index).intercept(chain -> {
            Object result = chain.proceed();
            try {
                observeAccessResult(signature, result);
            } catch (Throwable error) {
                safeError("access observation failed", error);
            }
            return result;
        });
    }

    private static void observeAccessResult(String signature, Object result) {
        ReaderSession session = currentReaderSession();
        if (session == null || result == null) {
            return;
        }
        StackTraceElement[] frames = new Throwable().getStackTrace();
        discoverLayoutViewModel(frames);
        int length;
        String census;
        if (result instanceof CharSequence) {
            CharSequence text = (CharSequence) result;
            length = text.length();
            if (length < 200) {
                return;
            }
            census = accessTextCensus(text);
        } else if (result instanceof char[]) {
            char[] chars = (char[]) result;
            length = chars.length;
            if (length < 200) {
                return;
            }
            census = accessTextCensus(new String(chars));
        } else if (result instanceof byte[]) {
            byte[] bytes = (byte[]) result;
            length = bytes.length;
            if (length < 200) {
                return;
            }
            census = "shape=" + byteHeuristic(bytes);
        } else {
            return;
        }
        synchronized (session.accessCounts) {
            Integer count = session.accessCounts.get(signature);
            if (count != null && count >= 3) {
                return;
            }
            session.accessCounts.put(signature, count == null ? 1 : count + 1);
        }
        Log.i(TAG, "[ACCESS-PROBE] " + signature + " len=" + length + ' ' + census
                + " stack=" + accessStackSummary(frames, 6));
    }

    private static String accessStackSummary(StackTraceElement[] frames, int limit) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (StackTraceElement frame : frames) {
            String name = frame.getClassName();
            if (name.startsWith("org.matrix.") || name.startsWith("io.local.blbhook.")
                    || name.startsWith("java.") || name.startsWith("javax.")
                    || name.startsWith("android.") || name.startsWith("androidx.")
                    || name.startsWith("dalvik.") || name.startsWith("kotlin.")
                    || name.startsWith("kotlinx.") || name.startsWith("de.robv")
                    || name.startsWith("LSPosed") || name.startsWith("GeneratedProxy_")) {
                continue;
            }
            if (count > 0) {
                out.append('|');
            }
            out.append(name).append('.').append(frame.getMethodName());
            if (++count == limit) {
                break;
            }
        }
        return out.toString();
    }

    private static int installBreakLayoutHooks(XposedModule module, ClassLoader loader,
            Set<String> names) {
        int installed = 0;
        int classes = 0;
        for (String name : names) {
            if (classes++ >= 8) {
                break;
            }
            try {
                Class<?> type = Class.forName(name, false, loader);
                Method[] methods = type.getDeclaredMethods();
                for (int index = 0; index < methods.length && installed < 100; index++) {
                    Method method = methods[index];
                    final String signature = methodSignature(method);
                    module.hook(method).setId("blbhook-probe6-break-layout-" + installed)
                            .intercept(chain -> {
                                Object result = chain.proceed();
                                try {
                                    ReaderSession session = currentReaderSession();
                                    if (session != null
                                            && containsReaderFrame(new Throwable().getStackTrace())) {
                                        incrementCount(session.measureCalls, signature);
                                    }
                                } catch (Throwable error) {
                                    safeError("break layout observation failed", error);
                                }
                                return result;
                            });
                    installed++;
                }
            } catch (Throwable error) {
                safeError("break layout hook install failed", error);
            }
        }
        return installed;
    }

    public static String accessTextCensus(String text) {
        return accessTextCensus((CharSequence) text);
    }

    private static String accessTextCensus(CharSequence text) {
        int length = text == null ? 0 : text.length();
        long total = 0;
        long cjkUnified = 0;
        long cjkExtA = 0;
        long privateUse = 0;
        if (text != null) {
            for (int offset = 0; offset < text.length();) {
                int codePoint = Character.codePointAt(text, offset);
                offset += Character.charCount(codePoint);
                total++;
                if (codePoint >= 0x4E00 && codePoint <= 0x9FFF) {
                    cjkUnified++;
                } else if (codePoint >= 0x3400 && codePoint <= 0x4DBF) {
                    cjkExtA++;
                } else if (codePoint >= 0xE000 && codePoint <= 0xF8FF) {
                    privateUse++;
                }
            }
        }
        return "len=" + length + " cjkUnifiedPm=" + perMille(cjkUnified, total)
                + " cjkExtAPm=" + perMille(cjkExtA, total)
                + " privateUsePm=" + perMille(privateUse, total);
    }

    public static String byteHeuristic(byte[] bytes) {
        if (bytes == null) {
            return "other";
        }
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0x1f && (bytes[1] & 0xff) == 0x8b) {
            return "gzip";
        }
        if (bytes.length >= 2 && (bytes[0] & 0xff) == 0x78
                && ((bytes[1] & 0xff) == 0x01 || (bytes[1] & 0xff) == 0x9c
                || (bytes[1] & 0xff) == 0xda)) {
            return "zlib";
        }
        try {
            CharSequence text = StandardCharsets.UTF_8.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT)
                    .decode(ByteBuffer.wrap(bytes));
            long total = 0;
            long cjk = 0;
            for (int offset = 0; offset < text.length();) {
                int codePoint = Character.codePointAt(text, offset);
                offset += Character.charCount(codePoint);
                total++;
                if ((codePoint >= 0x4E00 && codePoint <= 0x9FFF)
                        || (codePoint >= 0x3400 && codePoint <= 0x4DBF)
                        || (codePoint >= 0x20000 && codePoint <= 0x3FFFF)) {
                    cjk++;
                }
            }
            if (total > 0 && cjk * 10L >= total * 3L) {
                return "utf8-cjk";
            }
        } catch (CharacterCodingException ignored) {
        }
        return "other";
    }

    public static String rangeHistogram(String text) {
        if (text == null) {
            text = "";
        }
        long total = 0;
        long ascii = 0;
        long cjkUnified = 0;
        long cjkExtA = 0;
        long cjkExtBPlus = 0;
        long privateUse = 0;
        long otherNonAscii = 0;
        Set<Integer> distinctExtA = new HashSet<Integer>();
        for (int offset = 0; offset < text.length();) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            total++;
            if (codePoint <= 0x7F) {
                ascii++;
            } else if (codePoint >= 0x4E00 && codePoint <= 0x9FFF) {
                cjkUnified++;
            } else if (codePoint >= 0x3400 && codePoint <= 0x4DBF) {
                cjkExtA++;
                distinctExtA.add(codePoint);
            } else if (codePoint >= 0x20000 && codePoint <= 0x3FFFF) {
                cjkExtBPlus++;
            } else if (codePoint >= 0xE000 && codePoint <= 0xF8FF) {
                privateUse++;
            } else {
                otherNonAscii++;
            }
        }
        return "total=" + total
                + " ascii=" + ascii
                + " cjkUnified=" + cjkUnified
                + " cjkExtA=" + cjkExtA
                + " cjkExtBPlus=" + cjkExtBPlus
                + " privateUse=" + privateUse
                + " otherNonAscii=" + otherNonAscii
                + " asciiPm=" + perMille(ascii, total)
                + " cjkUnifiedPm=" + perMille(cjkUnified, total)
                + " cjkExtAPm=" + perMille(cjkExtA, total)
                + " cjkExtBPlusPm=" + perMille(cjkExtBPlus, total)
                + " privateUsePm=" + perMille(privateUse, total)
                + " otherNonAsciiPm=" + perMille(otherNonAscii, total)
                + " htmlImg=" + countOccurrences(text, "<img")
                + " htmlP=" + countOccurrences(text, "<p")
                + " distinctExtA=" + distinctExtA.size();
    }

    private static long perMille(long count, long total) {
        return total == 0 ? 0 : (count * 1000L + total / 2L) / total;
    }

    private static int countOccurrences(String text, String needle) {
        int count = 0;
        int from = 0;
        while (from <= text.length() - needle.length()) {
            int found = text.indexOf(needle, from);
            if (found < 0) {
                break;
            }
            count++;
            from = found + needle.length();
        }
        return count;
    }

    private static void safeError(String message, Throwable error) {
        try {
            Log.e(TAG, "[CHAP-PROBE] " + message + ": " + error.getClass().getSimpleName());
        } catch (Throwable ignored) {
        }
    }

    private enum DrawKind {
        TEXT,
        TEXT_RANGE,
        TEXT_ARRAY,
        TEXT_RUN_RANGE,
        TEXT_RUN_ARRAY,
        BITMAP
    }

    private static final class ReaderSession {
        final Activity activity;
        final long endAt;
        volatile WeakReference<View> pagerView = new WeakReference<View>(null);
        final DrawCensus census = new DrawCensus();
        final DrawCensus layoutCensus = new DrawCensus();
        final RuntimeDrawCensus runtimeCensus = new RuntimeDrawCensus();
        final IdentityHashMap<Paint, Long> paintDrawCounts = new IdentityHashMap<Paint, Long>();
        final Map<String, Long> measureCalls = new LinkedHashMap<String, Long>();
        final Map<String, Integer> accessCounts = new LinkedHashMap<String, Integer>();
        final Object swapLock = new Object();
        final IdentityHashMap<Paint, Typeface> originalTypefaces =
                new IdentityHashMap<Paint, Typeface>();
        long firstTextDrawAtMs;
        int paintEvents;
        boolean measureLogged;
        boolean swapScheduled;
        boolean swapActive;
        boolean swapRestored;

        ReaderSession(Activity activity, long endAt) {
            this.activity = activity;
            this.endAt = endAt;
        }
    }

    private static final class RuntimeDrawCensus {
        final Map<String, Long> calls = new LinkedHashMap<String, Long>();
        final DrawCensus text = new DrawCensus();
        long events;
        long glyphCalls;
        long glyphs;

        synchronized long addText(String name, Object value, int start, int end, Paint paint) {
            increment(name);
            if (value instanceof char[]) {
                text.addText((char[]) value, start, end, paint);
            } else if (value == null || value instanceof CharSequence) {
                text.addText((CharSequence) value, start, end, paint);
            } else {
                text.addText((CharSequence) null, 0, 0, paint);
            }
            events++;
            return events;
        }

        synchronized long addGlyphs(String name, int count, Paint paint) {
            increment(name);
            glyphCalls++;
            glyphs += Math.max(0, count);
            text.observePaint(paint);
            events++;
            return events;
        }

        synchronized void addOther(String name, Paint paint) {
            increment(name);
            if ("drawBitmap".equals(name)) {
                text.addBitmap(paint);
            } else {
                text.observePaint(paint);
            }
        }

        private void increment(String name) {
            Long count = calls.get(name);
            calls.put(name, count == null ? 1L : count + 1L);
        }

        synchronized String summary(int elapsedSeconds) {
            return text.summary(elapsedSeconds, text.drawBitmapCalls, "RuntimeCanvas", 0L)
                    + " runtimeCalls=" + calls + " textEvents=" + events
                    + " glyphCalls=" + glyphCalls + " glyphs=" + glyphs;
        }
    }

    private static final class TextLayoutCensus {
        final DrawCensus census = new DrawCensus();
        long calls;

        synchronized long add(CharSequence text) {
            calls++;
            census.addText(text, 0, text == null ? 0 : text.length(), null);
            return calls;
        }

        synchronized String summary(int elapsedSeconds) {
            return "[LAYOUT-PROBE] elapsed=" + elapsedSeconds + "s calls=" + calls
                    + " chars=" + census.total + " ascii=" + census.ascii
                    + " cjkUnified=" + census.cjkUnified + " cjkExtA=" + census.cjkExtA
                    + " cjkExtBPlus=" + census.cjkExtBPlus + " privateUse=" + census.privateUse
                    + " otherNonAscii=" + census.otherNonAscii;
        }
    }

    private static final class DrawCensus {
        long drawTextCalls;
        long drawBitmapCalls;
        long total;
        long ascii;
        long cjkUnified;
        long cjkExtA;
        long cjkExtBPlus;
        long privateUse;
        long otherNonAscii;
        long nullTypefaceCalls;
        final IdentityHashMap<Typeface, Long> typefaceCalls = new IdentityHashMap<Typeface, Long>();

        synchronized void addText(String text, Paint paint) {
            if (text == null) {
                drawTextCalls++;
                observePaint(paint);
                return;
            }
            addText((CharSequence) text, 0, text.length(), paint);
        }

        synchronized void addText(CharSequence text, int start, int end, Paint paint) {
            drawTextCalls++;
            if (text != null) {
                int safeStart = Math.max(0, Math.min(start, text.length()));
                int safeEnd = Math.max(safeStart, Math.min(end, text.length()));
                int offset = safeStart;
                while (offset < safeEnd) {
                    int codePoint = Character.codePointAt(text, offset);
                    offset += Character.charCount(codePoint);
                    if (offset > safeEnd) {
                        break;
                    }
                    addCodePoint(codePoint);
                }
            }
            observePaint(paint);
        }

        synchronized void addText(char[] text, int start, int end, Paint paint) {
            drawTextCalls++;
            if (text != null) {
                int safeStart = Math.max(0, Math.min(start, text.length));
                int safeEnd = Math.max(safeStart, Math.min(end, text.length));
                int offset = safeStart;
                while (offset < safeEnd) {
                    int codePoint = Character.codePointAt(text, offset, safeEnd);
                    offset += Character.charCount(codePoint);
                    addCodePoint(codePoint);
                }
            }
            observePaint(paint);
        }

        synchronized void addBitmap(Paint paint) {
            drawBitmapCalls++;
            observePaint(paint);
        }

        private void addCodePoint(int codePoint) {
            total++;
            if (codePoint <= 0x7F) {
                ascii++;
            } else if (codePoint >= 0x4E00 && codePoint <= 0x9FFF) {
                cjkUnified++;
            } else if (codePoint >= 0x3400 && codePoint <= 0x4DBF) {
                cjkExtA++;
            } else if (codePoint >= 0x20000 && codePoint <= 0x3FFFF) {
                cjkExtBPlus++;
            } else if (codePoint >= 0xE000 && codePoint <= 0xF8FF) {
                privateUse++;
            } else {
                otherNonAscii++;
            }
        }

        private void observePaint(Paint paint) {
            Typeface typeface = paint == null ? null : paint.getTypeface();
            if (typeface == null) {
                nullTypefaceCalls++;
                return;
            }
            Long count = typefaceCalls.get(typeface);
            typefaceCalls.put(typeface, count == null ? 1L : count + 1L);
        }

        synchronized String summary(int elapsedSeconds, DrawCensus layout) {
            if (drawTextCalls == 0 && layout.drawTextCalls > 0) {
                return layout.summary(elapsedSeconds, drawBitmapCalls, "Layout.drawText", 0L);
            }
            return summary(elapsedSeconds, drawBitmapCalls, "Canvas", layout.drawTextCalls);
        }

        private synchronized String summary(int elapsedSeconds, long bitmapCalls,
                String textSource, long layoutDrawTextCalls) {
            StringBuilder out = new StringBuilder("[DRAW-PROBE] elapsed=")
                    .append(elapsedSeconds).append("s textSource=").append(textSource)
                    .append(" drawTextCalls=").append(drawTextCalls)
                    .append(" layoutDrawTextCalls=").append(layoutDrawTextCalls)
                    .append(" chars=").append(total)
                    .append(" ascii=").append(ascii)
                    .append(" cjkUnified=").append(cjkUnified)
                    .append(" cjkExtA=").append(cjkExtA)
                    .append(" cjkExtBPlus=").append(cjkExtBPlus)
                    .append(" privateUse=").append(privateUse)
                    .append(" otherNonAscii=").append(otherNonAscii)
                    .append(" asciiPm=").append(perMille(ascii, total))
                    .append(" cjkUnifiedPm=").append(perMille(cjkUnified, total))
                    .append(" cjkExtAPm=").append(perMille(cjkExtA, total))
                    .append(" cjkExtBPlusPm=").append(perMille(cjkExtBPlus, total))
                    .append(" privateUsePm=").append(perMille(privateUse, total))
                    .append(" otherNonAsciiPm=").append(perMille(otherNonAscii, total))
                    .append(" drawBitmapCalls=").append(bitmapCalls)
                    .append(" typefaceDistinct=")
                    .append(typefaceCalls.size() + (nullTypefaceCalls > 0 ? 1 : 0))
                    .append(" typefaces=[");
            boolean first = true;
            for (Map.Entry<Typeface, Long> entry : typefaceCalls.entrySet()) {
                if (!first) {
                    out.append(',');
                }
                first = false;
                out.append(typefaceLabel(entry.getKey())).append('=').append(entry.getValue());
            }
            if (nullTypefaceCalls > 0) {
                if (!first) {
                    out.append(',');
                }
                out.append("null=").append(nullTypefaceCalls);
            }
            return out.append(']').toString();
        }

        private String typefaceLabel(Typeface typeface) {
            if (typeface == Typeface.DEFAULT) {
                return "DEFAULT";
            }
            if (typeface == Typeface.DEFAULT_BOLD) {
                return "DEFAULT_BOLD";
            }
            if (typeface == Typeface.SERIF) {
                return "SERIF";
            }
            if (typeface == Typeface.SANS_SERIF) {
                return "SANS_SERIF";
            }
            if (typeface == Typeface.MONOSPACE) {
                return "MONOSPACE";
            }
            String source;
            synchronized (FONT_LOCK) {
                source = TYPEFACE_SOURCES.get(typeface);
            }
            return "other(" + (source == null ? typeface.getClass().getName() : source) + ')';
        }
    }

    private static final class ViewNode {
        final View view;
        final int depth;

        ViewNode(View view, int depth) {
            this.view = view;
            this.depth = depth;
        }
    }

    private static final class TextLength {
        final String className;
        final int length;

        TextLength(String className, int length) {
            this.className = className;
            this.length = length;
        }
    }

    // ==================== Probe 9: Official Download & Delete Discovery ====================

    private static String installDownloadProbe(XposedModule module, Application application) {
        ClassLoader loader = application.getClassLoader();
        int compHooks = hookManifestDownloadComponents(module, loader);
        int ctxHooks = hookContextDownloadCalls(module, loader);
        int netCallHooks = hookDownloadOkHttpCalls(module, loader);
        hookRetrofitCallCreation(module, loader);
        startDownloadNetAggregator();
        Thread dexScan = new Thread(() -> {
            dumpTargetDownloadStructures(loader);
            discoverDexDownloadClasses(module, loader);
        }, "BLBHook-Probe9-DownloadScan");
        dexScan.setDaemon(true);
        dexScan.start();
        return "comp=" + compHooks + " ctx=" + ctxHooks + " netCall=" + netCallHooks;
    }

    public static boolean containsDownloadKeyword(String name) {
        return name != null && name.toLowerCase(Locale.ROOT).contains("download");
    }

    private static boolean isDownloadOrHostService(String name) {
        if (name == null || name.isEmpty()) {
            return false;
        }
        return containsDownloadKeyword(name)
                || name.startsWith("com.sf.")
                || name.startsWith("com.dy.sf.");
    }

    private static int hookManifestDownloadComponents(XposedModule module, ClassLoader loader) {
        int hooks = 0;
        hooks += hookServiceBaseLifecycle(module);
        hooks += hookActivityDownloadLifecycle(module);
        for (String name : MANIFEST_DOWNLOAD_SERVICES) {
            hooks += hookComponentClassLifecycle(module, loader, "Service", name);
        }
        for (String name : MANIFEST_DOWNLOAD_ACTIVITIES) {
            hooks += hookComponentClassLifecycle(module, loader, "Activity", name);
        }
        for (String name : MANIFEST_DOWNLOAD_RECEIVERS) {
            hooks += hookComponentClassLifecycle(module, loader, "Receiver", name);
        }
        return hooks;
    }

    private static int hookServiceBaseLifecycle(XposedModule module) {
        int hooks = 0;
        hooks += hookSingleLifecycleMethod(module, Service.class, "Service", "onCreate");
        hooks += hookSingleLifecycleMethod(module, Service.class, "Service", "onStartCommand",
                Intent.class, int.class, int.class);
        hooks += hookSingleLifecycleMethod(module, Service.class, "Service", "onBind", Intent.class);
        hooks += hookSingleLifecycleMethod(module, Service.class, "Service", "onDestroy");
        return hooks;
    }

    private static int hookActivityDownloadLifecycle(XposedModule module) {
        int hooks = 0;
        try {
            Method onDestroy = Activity.class.getDeclaredMethod("onDestroy");
            hooks += hookLifecycleMethodObj(module, onDestroy, "Activity");
        } catch (Throwable error) {
            safeError("probe9 Activity.onDestroy hook failed", error);
        }
        return hooks;
    }

    private static int hookComponentClassLifecycle(XposedModule module, ClassLoader loader,
            String kind, String className) {
        if (module == null || loader == null || className == null) {
            return 0;
        }
        try {
            Class<?> type = Class.forName(className, false, loader);
            int hooks = 0;
            Class<?> cursor = type;
            while (cursor != null && cursor != Object.class
                    && cursor != Service.class && cursor != Activity.class
                    && cursor != BroadcastReceiver.class) {
                if ("Service".equals(kind)) {
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onCreate");
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onStartCommand",
                            Intent.class, int.class, int.class);
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onBind", Intent.class);
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onDestroy");
                } else if ("Activity".equals(kind)) {
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onCreate", Bundle.class);
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onResume");
                } else if ("Receiver".equals(kind)) {
                    hooks += hookDeclaredIfPresent(module, cursor, kind, "onReceive",
                            Context.class, Intent.class);
                }
                cursor = cursor.getSuperclass();
            }
            return hooks;
        } catch (ClassNotFoundException ignored) {
            return 0;
        } catch (Throwable error) {
            safeError("component lifecycle hook failed " + className, error);
            return 0;
        }
    }

    private static int hookDeclaredIfPresent(XposedModule module, Class<?> type, String kind,
            String methodName, Class<?>... params) {
        try {
            Method method = type.getDeclaredMethod(methodName, params);
            return hookLifecycleMethodObj(module, method, kind);
        } catch (NoSuchMethodException ignored) {
            return 0;
        }
    }

    private static int hookSingleLifecycleMethod(XposedModule module, Class<?> type, String kind,
            String methodName, Class<?>... params) {
        try {
            return hookLifecycleMethodObj(module, type.getDeclaredMethod(methodName, params), kind);
        } catch (Throwable error) {
            safeError("base lifecycle hook failed " + type.getName() + "." + methodName, error);
            return 0;
        }
    }

    private static int hookLifecycleMethodObj(XposedModule module, Method method, final String kind) {
        if (Modifier.isAbstract(method.getModifiers()) || Modifier.isNative(method.getModifiers())) {
            return 0;
        }
        String sig = methodSignature(method);
        synchronized (DL_LOCK) {
            if (!DL_LIFECYCLE_HOOKED.add(sig)) {
                return 0;
            }
        }
        final String methodName = method.getName();
        final Class<?>[] params = method.getParameterTypes();
        try {
            module.hook(method).setId("blbhook-probe9-lc-" + PROBE9_HOOK_SEQ.incrementAndGet())
                    .intercept(chain -> {
                Object self = chain.getThisObject();
                Object[] args = new Object[params.length];
                for (int i = 0; i < args.length; i++) {
                    args[i] = chain.getArg(i);
                }
                Object result = chain.proceed();
                try {
                    observeLifecycleEvent(kind, methodName, self, args);
                } catch (Throwable error) {
                    safeError("lifecycle observation failed " + methodName, error);
                }
                return result;
            });
            return 1;
        } catch (Throwable error) {
            safeError("hookLifecycle failed " + sig, error);
            return 0;
        }
    }

    private static void observeLifecycleEvent(String kind, String methodName, Object self,
            Object[] args) {
        String className = self == null ? "null" : self.getClass().getName();
        Intent intent = null;
        if (self instanceof Activity) {
            intent = ((Activity) self).getIntent();
        }
        if (args != null) {
            for (Object arg : args) {
                if (arg instanceof Intent) {
                    intent = (Intent) arg;
                    break;
                }
            }
        }
        boolean matchesDownload = containsDownloadKeyword(className)
                || className.contains("OneKeyCache")
                || className.equals("com.sf.ui.my.novel.manage.SynchronizationService");
        boolean isDetail = className.endsWith(".NovelDetailListActivity");
        if (isDetail && "onResume".equals(methodName)) {
            captureNovelIdFromIntent(intent);
            logDaoCount("detail-onResume", currentTargetNovelId());
            return;
        }
        if (!matchesDownload && !("Service".equals(kind) && isDownloadOrHostService(className))) {
            return;
        }
        if (className.startsWith("com.sf.") || className.startsWith("com.dy.sf.")
                || containsDownloadKeyword(className)) {
            downloadWindowUntilMs = System.currentTimeMillis() + DOWNLOAD_WINDOW_MS;
            captureNovelIdFromIntent(intent);
            Log.i(TAG, "[DL-COMP] kind=" + kind + " class=" + className
                    + " method=" + methodName + " " + describeIntent(intent));
            if (self instanceof Activity && ("onResume".equals(methodName)
                    || "onDestroy".equals(methodName))) {
                logDaoCount(simpleClassName(className) + "-" + methodName, currentTargetNovelId());
            }
            if (containsDownloadKeyword(className)) {
                discoverDownloadClass(className, "lifecycle");
            }
        }
    }

    private static int hookContextDownloadCalls(XposedModule module, ClassLoader loader) {
        int hooks = 0;
        Class<?>[] contextTypes = null;
        try {
            contextTypes = new Class<?>[] {
                    Class.forName("android.app.ContextImpl", false, loader),
                    ContextWrapper.class,
                    Activity.class
            };
        } catch (Throwable error) {
            contextTypes = new Class<?>[] {ContextWrapper.class, Activity.class};
        }
        String[] methodNames = {
                "startService", "startForegroundService", "bindService",
                "stopService", "startActivity", "startActivityForResult"
        };
        Set<String> hooked = new HashSet<String>();
        for (Class<?> ctxType : contextTypes) {
            for (Method method : ctxType.getDeclaredMethods()) {
                if (Modifier.isAbstract(method.getModifiers())
                        || Modifier.isNative(method.getModifiers())) {
                    continue;
                }
                String name = method.getName();
                boolean wantedName = false;
                for (String candidate : methodNames) {
                    if (candidate.equals(name)) {
                        wantedName = true;
                        break;
                    }
                }
                if (!wantedName) {
                    continue;
                }
                Class<?>[] params = method.getParameterTypes();
                if (params.length == 0 || params[0] != Intent.class) {
                    continue;
                }
                String sig = methodSignature(method);
                if (!hooked.add(sig)) {
                    continue;
                }
                try {
                    module.hook(method).setId("blbhook-probe9-ctx-"
                            + PROBE9_HOOK_SEQ.incrementAndGet()).intercept(chain -> {
                        Integer prev = CTX_HOOK_DEPTH.get();
                        int depth = prev == null ? 0 : prev.intValue();
                        CTX_HOOK_DEPTH.set(depth + 1);
                        try {
                            if (depth == 0) {
                                Object intentObj = chain.getArg(0);
                                if (intentObj instanceof Intent) {
                                    observeContextIntentCall(name, (Intent) intentObj);
                                }
                            }
                            return chain.proceed();
                        } finally {
                            if (depth == 0) {
                                CTX_HOOK_DEPTH.remove();
                            } else {
                                CTX_HOOK_DEPTH.set(depth);
                            }
                        }
                    });
                    hooks++;
                } catch (Throwable error) {
                    safeError("context hook failed " + sig, error);
                }
            }
        }
        return hooks;
    }

    private static void observeContextIntentCall(String op, Intent intent) {
        if (intent == null) {
            return;
        }
        ComponentName component = intent.getComponent();
        String compName = component == null ? "" : component.getClassName();
        String action = intent.getAction() == null ? "" : intent.getAction();
        boolean isServiceOp = op.contains("Service");
        boolean matchesDownload = containsDownloadKeyword(compName) || containsDownloadKeyword(action);
        boolean isHostService = isServiceOp && (compName.startsWith("com.sf.")
                || compName.startsWith("com.dy.sf.") || action.contains("sfacg"));
        if (!matchesDownload && !isHostService) {
            return;
        }
        downloadWindowUntilMs = System.currentTimeMillis() + DOWNLOAD_WINDOW_MS;
        captureNovelIdFromIntent(intent);
        StackTraceElement[] frames = new Throwable().getStackTrace();
        Log.i(TAG, "[DL-CTX] op=" + op + " " + describeIntent(intent)
                + " stack=" + producerStackSummary(frames, 5));
        if (containsDownloadKeyword(compName)) {
            discoverDownloadClass(compName, "ctx-" + op);
        }
        discoverDownloadFromStack(frames, "ctx-" + op);
    }

    private static int hookDownloadOkHttpCalls(XposedModule module, ClassLoader loader) {
        try {
            Class<?> clientType = Class.forName("okhttp3.OkHttpClient", false, loader);
            Class<?> requestType = Class.forName("okhttp3.Request", false, loader);
            Method requestUrl = requestType.getMethod("url");
            Method requestMethod = requestType.getMethod("method");
            Method newCall = clientType.getDeclaredMethod("newCall", requestType);
            module.hook(newCall).setId("blbhook-probe9-okhttp-newcall").intercept(chain -> {
                try {
                    Object req = chain.getArg(0);
                    if (req != null) {
                        Object urlObj = requestUrl.invoke(req);
                        String urlStr = urlObj == null ? "" : String.valueOf(urlObj);
                        URI uri = URI.create(urlStr);
                        if (API_HOST.equals(uri.getHost())) {
                            String path = uri.getPath();
                            boolean isChap = path != null && CHAP_PATH.matcher(path).find();
                            if (isChap || isDownloadWindowActive()) {
                                String httpMethod = String.valueOf(requestMethod.invoke(req));
                                StackTraceElement[] frames = new Throwable().getStackTrace();
                                boolean shouldLog = !isChap;
                                if (isChap) {
                                    synchronized (DL_NET_LOCK) {
                                        if (dlNetCallEvents < MAX_DL_NET_CALL_EVENTS) {
                                            dlNetCallEvents++;
                                            shouldLog = true;
                                        }
                                    }
                                }
                                if (shouldLog) {
                                    String expandInfo = isChap ? " " + safeExpandParam(uri) : "";
                                    Log.i(TAG, "[DL-NET-CALL] method=" + httpMethod
                                            + " path=" + safeRequestTarget(uri)
                                            + " " + autoOrderTrace(urlStr)
                                            + expandInfo
                                            + " stack=" + producerStackSummary(frames, 12));
                                }
                                if (isChap || isDownloadWindowActive()) {
                                    discoverDownloadFromStack(frames, "okhttp-newCall");
                                }
                            }
                        }
                    }
                } catch (Throwable error) {
                    safeError("probe9 okhttp newCall observation failed", error);
                }
                return chain.proceed();
            });
            return 1;
        } catch (Throwable error) {
            safeError("probe9 okhttp newCall hook failed", error);
            return 0;
        }
    }

    private static void hookRetrofitCallCreation(XposedModule module, ClassLoader loader) {
        try {
            Class<?> okHttpCallType = Class.forName("wf0.j", false, loader);
            for (Constructor<?> ctor : okHttpCallType.getDeclaredConstructors()) {
                module.hook(ctor).setId("blbhook-probe9-retrofit-ctor-"
                        + PROBE9_HOOK_SEQ.incrementAndGet()).intercept(chain -> {
                    Object arg0 = ctor.getParameterTypes().length > 0 ? chain.getArg(0) : null;
                    Object res = chain.proceed();
                    try {
                        boolean interesting = isDownloadWindowActive();
                        Object self = chain.getThisObject();
                        String meta = describeRetrofitCall(self, arg0);
                        if (interesting || meta.contains("/Chaps") || meta.contains("Chap")
                                || meta.contains("chap") || meta.contains("pocket")) {
                            boolean logIt;
                            synchronized (DL_NET_LOCK) {
                                logIt = dlRetrofitEvents < 24;
                                if (logIt) {
                                    dlRetrofitEvents++;
                                }
                            }
                            if (logIt) {
                                Log.i(TAG, "[DL-RETROFIT] " + meta + " stack="
                                        + producerStackSummary(new Throwable().getStackTrace(), 14));
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    return res;
                });
            }
        } catch (Throwable error) {
            safeError("probe9 retrofit call ctor hook failed", error);
        }
    }

    private static String describeRetrofitCall(Object call, Object arg0) {
        StringBuilder sb = new StringBuilder();
        Object rf = arg0;
        try {
            if (rf != null) {
                sb.append("rf=").append(rf.getClass().getName());
                for (Field f : rf.getClass().getDeclaredFields()) {
                    f.setAccessible(true);
                    Object v = f.get(rf);
                    if (v instanceof Method) {
                        Method m = (Method) v;
                        sb.append(" iface=").append(m.getDeclaringClass().getName())
                                .append('.').append(m.getName())
                                .append(formatParamList(m.getParameterTypes()));
                    } else if (v instanceof String && f.getType() == String.class) {
                        sb.append(' ').append(f.getName()).append('=').append(safeDbPath((String) v));
                    }
                }
            }
        } catch (Throwable error) {
            sb.append(" err=").append(error.getClass().getSimpleName());
        }
        return sb.toString();
    }

    private static void observeDownloadResponse(Object response, URI uri) {
        if (uri == null || !API_HOST.equals(uri.getHost())) {
            return;
        }
        String path = uri.getPath();
        boolean isChap = path != null && CHAP_PATH.matcher(path).find();
        if (!isChap) {
            if (isDownloadWindowActive()) {
                String safeTarget = safeRequestTarget(uri);
                boolean firstSeen;
                synchronized (DL_NET_API_LOGGED) {
                    firstSeen = DL_NET_API_LOGGED.add(safeTarget);
                }
                if (firstSeen) {
                    try {
                        int code = ((Number) response.getClass().getMethod("code").invoke(response))
                                .intValue();
                        long bytes = responseByteLength(response);
                        Log.i(TAG, "[DL-NET-API] path=" + safeTarget
                                + " http=" + code + " bytes=" + bytes);
                    } catch (Throwable ignored) {
                    }
                }
            }
            return;
        }
        try {
            int code = ((Number) response.getClass().getMethod("code").invoke(response)).intValue();
            long bytes = responseByteLength(response);
            String trace = autoOrderTrace(uri.toString());
            String autoVal = "absent";
            int eq = trace.indexOf("autoOrder=");
            if (eq >= 0) {
                int sp = trace.indexOf(' ', eq);
                autoVal = sp > eq ? trace.substring(eq + 10, sp) : trace.substring(eq + 10);
            }
            synchronized (DL_NET_LOCK) {
                dlNetWindowCount++;
                dlNetTotalCount++;
                DL_NET_AUTO_ORDERS.add(autoVal);
                DL_NET_CODES.add(code);
                if (bytes >= 0) {
                    if (bytes < dlNetMinBytes) {
                        dlNetMinBytes = bytes;
                    }
                    if (bytes > dlNetMaxBytes) {
                        dlNetMaxBytes = bytes;
                    }
                    dlNetSumBytes += bytes;
                }
                dlNetLastHitMs = System.currentTimeMillis();
                dlNetWasActive = true;
            }
            if (!isReaderWindowActive()) {
                downloadWindowUntilMs = System.currentTimeMillis() + DOWNLOAD_WINDOW_MS;
            }
        } catch (Throwable error) {
            safeError("probe9 download response observe failed", error);
        }
    }

    private static void startDownloadNetAggregator() {
        synchronized (DL_NET_LOCK) {
            if (dlNetScheduler != null) {
                return;
            }
            dlNetScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "BLBHook-Probe9-Net");
                t.setDaemon(true);
                return t;
            });
            dlNetScheduler.scheduleAtFixedRate(() -> {
                try {
                    flushDownloadNetWindow();
                } catch (Throwable ignored) {
                }
            }, 5L, 5L, TimeUnit.SECONDS);
        }
    }

    private static void flushDownloadNetWindow() {
        final long count;
        final long total;
        final String autoOrders;
        final String codes;
        final long minB;
        final long maxB;
        final long sumB;
        final boolean emitIdle;
        final long idleForMs;
        synchronized (DL_NET_LOCK) {
            count = dlNetWindowCount;
            total = dlNetTotalCount;
            autoOrders = DL_NET_AUTO_ORDERS.toString();
            codes = DL_NET_CODES.toString();
            minB = dlNetMinBytes == Long.MAX_VALUE ? -1L : dlNetMinBytes;
            maxB = dlNetMaxBytes;
            sumB = dlNetSumBytes;
            long now = System.currentTimeMillis();
            idleForMs = dlNetLastHitMs > 0 ? now - dlNetLastHitMs : 0L;
            emitIdle = count == 0 && dlNetWasActive && idleForMs >= 5000L;
            if (emitIdle) {
                dlNetWasActive = false;
            }
            dlNetWindowCount = 0L;
            DL_NET_AUTO_ORDERS.clear();
            DL_NET_CODES.clear();
            dlNetMinBytes = Long.MAX_VALUE;
            dlNetMaxBytes = -1L;
            dlNetSumBytes = 0L;
        }
        if (count > 0) {
            Log.i(TAG, formatDlNetSummary(count, total, autoOrders, codes, minB, maxB, sumB)
                    + " " + currentDaoCountInline());
        } else if (emitIdle) {
            Log.i(TAG, "[DL-NET] idle total=" + total + " idleMs=" + idleForMs
                    + " " + currentDaoCountInline());
        }
    }

    public static String formatDlNetSummary(long count, long total, String autoOrders,
            String codes, long minBytes, long maxBytes, long sumBytes) {
        return "[DL-NET] window5s count=" + count
                + " total=" + total
                + " autoOrder=" + autoOrders
                + " codes=" + codes
                + " minBytes=" + minBytes
                + " maxBytes=" + maxBytes
                + " totalBytes=" + sumBytes;
    }

    private static boolean isDownloadWindowActive() {
        return System.currentTimeMillis() <= downloadWindowUntilMs;
    }

    private static void dumpTargetDownloadStructures(ClassLoader loader) {
        for (String name : DL_STRUCT_TARGETS) {
            try {
                Class<?> type = Class.forName(name, false, loader);
                Class<?> sup = type.getSuperclass();
                Log.i(TAG, "[DL-STRUCT] class=" + name + " super="
                        + (sup == null ? "none" : sup.getName()));
                for (Constructor<?> ctor : type.getDeclaredConstructors()) {
                    Log.i(TAG, "[DL-STRUCT] ctor " + formatParamList(ctor.getParameterTypes()));
                }
                for (Field field : type.getDeclaredFields()) {
                    Log.i(TAG, "[DL-STRUCT] field " + field.getType().getName() + " " + field.getName());
                }
                for (Method method : type.getDeclaredMethods()) {
                    Log.i(TAG, "[DL-STRUCT] method " + Modifier.toString(method.getModifiers())
                            + " " + methodSignature(method));
                }
                if (name.endsWith("ViewModel") || name.endsWith("DownloadFragment")
                        || name.endsWith("OneKeyCacheFragment")
                        || "n00.a".equals(name) || "w60.a".equals(name)
                        || "zw.se".equals(name)) {
                    discoverDownloadClass(name, "struct-core");
                }
            } catch (Throwable error) {
                Log.i(TAG, "[DL-STRUCT] miss class=" + name + " err=" + error.getClass().getSimpleName());
            }
        }
    }

    private static String formatParamList(Class<?>[] params) {
        StringBuilder out = new StringBuilder("(");
        for (int i = 0; i < params.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(params[i].getName());
        }
        return out.append(')').toString();
    }

    private static void discoverDexDownloadClasses(XposedModule module, ClassLoader loader) {
        try {
            if (!(loader instanceof BaseDexClassLoader)) {
                return;
            }
            Set<String> hostDownloadClasses = new TreeSet<String>();
            Field pathListField = BaseDexClassLoader.class.getDeclaredField("pathList");
            pathListField.setAccessible(true);
            Object pathList = pathListField.get(loader);
            Field elementsField = pathList.getClass().getDeclaredField("dexElements");
            elementsField.setAccessible(true);
            Object[] elements = (Object[]) elementsField.get(pathList);
            for (Object element : elements) {
                if (element == null) {
                    continue;
                }
                Field dexFileField = element.getClass().getDeclaredField("dexFile");
                dexFileField.setAccessible(true);
                Object value = dexFileField.get(element);
                if (!(value instanceof DexFile)) {
                    continue;
                }
                Enumeration<String> entries = ((DexFile) value).entries();
                while (entries.hasMoreElements()) {
                    String name = entries.nextElement();
                    if (!(name.startsWith("com.sf.") || name.startsWith("com.dy.sf."))) {
                        continue;
                    }
                    String lower = name.toLowerCase(Locale.ROOT);
                    if (lower.contains("download") || lower.contains("onekeycache")) {
                        hostDownloadClasses.add(name);
                    }
                }
            }
            Log.i(TAG, "[DL-DEX] hostDownloadClasses=" + hostDownloadClasses.size()
                    + " names=" + hostDownloadClasses);
            for (String className : hostDownloadClasses) {
                try {
                    Class<?> type = Class.forName(className, false, loader);
                    if (Service.class.isAssignableFrom(type)) {
                        hookComponentClassLifecycle(module, loader, "Service", className);
                    } else if (Activity.class.isAssignableFrom(type)) {
                        hookComponentClassLifecycle(module, loader, "Activity", className);
                    } else if (BroadcastReceiver.class.isAssignableFrom(type)) {
                        hookComponentClassLifecycle(module, loader, "Receiver", className);
                    }
                    if (!className.contains("$R$") && !className.endsWith("$a")
                            && isMainDownloadHelperName(className)) {
                        discoverDownloadClass(className, "dex-scan");
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable error) {
            safeError("dex download class discovery failed", error);
        }
    }

    private static boolean isMainDownloadHelperName(String className) {
        String simple = simpleClassName(className);
        if (simple.contains("Adapter") || simple.contains("Binding")
                || simple.contains("ViewHolder") || simple.contains("$R$")) {
            return false;
        }
        if (className.startsWith("com.sf.ui.novel.reader.download.")
                || className.startsWith("com.sf.ui.novel.download.")
                || className.startsWith("com.sf.ui.novel.reader.onekeycache.")) {
            return true;
        }
        return simple.contains("Manager") || simple.contains("Helper")
                || simple.contains("Service") || simple.contains("ViewModel")
                || simple.contains("Downloader") || simple.contains("Task")
                || simple.contains("Worker") || simple.contains("Repository")
                || simple.contains("DownloadActivity")
                || simple.contains("DelNovelDownload")
                || simple.contains("ReaderDownload");
    }

    private static void discoverDownloadFromStack(StackTraceElement[] frames, String source) {
        if (frames == null) {
            return;
        }
        int added = 0;
        for (StackTraceElement frame : frames) {
            if (!isProducerHostFrame(frame)) {
                continue;
            }
            String name = frame.getClassName();
            if ("com.utils.a".equals(name) || name.startsWith("com.sf.model.")
                    || name.startsWith("com.dy.sf.model.") || name.equals("tw.b")
                    || "com.sf.ui.novel.detail.NovelDetailListViewModel".equals(name)
                    || "com.sf.ui.novel.detail.NovelDetailListFragment".equals(name)) {
                continue;
            }
            discoverDownloadClass(name, source);
            if (++added >= 3) {
                break;
            }
        }
    }

    private static void discoverDownloadClass(String className, String source) {
        if (className == null || className.isEmpty()) {
            return;
        }
        XposedModule module = probeModule;
        ClassLoader loader = hostClassLoader;
        if (module == null || loader == null) {
            return;
        }
        boolean alreadyHooked;
        synchronized (DL_LOCK) {
            alreadyHooked = !DL_HOOKED_CLASSES.add(className);
        }
        try {
            Class<?> type = Class.forName(className, false, loader);
            if (!"dex-scan".equals(source)) {
                dumpDownloadClassMethods(type, source);
            }
            if (alreadyHooked || dlHooksInstalled >= MAX_DL_HOOKS) {
                return;
            }
            Method[] methods = type.getDeclaredMethods();
            for (Method method : methods) {
                if (dlHooksInstalled >= MAX_DL_HOOKS) {
                    break;
                }
                if (Modifier.isAbstract(method.getModifiers())
                        || Modifier.isNative(method.getModifiers())
                        || method.isSynthetic()) {
                    continue;
                }
                if (!isDownloadMethodCandidate(type, method)) {
                    continue;
                }
                String sig = methodSignature(method);
                synchronized (DL_LOCK) {
                    if (!DL_LIFECYCLE_HOOKED.add(sig)) {
                        continue;
                    }
                    dlHooksInstalled++;
                }
                final Class<?>[] params = method.getParameterTypes();
                try {
                    module.hook(method).setId("blbhook-probe9-dl-"
                            + PROBE9_HOOK_SEQ.incrementAndGet()).intercept(chain -> {
                        Object self = chain.getThisObject();
                        Object[] args = new Object[params.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        Object result = chain.proceed();
                        try {
                            dumpDownloadClassMethods(type, "runtime-call");
                            if (allowDlCallEvent(sig)) {
                                Log.i(TAG, "[DL-CALL] " + className + '.' + method.getName()
                                        + " args=" + probeDownloadArguments(params, args)
                                        + " ret=" + safeArgSummary(result)
                                        + " stack=" + producerStackSummary(
                                        new Throwable().getStackTrace(), 6));
                            }
                        } catch (Throwable error) {
                            safeError("dl method observation failed " + method.getName(), error);
                        }
                        return result;
                    });
                } catch (Throwable error) {
                    safeError("dl method hook failed " + sig, error);
                }
            }
        } catch (Throwable error) {
            safeError("discoverDownloadClass failed " + className, error);
        }
    }

    private static void dumpDownloadClassMethods(Class<?> type, String source) {
        String name = type.getName();
        synchronized (DL_LOCK) {
            if (!DL_DUMPED_CLASSES.add(name) || dlMethodLinesDumped >= MAX_DL_METHOD_LINES) {
                return;
            }
        }
        Method[] methods = type.getDeclaredMethods();
        int loggedHere = 0;
        for (Method method : methods) {
            synchronized (DL_LOCK) {
                if (dlMethodLinesDumped >= MAX_DL_METHOD_LINES) {
                    break;
                }
                dlMethodLinesDumped++;
            }
            Log.i(TAG, "[DL-METHOD] source=" + source + " " + methodSignature(method));
            loggedHere++;
        }
        Log.i(TAG, "[DL-METHOD] class=" + name + " source=" + source
                + " declared=" + methods.length + " logged=" + loggedHere
                + " totalDumped=" + dlMethodLinesDumped + "/" + MAX_DL_METHOD_LINES);
    }

    private static boolean isDownloadMethodCandidate(Class<?> owner, Method method) {
        String name = method.getName();
        if ("toString".equals(name) || "hashCode".equals(name) || "equals".equals(name)) {
            return false;
        }
        String lower = name.toLowerCase(Locale.ROOT);
        if (lower.contains("download") || lower.contains("cache") || lower.contains("delete")
                || lower.contains("remove") || lower.contains("cancel") || lower.contains("start")
                || lower.contains("stop") || lower.contains("pause") || lower.contains("resume")
                || lower.contains("fetch") || lower.contains("submit") || lower.contains("enqueue")
                || lower.contains("del") || lower.contains("down")) {
            return true;
        }
        for (Class<?> param : method.getParameterTypes()) {
            if (param == long.class || param == Long.class
                    || List.class.isAssignableFrom(param)
                    || Collection.class.isAssignableFrom(param)) {
                return true;
            }
        }
        if ("com.sf.ui.novel.reader.download.DownloadViewModel".equals(owner.getName())
                || "com.sf.ui.novel.reader.onekeycache.OneKeyCacheViewModel".equals(owner.getName())
                || "n00.a".equals(owner.getName())
                || "w60.a".equals(owner.getName())) {
            return true;
        }
        return !Activity.class.isAssignableFrom(owner)
                && (method.getParameterTypes().length > 0 || isRxType(method.getReturnType()));
    }

    private static boolean allowDlCallEvent(String sig) {
        synchronized (DL_LOCK) {
            Integer count = DL_CALL_COUNTS.get(sig);
            if (count != null && count >= MAX_DL_EVENTS_PER_METHOD) {
                return false;
            }
            DL_CALL_COUNTS.put(sig, count == null ? 1 : count + 1);
            return true;
        }
    }

    private static void hookDownloadDaoOps(XposedModule module, Class<?> base, Class<?> dao,
            Set<String> hooked) {
        try {
            chapterContentDaoCountMethod = base == null ? null : base.getDeclaredMethod("count");
            if (chapterContentDaoCountMethod != null) {
                chapterContentDaoCountMethod.setAccessible(true);
            }
        } catch (Throwable ignored) {
        }
        try {
            chapterContentDaoCountNovelMethod = dao.getDeclaredMethod("countChapterContent", long.class);
            chapterContentDaoCountNovelMethod.setAccessible(true);
        } catch (Throwable ignored) {
        }
        for (Constructor<?> ctor : dao.getDeclaredConstructors()) {
            try {
                module.hook(ctor).setId("blbhook-probe9-dao-ctor-"
                        + PROBE9_HOOK_SEQ.incrementAndGet()).intercept(chain -> {
                    Object res = chain.proceed();
                    try {
                        Object self = chain.getThisObject();
                        if (self != null) {
                            chapterContentDaoInstance = self;
                            observeDaoInstanceIdentity(self);
                        }
                    } catch (Throwable ignored) {
                    }
                    return res;
                });
            } catch (Throwable ignored) {
            }
        }

        Class<?>[] targets = base != null ? new Class<?>[] {base, dao} : new Class<?>[] {dao};
        for (Class<?> type : targets) {
            for (Method method : type.getDeclaredMethods()) {
                String name = method.getName();
                String lower = name.toLowerCase(Locale.ROOT);
                boolean isDelete = lower.contains("delete");
                boolean isCapture = "load".equals(name) || "count".equals(name)
                        || "countChapterContent".equals(name);
                boolean isMutate = lower.contains("insert") || lower.contains("replace")
                        || lower.contains("update");
                if (!isDelete && !isCapture && !isMutate) {
                    continue;
                }
                String sig = methodSignature(method);
                if (!hooked.add(sig)) {
                    continue;
                }
                final Class<?>[] params = method.getParameterTypes();
                try {
                    module.hook(method).setId("blbhook-probe9-dao-"
                            + PROBE9_HOOK_SEQ.incrementAndGet()).intercept(chain -> {
                        Object self = chain.getThisObject();
                        if (self != null && "com.sf.model.ChapterContentDao".equals(
                                self.getClass().getName())) {
                            chapterContentDaoInstance = self;
                            observeDaoInstanceIdentity(self);
                        }
                        Object[] args = new Object[params.length];
                        for (int i = 0; i < args.length; i++) {
                            args[i] = chain.getArg(i);
                        }
                        Object result = chain.proceed();
                        try {
                            observeDaoOp(self, name, isDelete, isMutate, params, args, result);
                        } catch (Throwable error) {
                            safeError("probe9 dao observation failed " + name, error);
                        }
                        return result;
                    });
                } catch (Throwable error) {
                    safeError("probe9 dao hook failed " + sig, error);
                }
            }
        }
    }

    private static void observeDaoOp(Object self, String name, boolean isDelete, boolean isMutate,
            Class<?>[] params, Object[] args, Object result) {
        String receiver = self == null ? "static" : self.getClass().getName();
        boolean isRelevantDao = "com.sf.model.ChapterContentDao".equals(receiver)
                || "com.sf.model.ChapterDao".equals(receiver)
                || "com.sf.model.NovelDao".equals(receiver);
        if (!isRelevantDao && !isDelete) {
            return;
        }
        StackTraceElement[] frames = new Throwable().getStackTrace();
        if (isDelete) {
            Log.i(TAG, "[DL-DAO-OP] op=delete receiver=" + receiver
                    + " method=" + name
                    + " args=" + probeDownloadArguments(params, args)
                    + " ret=" + safeArgSummary(result)
                    + " stack=" + producerStackSummary(frames, 8));
            discoverDownloadFromStack(frames, "dao-delete");
            if ("com.sf.model.ChapterContentDao".equals(receiver)) {
                logDaoCount("after-" + name, currentTargetNovelId());
            }
            return;
        }
        if (isMutate && isRelevantDao) {
            String key = receiver + "." + name;
            if (allowDlCallEvent(key)) {
                Log.i(TAG, "[DL-DAO-OP] op=write receiver=" + receiver
                        + " method=" + name
                        + " args=" + probeDownloadArguments(params, args)
                        + " stack=" + producerStackSummary(frames, 8));
            }
            if ("com.sf.model.ChapterContentDao".equals(receiver)
                    || "com.sf.model.ChapterDao".equals(receiver)) {
                discoverDownloadFromStack(frames, "dao-write");
            }
            return;
        }
        if ("countChapterContent".equals(name) && args != null && args.length == 1
                && args[0] instanceof Number) {
            long nid = ((Number) args[0]).longValue();
            if (nid > 0L) {
                observedDetailNovelId = nid;
            }
            Log.i(TAG, "[DL-DAO-COUNT] hook=countChapterContent novelId="
                    + maskNumeric((Number) args[0]) + " result=" + result);
        }
    }

    private static long currentTargetNovelId() {
        long fromDetail = observedDetailNovelId;
        if (fromDetail > 0L) {
            return fromDetail;
        }
        return HostHooks.lastNovelId();
    }

    private static void captureNovelIdFromIntent(Intent intent) {
        if (intent == null || intent.getExtras() == null) {
            return;
        }
        Bundle extras = intent.getExtras();
        String[] keys = {"novelId", "novelID", "novel_id", "bookId", "bookID", "id"};
        for (String key : keys) {
            if (!extras.containsKey(key)) {
                continue;
            }
            Object val = extras.get(key);
            long parsed = -1L;
            if (val instanceof Number) {
                parsed = ((Number) val).longValue();
            } else if (val instanceof String) {
                try {
                    parsed = Long.parseLong((String) val);
                } catch (NumberFormatException ignored) {
                }
            }
            if (parsed > 0L) {
                observedDetailNovelId = parsed;
                return;
            }
        }
    }

    private static void logDaoCount(String when, long novelId) {
        Log.i(TAG, "[DL-DAO-COUNT] when=" + when + " novelId="
                + (novelId > 0L ? maskNumeric(novelId) : "none") + " " + currentDaoCountInline());
    }

    private static void observeDaoInstanceIdentity(Object dao) {
        int idHash = System.identityHashCode(dao);
        synchronized (DL_LOCK) {
            if (!DL_SEEN_DAO_INSTANCES.add(idHash)) {
                return;
            }
        }
        String countStr = "err";
        String dbDesc = "unknown";
        try {
            if (chapterContentDaoCountMethod != null) {
                countStr = String.valueOf(chapterContentDaoCountMethod.invoke(dao));
            }
        } catch (Throwable ignored) {
        }
        try {
            Object dbObj = null;
            Field dbField = findDeclaredOrSuperField(dao.getClass(), "database");
            if (dbField != null) {
                dbField.setAccessible(true);
                dbObj = dbField.get(dao);
            } else {
                Method getDb = findDeclaredOrSuperMethod(dao.getClass(), "getDatabase");
                if (getDb != null) {
                    getDb.setAccessible(true);
                    dbObj = getDb.invoke(dao);
                }
            }
            if (dbObj != null) {
                dbDesc = dbObj.getClass().getName();
                Method getPath = findDeclaredOrSuperMethod(dbObj.getClass(), "getPath");
                if (getPath != null) {
                    getPath.setAccessible(true);
                    Object pObj = getPath.invoke(dbObj);
                    if (pObj instanceof String) {
                        dbDesc = safeDbPath((String) pObj);
                    }
                } else {
                    for (Field f : dbObj.getClass().getDeclaredFields()) {
                        if (f.getType() == String.class) {
                            f.setAccessible(true);
                            Object v = f.get(dbObj);
                            if (v instanceof String && !((String) v).isEmpty()) {
                                dbDesc = f.getName() + ":" + safeDbPath((String) v);
                                break;
                            }
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        Log.i(TAG, "[DL-DAO-INST] inst=" + Integer.toHexString(idHash)
                + " db=" + dbDesc + " count=" + countStr);
        try {
            Class<?> seClass = Class.forName("zw.se", false, dao.getClass().getClassLoader());
            Field fField = seClass.getDeclaredField("F");
            fField.setAccessible(true);
            Object seObj = fField.get(null);
            if (seObj != null) {
                Field kField = seClass.getDeclaredField("k");
                Field lField = seClass.getDeclaredField("l");
                Field iField = seClass.getDeclaredField("i");
                kField.setAccessible(true);
                lField.setAccessible(true);
                iField.setAccessible(true);
                Object kDao = kField.get(seObj);
                Object lDao = lField.get(seObj);
                Object iDao = iField.get(seObj);
                Log.i(TAG, "[DL-DAO-INST] seF=" + Integer.toHexString(System.identityHashCode(seObj))
                        + " k=" + (kDao == null ? "null" : Integer.toHexString(System.identityHashCode(kDao)))
                        + " l=" + (lDao == null ? "null" : Integer.toHexString(System.identityHashCode(lDao)))
                        + " chapDao=" + (iDao == null ? "null" : Integer.toHexString(System.identityHashCode(iDao))));
            }
        } catch (Throwable error) {
            Log.i(TAG, "[DL-DAO-INST] seF-err=" + error.getClass().getSimpleName());
        }
    }

    private static Field findDeclaredOrSuperField(Class<?> type, String name) {
        Class<?> cur = type;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredField(name);
            } catch (NoSuchFieldException ignored) {
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    private static Method findDeclaredOrSuperMethod(Class<?> type, String name) {
        Class<?> cur = type;
        while (cur != null && cur != Object.class) {
            try {
                return cur.getDeclaredMethod(name);
            } catch (NoSuchMethodException ignored) {
            }
            cur = cur.getSuperclass();
        }
        return null;
    }

    private static String safeDbPath(String path) {
        int slash = path.lastIndexOf('/');
        String base = slash >= 0 ? path.substring(slash + 1) : path;
        StringBuilder out = new StringBuilder();
        int run = 0;
        for (int i = 0; i < base.length(); i++) {
            char ch = base.charAt(i);
            if (ch >= '0' && ch <= '9') {
                run++;
                if (run <= 2) {
                    out.append(ch);
                } else if (run == 3) {
                    out.append('*');
                }
            } else {
                run = 0;
                out.append(ch);
            }
        }
        return out.toString();
    }

    private static String currentDaoCountInline() {
        Object dao = chapterContentDaoInstance;
        if (dao == null) {
            return "dao=unready";
        }
        String inst = Integer.toHexString(System.identityHashCode(dao));
        String total = "err";
        String novel = "skip";
        try {
            if (chapterContentDaoCountMethod != null) {
                total = String.valueOf(chapterContentDaoCountMethod.invoke(dao));
            }
        } catch (Throwable ignored) {
        }
        long nid = currentTargetNovelId();
        if (nid > 0L && chapterContentDaoCountNovelMethod != null) {
            try {
                novel = String.valueOf(chapterContentDaoCountNovelMethod.invoke(dao, nid));
            } catch (Throwable ignored) {
                novel = "err";
            }
        }
        return "inst=" + inst + " novelCount=" + novel + " totalCount=" + total;
    }

    private static String describeIntent(Intent intent) {
        if (intent == null) {
            return "intent=null";
        }
        ComponentName comp = intent.getComponent();
        String compName = comp == null ? "none" : comp.getClassName();
        String action = intent.getAction() == null ? "none" : safeFontLabel(intent.getAction());
        Bundle extras = intent.getExtras();
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        if (extras != null) {
            for (String key : extras.keySet()) {
                try {
                    map.put(key, extras.get(key));
                } catch (Throwable error) {
                    map.put(key, "<unreadable>");
                }
            }
        }
        return "component=" + compName + " action=" + action + " extras=" + formatExtrasMap(map);
    }

    public static String formatExtrasMap(Map<String, ?> extras) {
        if (extras == null || extras.isEmpty()) {
            return "[]";
        }
        StringBuilder out = new StringBuilder("[");
        boolean first = true;
        for (Map.Entry<String, ?> entry : extras.entrySet()) {
            if (!first) {
                out.append(',');
            }
            first = false;
            out.append(safeQueryKey(String.valueOf(entry.getKey()))).append(':');
            out.append(safeArgSummary(entry.getValue()));
        }
        return out.append(']').toString();
    }

    private static String probeDownloadArguments(Class<?>[] types, Object[] args) {
        StringBuilder out = new StringBuilder("[");
        for (int i = 0; i < types.length; i++) {
            if (i > 0) {
                out.append(',');
            }
            out.append(i).append('=');
            Object val = args != null && i < args.length ? args[i] : null;
            if (val == null) {
                out.append("null(").append(types[i].getSimpleName()).append(')');
            } else {
                out.append(safeArgSummary(val));
            }
        }
        return out.append(']').toString();
    }

    private static String safeArgSummary(Object val) {
        if (val == null) {
            return "null";
        }
        if (val instanceof Number) {
            return val.getClass().getSimpleName() + '(' + maskNumeric((Number) val) + ')';
        }
        if (val instanceof Boolean) {
            return "Boolean(" + val + ')';
        }
        if (val instanceof CharSequence) {
            return val.getClass().getSimpleName() + "(len=" + ((CharSequence) val).length() + ')';
        }
        if (val instanceof Collection<?>) {
            return val.getClass().getSimpleName() + "(size=" + ((Collection<?>) val).size() + ')';
        }
        if (val instanceof Map<?, ?>) {
            return val.getClass().getSimpleName() + "(size=" + ((Map<?, ?>) val).size() + ')';
        }
        if (val instanceof long[]) {
            return "long[](len=" + ((long[]) val).length + ')';
        }
        if (val instanceof int[]) {
            return "int[](len=" + ((int[]) val).length + ')';
        }
        if (val instanceof Object[]) {
            return val.getClass().getSimpleName() + "(len=" + ((Object[]) val).length + ')';
        }
        return val.getClass().getName();
    }
}
