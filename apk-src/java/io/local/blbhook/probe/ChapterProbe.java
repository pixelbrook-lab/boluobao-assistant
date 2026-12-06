package io.local.blbhook.probe;

import android.app.Activity;
import android.app.Application;
import android.graphics.Typeface;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.TextView;

import java.lang.reflect.Method;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.HashSet;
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
    private static final int MAX_VIEW_DEPTH = 12;
    private static final int MAX_VIEWS = 4000;
    private static final Pattern CHAP_PATH = Pattern.compile("^/Chaps/(\\d+)", Pattern.CASE_INSENSITIVE);
    private static final AtomicBoolean INSTALLED = new AtomicBoolean(false);

    private ChapterProbe() {
    }

    public static void install(XposedModule module, Application application) {
        if (!ENABLED || module == null || application == null
                || !INSTALLED.compareAndSet(false, true)) {
            return;
        }
        String network = "failed";
        String reader = "failed";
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
        Log.i(TAG, "[CHAP-PROBE] hooks installed network=" + network + " reader=" + reader);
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
        Matcher matcher = path == null ? null : CHAP_PATH.matcher(path);
        if (matcher == null || !matcher.find()) {
            return;
        }
        String id = matcher.group(1);
        Object peeked = response.getClass().getMethod("peekBody", long.class)
                .invoke(response, PEEK_CAP_BYTES);
        String body = (String) peeked.getClass().getMethod("string").invoke(peeked);
        int code = ((Number) response.getClass().getMethod("code").invoke(response)).intValue();
        int bytes = body.getBytes(StandardCharsets.UTF_8).length;
        Log.i(TAG, "[CHAP-PROBE] path=/Chaps/" + maskId(id) + " http=" + code + " bytes=" + bytes);
        inspectJson(body);
    }

    private static void inspectJson(String body) {
        Object parsed = MiniJson.parse(body);
        if (!(parsed instanceof Map)) {
            Log.i(TAG, "[CHAP-PROBE] jsonRoot=" + typeName(parsed));
            return;
        }
        Map<?, ?> root = (Map<?, ?>) parsed;
        StringBuilder keys = new StringBuilder("[CHAP-PROBE] keys=[");
        boolean first = true;
        for (Object key : root.keySet()) {
            if (!first) {
                keys.append(',');
            }
            first = false;
            keys.append(String.valueOf(key));
        }
        keys.append(']');
        Log.i(TAG, keys.toString());

        Object expandValue = root.get("expand");
        Map<?, ?> expand = expandValue instanceof Map ? (Map<?, ?>) expandValue : null;
        StringBuilder fields = new StringBuilder("[CHAP-PROBE] fields");
        appendField(fields, "expand", root, "expand", true, false);
        appendField(fields, "content", root, "content", true, false);
        appendField(fields, "expand.content", expand, "content", expand != null, false);
        appendField(fields, "expand.isContentEncrypted", expand, "isContentEncrypted", expand != null, true);
        Log.i(TAG, fields.toString());

        StringBuilder extras = new StringBuilder("[CHAP-PROBE] extras");
        appendId(extras, "chapId", root);
        appendId(extras, "novelId", root);
        boolean paragraphsPresent = expand != null && expand.containsKey("paragraphs");
        Object paragraphs = paragraphsPresent ? expand.get("paragraphs") : null;
        extras.append(" expand.paragraphs.present=").append(paragraphsPresent)
                .append(" expand.paragraphs.array=").append(paragraphs instanceof List);
        if (paragraphs instanceof List) {
            extras.append(" expand.paragraphs.length=").append(((List<?>) paragraphs).size());
        }
        Log.i(TAG, extras.toString());

        Object content = expand == null ? null : expand.get("content");
        String source = "expand.content";
        if (!(content instanceof String)) {
            content = root.get("content");
            source = "content";
        }
        if (!(content instanceof String)) {
            content = "";
            source = "none";
        }
        Log.i(TAG, "[CHAP-PROBE] contentSource=" + source + " " + rangeHistogram((String) content));
    }

    private static void appendField(StringBuilder out, String label, Map<?, ?> map, String key,
            boolean parentPresent, boolean includeBoolean) {
        boolean present = parentPresent && map != null && map.containsKey(key);
        Object value = present ? map.get(key) : null;
        out.append(' ').append(label).append(".present=").append(present);
        if (!present) {
            return;
        }
        out.append(' ').append(label).append(".type=").append(typeName(value));
        if (value instanceof String) {
            out.append(' ').append(label).append(".length=").append(((String) value).length());
        }
        if (includeBoolean && value instanceof Boolean) {
            out.append(' ').append(label).append(".value=").append(value);
        }
    }

    private static void appendId(StringBuilder out, String key, Map<?, ?> root) {
        boolean present = root.containsKey(key);
        Object value = present ? root.get(key) : null;
        out.append(' ').append(key).append(".present=").append(present);
        if (present) {
            out.append(' ').append(key).append(".type=").append(typeName(value));
        }
        if (value instanceof Number) {
            out.append(' ').append(key).append(".value=").append(maskId(String.valueOf(value)));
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
        return "Activity.onResume";
    }

    private static void observeReader(Object self) {
        if (!(self instanceof Activity)) {
            return;
        }
        Activity activity = (Activity) self;
        if (!isReaderActivity(activity.getClass().getName())) {
            return;
        }
        View decor = activity.getWindow().getDecorView();
        decor.postDelayed(() -> inspectReader(activity), 1500L);
        decor.postDelayed(() -> inspectReader(activity), 4000L);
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
            TextView longestView = null;
            String longestText = null;
            int visited = 0;
            while (!queue.isEmpty() && visited < MAX_VIEWS) {
                ViewNode node = queue.removeFirst();
                visited++;
                View view = node.view;
                if (view instanceof TextView && !(view instanceof EditText)) {
                    TextView textView = (TextView) view;
                    CharSequence chars = textView.getText();
                    if (chars != null && chars.length() >= 300
                            && (longestText == null || chars.length() > longestText.length())) {
                        longestView = textView;
                        longestText = chars.toString();
                    }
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
            String activityName = activity.getClass().getName();
            if (longestView == null) {
                Log.i(TAG, "[READER-PROBE] activity=" + activityName
                        + " qualifyingTextView=false visited=" + visited);
                return;
            }
            Typeface typeface = longestView.getTypeface();
            StringBuilder out = new StringBuilder("[READER-PROBE] activity=")
                    .append(activityName)
                    .append(" view=").append(longestView.getClass().getName())
                    .append(" textLen=").append(longestText.length())
                    .append(' ').append(rangeHistogram(longestText))
                    .append(" typeface=").append(typeface == null ? "null" : typeface.getClass().getName())
                    .append(" style=").append(typeface == null ? -1 : typeface.getStyle())
                    .append(" typefaceNull=").append(typeface == null)
                    .append(" defaultRef=").append(typeface == Typeface.DEFAULT)
                    .append(" defaultBoldRef=").append(typeface == Typeface.DEFAULT_BOLD)
                    .append(" serifRef=").append(typeface == Typeface.SERIF)
                    .append(" sansSerifRef=").append(typeface == Typeface.SANS_SERIF)
                    .append(" monospaceRef=").append(typeface == Typeface.MONOSPACE);
            Log.i(TAG, out.toString());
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
                + " htmlImg=" + countOccurrences(text, "<img")
                + " htmlP=" + countOccurrences(text, "<p")
                + " distinctExtA=" + distinctExtA.size();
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
}
