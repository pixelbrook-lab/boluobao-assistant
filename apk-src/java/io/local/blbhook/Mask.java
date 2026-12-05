package io.local.blbhook;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.local.blbhook.sfacg.MiniJson;

public final class Mask {
    private Mask() {
    }

    static String mask(String value) {
        if (value == null) {
            return "null";
        }
        if (value.length() <= 12) {
            return value;
        }
        return value.substring(0, 4) + "…(len=" + value.length() + ")";
    }

    static String forKey(String key, String value) {
        String normalized = key == null ? "" : key.toLowerCase(Locale.ROOT);
        if (normalized.contains("cookie")) {
            return cookieNames(value);
        }
        if (normalized.contains("token")
                || normalized.contains("session")
                || normalized.contains("security")
                || normalized.contains("secret")
                || normalized.contains("authorization")
                || normalized.contains("auth")
                || normalized.contains("account")
                || normalized.contains("nick")
                || normalized.equals("uid")
                || normalized.contains("userid")
                || normalized.contains("user_id")
                || normalized.contains("deviceid")
                || normalized.contains("device_id")) {
            return secret(value);
        }
        return mask(value);
    }

    static String header(String name, String value) {
        if ("cookie".equalsIgnoreCase(name)) {
            return cookieNames(value);
        }
        return forKey(name, value);
    }

    static String url(String value) {
        if (value == null) {
            return "null";
        }
        int queryStart = value.indexOf('?');
        if (queryStart < 0 || queryStart == value.length() - 1) {
            return value;
        }
        StringBuilder out = new StringBuilder(value.substring(0, queryStart + 1));
        String query = value.substring(queryStart + 1);
        String[] parts = query.split("&", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i > 0) {
                out.append('&');
            }
            String part = parts[i];
            int equals = part.indexOf('=');
            if (equals < 0) {
                out.append(part);
                continue;
            }
            String key = part.substring(0, equals);
            out.append(key).append('=').append(forKey(key, part.substring(equals + 1)));
        }
        return out.toString();
    }

    public static String json(String value) {
        if (value == null) {
            return "null";
        }
        try {
            String result = MiniJson.stringify(sanitizeJson(MiniJson.parse(value), null));
            return result.length() > 1500 ? result.substring(0, 1500) + "…" : result;
        } catch (RuntimeException ignored) {
            return "<non-json body len=" + value.length() + ">";
        }
    }

    private static Object sanitizeJson(Object value, String key) {
        if (key != null && isSensitiveKey(key)) {
            return value == null ? null : "…";
        }
        if (value instanceof Map) {
            Map<String, Object> result = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> entry : ((Map<?, ?>) value).entrySet()) {
                String childKey = String.valueOf(entry.getKey());
                result.put(childKey, sanitizeJson(entry.getValue(), childKey));
            }
            return result;
        }
        if (value instanceof List) {
            List<Object> result = new ArrayList<Object>();
            for (Object item : (List<?>) value) {
                result.add(sanitizeJson(item, key));
            }
            return result;
        }
        return value;
    }

    private static boolean isSensitiveKey(String key) {
        String normalized = key.toLowerCase(Locale.ROOT);
        return normalized.contains("account") || normalized.contains("token")
                || normalized.contains("cookie") || normalized.contains("nick")
                || normalized.contains("session") || normalized.contains("security")
                || normalized.contains("secret") || normalized.contains("authorization")
                || normalized.contains("auth") || normalized.equals("uid")
                || normalized.contains("userid") || normalized.contains("user_id")
                || normalized.contains("deviceid") || normalized.contains("device_id");
    }

    private static String secret(String value) {
        if (value == null) {
            return "null";
        }
        if (value.length() <= 12) {
            return "…(len=" + value.length() + ")";
        }
        return mask(value);
    }

    private static String cookieNames(String value) {
        if (value == null) {
            return "null";
        }
        Set<String> names = new LinkedHashSet<>();
        for (String part : value.split(";")) {
            String item = part.trim();
            if (item.isEmpty()) {
                continue;
            }
            int equals = item.indexOf('=');
            String name = equals < 0 ? item : item.substring(0, equals).trim();
            if (!name.isEmpty()) {
                names.add(name);
            }
        }
        return String.join(",", names);
    }
}
