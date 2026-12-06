package io.local.blbhook.probe;

import android.app.Activity;
import android.app.Application;
import android.content.res.AssetManager;
import android.graphics.Typeface;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import java.lang.ref.WeakReference;
import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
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
    public static final boolean ENABLED = true;

    private static final String TAG = "BLBHook";
    private static final String API_HOST = "api.sfacg.com";
    private static final long PEEK_CAP_BYTES = 4L * 1024L * 1024L;
    private static final int MAX_VIEW_DEPTH = 16;
    private static final int MAX_VIEWS = 6000;
    private static final int MAX_FONT_ASSETS = 10;
    private static final Pattern CHAP_PATH = Pattern.compile("^/Chaps/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern SHELF_PATH = Pattern.compile("^/user/(Pockets|NovelViews)", Pattern.CASE_INSENSITIVE);
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);
    private static final Object FONT_LOCK = new Object();
    private static final Set<String> LOGGED_FONT_ASSETS = new HashSet<String>();
    private static volatile WeakReference<Activity> resumedReader = new WeakReference<Activity>(null);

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
        Log.i(TAG, "[CHAP-PROBE] hooks installed network=" + network
                + " reader=" + reader + " fonts=" + fonts);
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
        if (!API_HOST.equals(uri.getHost())) {
            return;
        }
        String path = uri.getPath();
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
            Log.i(TAG, "[SHELF-PROBE] path=/user/" + shelfMatcher.group(1)
                    + " http=" + code + " bytes=" + bytes);
            for (String line : shelfSchemaLines(body)) {
                Log.i(TAG, line);
            }
        }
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
        }
        return lines;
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
        for (Map.Entry<?, ?> entry : ((Map<?, ?>) first).entrySet()) {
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
            if (!method.getName().equals("createFromAsset") || parameters.length < 2
                    || !AssetManager.class.isAssignableFrom(parameters[0])
                    || parameters[1] != String.class) {
                continue;
            }
            module.hook(method).setId("blbhook-chapter-probe-font-asset-" + assetHooks).intercept(chain -> {
                Object result = chain.proceed();
                try {
                    Object path = chain.getArg(1);
                    if (path instanceof String) {
                        observeFont((String) path);
                    }
                } catch (Throwable error) {
                    safeError("font asset observation failed", error);
                }
                return result;
            });
            assetHooks++;
        }
        Method build = Typeface.Builder.class.getDeclaredMethod("build");
        module.hook(build).setId("blbhook-chapter-probe-font-builder").intercept(chain -> {
            Object result = chain.proceed();
            try {
                observeFont("builder");
            } catch (Throwable error) {
                safeError("font builder observation failed", error);
            }
            return result;
        });
        return "createFromAsset=" + assetHooks + " Builder.build";
    }

    private static void observeFont(String asset) {
        Activity reader = resumedReader.get();
        if (reader == null || reader.isFinishing() || reader.isDestroyed()) {
            return;
        }
        synchronized (FONT_LOCK) {
            if (LOGGED_FONT_ASSETS.contains(asset) || LOGGED_FONT_ASSETS.size() >= MAX_FONT_ASSETS) {
                return;
            }
            LOGGED_FONT_ASSETS.add(asset);
        }
        String safeAsset = asset.replace('\r', ' ').replace('\n', ' ').replace('\t', ' ');
        Log.i(TAG, "[FONT-PROBE] asset=" + safeAsset
                + " stack=" + stackSummary(new Throwable().getStackTrace()));
    }

    public static String stackSummary(StackTraceElement[] frames) {
        StringBuilder out = new StringBuilder();
        int count = 0;
        for (StackTraceElement frame : frames) {
            String className = frame.getClassName();
            if (className.startsWith("android.") || className.startsWith("io.local.blbhook.")) {
                continue;
            }
            if (count > 0) {
                out.append('|');
            }
            out.append(className).append('.').append(frame.getMethodName());
            count++;
            if (count == 6) {
                break;
            }
        }
        return out.toString();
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
        View decor = activity.getWindow().getDecorView();
        decor.postDelayed(() -> inspectReader(activity), 1500L);
        decor.postDelayed(() -> inspectReader(activity), 4000L);
    }

    private static void clearReader(Object self) {
        if (!(self instanceof Activity)) {
            return;
        }
        Activity activity = (Activity) self;
        Activity reader = resumedReader.get();
        if (reader == activity) {
            resumedReader = new WeakReference<Activity>(null);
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
