package io.local.blbhook.sfacg;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class ShelfExport {
    public static final String POCKETS_PATH = "/user/Pockets?expand=novels";
    public static final String HISTORY_PATH = "/user/NovelViews?withUnreadCount=true";

    private static final ZoneOffset UTC8 = ZoneOffset.ofHours(8);
    private static final DateTimeFormatter ISO_UTC8 = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");
    private static final String[] COLUMNS = {
            "书架分组", "书名", "作者", "分类/标签", "字数/连载状态", "最后阅读章节", "未读章数", "最后阅读时间"
    };

    public static final class Book {
        public String novelId = "";
        public String pocket = "";
        public String title = "";
        public String author = "";
        public String category = "";
        public String wordCountStatus = "";
        public String lastChapter = "";
        public String unread = "";
        public String lastViewTime = "";

        void addPocket(String name) {
            if (name.isEmpty()) {
                return;
            }
            if (pocket.isEmpty()) {
                pocket = name;
            } else if (!pocket.equals(name) && !pocket.contains(" / " + name)
                    && !pocket.contains(name + " / ")) {
                pocket += " / " + name;
            }
        }
    }

    private static final class MutableBook {
        final Book book = new Book();
        boolean hasWordCount;
        boolean hasFinish;
        long wordCount;
        boolean finished;
    }

    private ShelfExport() {
    }

    public static List<Book> merge(String pocketsJson, String historyJson) {
        Map<String, MutableBook> byNovel = new LinkedHashMap<String, MutableBook>();
        List<MutableBook> ordered = new ArrayList<MutableBook>();
        List<Object> pockets = dataArray(pocketsJson);
        int anonymous = 0;
        for (Object pocketValue : pockets) {
            Map<String, Object> pocket = map(pocketValue);
            String pocketName = string(pocket.get("name"));
            Map<String, Object> expand = map(pocket.get("expand"));
            List<Object> novels = list(expand.get("novels"));
            for (Object novelValue : novels) {
                Map<String, Object> novel = map(novelValue);
                String novelId = string(novel.get("novelId"));
                String key = novelId.isEmpty() ? "anonymous:" + (++anonymous) : novelId;
                MutableBook mutable = byNovel.get(key);
                if (mutable == null) {
                    mutable = new MutableBook();
                    byNovel.put(key, mutable);
                    ordered.add(mutable);
                }
                Book book = mutable.book;
                book.novelId = novelId;
                book.addPocket(pocketName);
                if (book.title.isEmpty()) {
                    book.title = string(novel.get("novelName"));
                }
                if (book.author.isEmpty()) {
                    book.author = string(novel.get("authorName"));
                }
                if (book.category.isEmpty()) {
                    book.category = category(novel);
                }
                if (!mutable.hasWordCount && novel.get("charCount") instanceof Number) {
                    mutable.wordCount = ((Number) novel.get("charCount")).longValue();
                    mutable.hasWordCount = true;
                }
                if (!mutable.hasFinish && novel.get("isFinish") instanceof Boolean) {
                    mutable.finished = Boolean.TRUE.equals(novel.get("isFinish"));
                    mutable.hasFinish = true;
                }
            }
        }

        Map<String, Map<String, Object>> latestHistory = new LinkedHashMap<String, Map<String, Object>>();
        for (Object historyValue : dataArray(historyJson)) {
            Map<String, Object> history = map(historyValue);
            String novelId = string(history.get("novelId"));
            if (novelId.isEmpty()) {
                continue;
            }
            Map<String, Object> previous = latestHistory.get(novelId);
            if (previous == null || compareTimes(string(history.get("lastViewTime")),
                    string(previous.get("lastViewTime"))) >= 0) {
                latestHistory.put(novelId, history);
            }
        }

        List<Book> result = new ArrayList<Book>(ordered.size());
        for (MutableBook mutable : ordered) {
            Book book = mutable.book;
            StringBuilder countStatus = new StringBuilder();
            if (mutable.hasWordCount) {
                countStatus.append(mutable.wordCount).append(" 字");
            }
            if (mutable.hasFinish) {
                if (countStatus.length() > 0) {
                    countStatus.append(" / ");
                }
                countStatus.append(mutable.finished ? "已完结" : "连载中");
            }
            book.wordCountStatus = countStatus.toString();
            Map<String, Object> history = latestHistory.get(book.novelId);
            if (history != null) {
                book.lastChapter = string(history.get("chapterId"));
                book.unread = string(history.get("unreadChapCount"));
                book.lastViewTime = formatTime(string(history.get("lastViewTime")));
            }
            result.add(book);
        }
        return result;
    }

    public static byte[] csvBytes(List<Book> books) {
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        output.write(0xEF);
        output.write(0xBB);
        output.write(0xBF);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < COLUMNS.length; i++) {
            if (i > 0) {
                text.append(',');
            }
            appendCsv(text, COLUMNS[i]);
        }
        text.append("\r\n");
        for (Book book : books) {
            String[] fields = {book.pocket, book.title, book.author, book.category,
                    book.wordCountStatus, book.lastChapter, book.unread, book.lastViewTime};
            for (int i = 0; i < fields.length; i++) {
                if (i > 0) {
                    text.append(',');
                }
                appendCsv(text, fields[i]);
            }
            text.append("\r\n");
        }
        byte[] bytes = text.toString().getBytes(StandardCharsets.UTF_8);
        output.write(bytes, 0, bytes.length);
        return output.toByteArray();
    }

    public static String json(List<Book> books, String exportedAt) {
        Map<String, Object> root = new LinkedHashMap<String, Object>();
        root.put("version", 1L);
        root.put("exportedAt", exportedAt == null ? "" : exportedAt);
        root.put("count", (long) books.size());
        List<Object> items = new ArrayList<Object>(books.size());
        for (Book book : books) {
            Map<String, Object> item = new LinkedHashMap<String, Object>();
            item.put(COLUMNS[0], book.pocket);
            item.put(COLUMNS[1], book.title);
            item.put(COLUMNS[2], book.author);
            item.put(COLUMNS[3], book.category);
            item.put(COLUMNS[4], book.wordCountStatus);
            item.put(COLUMNS[5], book.lastChapter);
            item.put(COLUMNS[6], book.unread);
            item.put(COLUMNS[7], book.lastViewTime);
            items.add(item);
        }
        root.put("books", items);
        StringBuilder output = new StringBuilder();
        writePretty(root, output, 0);
        output.append('\n');
        return output.toString();
    }

    private static List<Object> dataArray(String json) {
        Object parsed = MiniJson.parse(json);
        Map<String, Object> root = map(parsed);
        return list(root.get("data"));
    }

    private static String category(Map<String, Object> novel) {
        String typeId = string(novel.get("typeId"));
        if (!typeId.isEmpty() && !"0".equals(typeId)) {
            return "typeId=" + typeId;
        }
        String categoryId = string(novel.get("categoryId"));
        return categoryId.isEmpty() || "0".equals(categoryId) ? "" : "categoryId=" + categoryId;
    }

    private static int compareTimes(String left, String right) {
        try {
            return toInstant(left).compareTo(toInstant(right));
        } catch (Throwable ignored) {
            return left.compareTo(right);
        }
    }

    private static String formatTime(String value) {
        if (value.isEmpty()) {
            return "";
        }
        try {
            return OffsetDateTime.ofInstant(toInstant(value), UTC8).format(ISO_UTC8);
        } catch (Throwable ignored) {
            return value;
        }
    }

    private static Instant toInstant(String value) {
        if (value.endsWith("Z") || value.matches(".*[+-]\\d\\d:\\d\\d$")) {
            return OffsetDateTime.parse(value, DateTimeFormatter.ISO_OFFSET_DATE_TIME).toInstant();
        }
        return LocalDateTime.parse(value, DateTimeFormatter.ISO_LOCAL_DATE_TIME)
                .toInstant(UTC8);
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> map(Object value) {
        return value instanceof Map ? (Map<String, Object>) value : new LinkedHashMap<String, Object>();
    }

    @SuppressWarnings("unchecked")
    private static List<Object> list(Object value) {
        return value instanceof List ? (List<Object>) value : new ArrayList<Object>();
    }

    private static String string(Object value) {
        if (value == null) {
            return "";
        }
        if (value instanceof Double || value instanceof Float) {
            double number = ((Number) value).doubleValue();
            if (number == Math.rint(number)) {
                return String.valueOf((long) number);
            }
        }
        return String.valueOf(value);
    }

    private static void appendCsv(StringBuilder output, String value) {
        output.append('"');
        String safe = value == null ? "" : value;
        for (int i = 0; i < safe.length(); i++) {
            char c = safe.charAt(i);
            if (c == '"') {
                output.append("\"\"");
            } else {
                output.append(c);
            }
        }
        output.append('"');
    }

    private static void writePretty(Object value, StringBuilder output, int depth) {
        if (value instanceof Map) {
            Map<?, ?> map = (Map<?, ?>) value;
            if (map.isEmpty()) {
                output.append("{}");
                return;
            }
            output.append("{\n");
            int index = 0;
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                indent(output, depth + 1);
                output.append(MiniJson.stringify(String.valueOf(entry.getKey()))).append(": ");
                writePretty(entry.getValue(), output, depth + 1);
                if (++index < map.size()) {
                    output.append(',');
                }
                output.append('\n');
            }
            indent(output, depth);
            output.append('}');
        } else if (value instanceof List) {
            List<?> list = (List<?>) value;
            if (list.isEmpty()) {
                output.append("[]");
                return;
            }
            output.append("[\n");
            for (int i = 0; i < list.size(); i++) {
                indent(output, depth + 1);
                writePretty(list.get(i), output, depth + 1);
                if (i + 1 < list.size()) {
                    output.append(',');
                }
                output.append('\n');
            }
            indent(output, depth);
            output.append(']');
        } else {
            output.append(MiniJson.stringify(value));
        }
    }

    private static void indent(StringBuilder output, int depth) {
        for (int i = 0; i < depth; i++) {
            output.append("  ");
        }
    }
}
