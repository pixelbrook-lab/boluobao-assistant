package io.local.blbhook.export;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import io.local.blbhook.sfacg.MiniJson;

public final class ExportCatalog {
    public static final int MAX_RESPONSE_CHARS = 4 * 1024 * 1024;

    public static final class Chapter {
        public final long chapId;
        public final String title;
        public final long order;

        Chapter(long chapId, String title, long order) {
            this.chapId = chapId;
            this.title = title;
            this.order = order;
        }
    }

    public static final class Volume {
        public final String title;
        public final List<Chapter> chapters;

        Volume(String title, List<Chapter> chapters) {
            this.title = title;
            this.chapters = Collections.unmodifiableList(chapters);
        }
    }

    public static final class Catalog {
        public final long novelId;
        public final String title;
        public final String author;
        public final List<Volume> volumes;

        Catalog(String title, String author, List<Volume> volumes) {
            this(0L, title, author, volumes);
        }

        Catalog(long novelId, String title, String author, List<Volume> volumes) {
            this.novelId = Math.max(0L, novelId);
            this.title = title;
            this.author = author;
            this.volumes = Collections.unmodifiableList(volumes);
        }

        public int chapterCount() {
            int total = 0;
            for (Volume volume : volumes) {
                total += volume.chapters.size();
            }
            return total;
        }
    }

    private ExportCatalog() {
    }

    public static Catalog parse(String detailJson, String dirsJson) {
        return parse(0L, detailJson, dirsJson);
    }

    public static Catalog parse(long novelId, String detailJson, String dirsJson) {
        checkSize(detailJson);
        checkSize(dirsJson);
        Map<String, Object> detail = requiredMap(requiredRoot(detailJson).get("data"),
                "detail.data");
        long resolvedNovelId = novelId > 0L ? novelId : optionalPositiveLong(detail.get("novelId"));
        String title = requiredText(first(detail, "novelName", "title"), "detail title");
        String author = optionalText(detail.get("authorName"));

        Map<String, Object> dirs = requiredMap(requiredRoot(dirsJson).get("data"), "dirs.data");
        List<Object> volumeValues = requiredList(dirs.get("volumeList"), "dirs.volumeList");
        if (volumeValues.isEmpty()) {
            throw new IllegalArgumentException("Directory has no volumes");
        }
        List<Volume> volumes = new ArrayList<Volume>(volumeValues.size());
        for (int volumeIndex = 0; volumeIndex < volumeValues.size(); volumeIndex++) {
            Map<String, Object> volumeValue = requiredMap(volumeValues.get(volumeIndex),
                    "volume " + volumeIndex);
            String volumeTitle = requiredText(volumeValue.get("title"),
                    "volume title " + volumeIndex);
            List<Object> chapterValues = requiredList(volumeValue.get("chapterList"),
                    "chapterList " + volumeIndex);
            List<Chapter> chapters = new ArrayList<Chapter>(chapterValues.size());
            for (int chapterIndex = 0; chapterIndex < chapterValues.size(); chapterIndex++) {
                Map<String, Object> chapterValue = requiredMap(chapterValues.get(chapterIndex),
                        "chapter " + volumeIndex + "/" + chapterIndex);
                Object idValue = chapterValue.containsKey("chapId")
                        ? chapterValue.get("chapId") : chapterValue.get("chapterId");
                long chapId = requiredPositiveLong(idValue,
                        "chapter id " + volumeIndex + "/" + chapterIndex);
                String chapterTitle = requiredText(chapterValue.get("title"),
                        "chapter title " + volumeIndex + "/" + chapterIndex);
                long order = chapterValue.get("order") instanceof Number
                        ? ((Number) chapterValue.get("order")).longValue() : chapterIndex;
                chapters.add(new Chapter(chapId, chapterTitle, order));
            }
            volumes.add(new Volume(volumeTitle, chapters));
        }
        Catalog catalog = new Catalog(resolvedNovelId, title, author, volumes);
        if (catalog.chapterCount() == 0) {
            throw new IllegalArgumentException("Directory has no chapters");
        }
        return catalog;
    }

    private static void checkSize(String value) {
        if (value == null || value.isEmpty()) {
            throw new IllegalArgumentException("Empty catalog response");
        }
        if (value.length() > MAX_RESPONSE_CHARS) {
            throw new IllegalArgumentException("Catalog response exceeds 4 MiB-class limit");
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requiredRoot(String json) {
        final Object parsed;
        try {
            parsed = MiniJson.parse(json);
        } catch (IllegalArgumentException error) {
            throw error;
        } catch (Throwable error) {
            throw new IllegalArgumentException("Invalid catalog JSON", error);
        }
        return requiredMap(parsed, "root");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> requiredMap(Object value, String label) {
        if (!(value instanceof Map)) {
            throw new IllegalArgumentException("Expected object: " + label);
        }
        return (Map<String, Object>) value;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> requiredList(Object value, String label) {
        if (!(value instanceof List)) {
            throw new IllegalArgumentException("Expected array: " + label);
        }
        return (List<Object>) value;
    }

    private static Object first(Map<String, Object> value, String... keys) {
        for (String key : keys) {
            Object candidate = value.get(key);
            if (candidate != null) {
                return candidate;
            }
        }
        return null;
    }

    private static String requiredText(Object value, String label) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("Expected non-empty text: " + label);
        }
        return ((String) value).trim();
    }

    private static String optionalText(Object value) {
        return value instanceof String ? ((String) value).trim() : "";
    }

    private static long optionalPositiveLong(Object value) {
        if (value == null) {
            return 0L;
        }
        try {
            return requiredPositiveLong(value, "optional id");
        } catch (IllegalArgumentException ignored) {
            return 0L;
        }
    }

    private static long requiredPositiveLong(Object value, String label) {
        final long result;
        try {
            if (value instanceof BigDecimal) {
                result = ((BigDecimal) value).longValueExact();
            } else if (value instanceof Number) {
                double decimal = ((Number) value).doubleValue();
                result = ((Number) value).longValue();
                if (!Double.isFinite(decimal) || decimal != (double) result) {
                    throw new IllegalArgumentException("Expected integer: " + label);
                }
            } else if (value instanceof String) {
                result = Long.parseLong((String) value);
            } else {
                throw new IllegalArgumentException("Expected numeric id: " + label);
            }
        } catch (ArithmeticException | NumberFormatException error) {
            throw new IllegalArgumentException("Invalid integer: " + label, error);
        }
        if (result <= 0L) {
            throw new IllegalArgumentException("Expected positive id: " + label);
        }
        return result;
    }
}
