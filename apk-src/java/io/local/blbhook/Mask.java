package io.local.blbhook;

import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;

final class Mask {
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
                || normalized.contains("auth")) {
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
