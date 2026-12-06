package io.local.blbhook.probe;

import android.app.Activity;
import android.app.Application;
import android.content.res.AssetManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RecordingCanvas;
import android.graphics.Typeface;
import android.text.Layout;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.io.File;
import java.lang.ref.WeakReference;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.libxposed.api.XposedModule;
import io.local.blbhook.sfacg.MiniJson;

public final class ChapterProbe {
    public static final boolean ENABLED = false;

    private static final String TAG = "BLBHook";
    private static final String API_HOST = "api.sfacg.com";
    private static final long PEEK_CAP_BYTES = 4L * 1024L * 1024L;
    private static final int MAX_VIEW_DEPTH = 16;
    private static final int MAX_VIEWS = 6000;
    private static final int MAX_FONT_EVENTS = 100;
    private static final long READER_WINDOW_MS = 25000L;
    private static final Pattern CHAP_PATH = Pattern.compile("^/Chaps/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELF_PATH = Pattern.compile("^/user/(Pockets|NovelViews)", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE_FILE = Pattern.compile("(?i)^.+\\.(jpg|jpeg|png|webp|gif|avif|bmp|heic|heif)$");
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object FONT_LOCK = new Object();
    private static final Set<String> LOGGED_FONT_EVENTS = new HashSet<String>();
    private static final Map<Typeface, String> TYPEFACE_SOURCES = new IdentityHashMap<Typeface, String>();
    private static final Map<Typeface.Builder, String> BUILDER_SOURCES = new IdentityHashMap<Typeface.Builder, String>();
    private static final Map<String, Integer> DRAW_HOOK_COUNTS = new LinkedHashMap<String, Integer>();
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
        Log.i(TAG, "[CHAP-PROBE] hooks installed network=" + network
                + " reader=" + reader + " fonts=" + fonts + " draw=" + draw);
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

    private static String installReader(XposedModule module) throws Exception {
        Method onResume = Activity.class.getDeclaredMethod("onResume");
        module.hook(onResume).setId("blbhook-chapter-probe-reader").intercept(chain -> {
            Object result = chain.proceed();
            try {
                observeReader(chain.getThisObject());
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
        return "Activity.onResume/onPause";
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
        resumedReader = new WeakReference<Activity>(activity);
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
                activeReaderSession = null;
            }
        }
    }

    private static void summarizeReader(ReaderSession session, int elapsedSeconds) {
        if (activeReaderSession != session || resumedReader.get() != session.activity) {
            return;
        }
        Log.i(TAG, session.census.summary(elapsedSeconds, session.layoutCensus));
        if (elapsedSeconds == 25) {
            activeReaderSession = null;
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
        final DrawCensus census = new DrawCensus();
        final DrawCensus layoutCensus = new DrawCensus();

        ReaderSession(Activity activity, long endAt) {
            this.activity = activity;
            this.endAt = endAt;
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
}
