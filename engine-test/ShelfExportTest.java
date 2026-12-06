package io.local.blbhook.sfacg;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public final class ShelfExportTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        assertEquals("/user/Pockets?expand=novels", ShelfExport.POCKETS_PATH,
                "novel-only expansion selector");
        assertEquals("/user/NovelViews?withUnreadCount=true", ShelfExport.HISTORY_PATH,
                "host history query");
        String pockets = "{\"status\":{\"httpCode\":200},\"data\":["
                + "{\"name\":\"分组, \\\"A\\\"\\n行\",\"expand\":{\"novels\":["
                + "{\"novelId\":1,\"novelName\":\"书名,\\\"雪\\\"\\n新行\",\"authorName\":\"作者甲\","
                + "\"typeId\":7,\"charCount\":123456,\"isFinish\":false}]}},"
                + "{\"name\":\"稍后看\",\"expand\":{\"novels\":["
                + "{\"novelId\":1,\"novelName\":\"书名,\\\"雪\\\"\\n新行\",\"authorName\":\"作者甲\"},"
                + "{\"novelId\":2,\"novelName\":\"第二本\",\"authorName\":null,\"isFinish\":true},"
                + "{\"novelId\":3}]}}]}";
        String history = "{\"status\":{\"httpCode\":200},\"data\":["
                + "{\"accountId\":987654321,\"novelId\":1,\"chapterId\":999,\"unreadChapCount\":9,"
                + "\"lastViewTime\":\"2025-01-01T00:00:00\"},"
                + "{\"novelId\":1,\"chapterId\":111,\"unreadChapCount\":3,"
                + "\"lastViewTime\":\"2026-12-06T13:14:15\"},"
                + "{\"novelId\":2,\"chapterId\":222,\"unreadChapCount\":0,"
                + "\"lastViewTime\":\"2026-12-06T05:14:15Z\"},"
                + "{\"novelId\":999,\"chapterId\":333,\"unreadChapCount\":8,"
                + "\"lastViewTime\":\"2026-12-06T13:14:15+08:00\"}]}";

        List<ShelfExport.Book> books = ShelfExport.merge(pockets, history);
        assertEquals(3, books.size(), "history-only rows excluded and duplicates merged");
        ShelfExport.Book first = books.get(0);
        assertEquals("分组, \"A\"\n行 / 稍后看", first.pocket, "pocket merge");
        assertEquals("书名,\"雪\"\n新行", first.title, "CJK title");
        assertEquals("作者甲", first.author, "author");
        assertEquals("typeId=7", first.category, "available category id");
        assertEquals("123456 字 / 连载中", first.wordCountStatus, "word count/status");
        assertEquals("111", first.lastChapter, "latest chapter wins");
        assertEquals("3", first.unread, "unread count");
        assertEquals("2026-12-06T13:14:15+08:00", first.lastViewTime, "UTC+8 offset appended");

        ShelfExport.Book second = books.get(1);
        assertEquals("稍后看", second.pocket, "stable shelf order");
        assertEquals("", second.author, "missing author");
        assertEquals("已完结", second.wordCountStatus, "finish-only status");
        assertEquals("2026-12-06T13:14:15+08:00", second.lastViewTime, "UTC converted to UTC+8");
        assertEquals("", books.get(2).title, "missing title");
        assertEquals("", books.get(2).lastViewTime, "missing history");

        byte[] csvBytes = ShelfExport.csvBytes(books);
        assertTrue(csvBytes[0] == (byte) 0xEF && csvBytes[1] == (byte) 0xBB
                && csvBytes[2] == (byte) 0xBF, "CSV BOM");
        String csv = new String(csvBytes, StandardCharsets.UTF_8).substring(1);
        assertTrue(csv.startsWith("\"书架分组\",\"书名\",\"作者\",\"分类/标签\",\"字数/连载状态\","
                + "\"最后阅读章节\",\"未读章数\",\"最后阅读时间\"\r\n"), "CSV header and CRLF");
        assertTrue(csv.contains("\"分组, \"\"A\"\"\n行 / 稍后看\""), "RFC 4180 comma/quote/newline");
        assertTrue(csv.contains("\"书名,\"\"雪\"\"\n新行\""), "quoted CJK field");
        assertTrue(csv.endsWith("\r\n"), "final CRLF");
        assertEquals(4, csv.split("\\r\\n").length, "header plus three records; embedded LF is not CRLF");

        String exportedAt = "2026-12-06T13:45:00+08:00";
        String json = ShelfExport.json(books, exportedAt);
        assertTrue(json.startsWith("{\n  \"version\": 1,"), "pretty JSON");
        assertTrue(json.indexOf('\uFEFF') < 0, "JSON has no BOM");
        assertTrue(!json.contains("accountId"), "account IDs never exported");
        assertTrue(!json.contains("chapterText") && !json.contains("content"), "metadata only");
        Map<String, Object> root = (Map<String, Object>) MiniJson.parse(json);
        assertEquals(1L, root.get("version"), "JSON version");
        assertEquals(exportedAt, root.get("exportedAt"), "export timestamp");
        assertEquals(3L, root.get("count"), "JSON count");
        List<Object> jsonBooks = (List<Object>) root.get("books");
        Map<String, Object> jsonFirst = (Map<String, Object>) jsonBooks.get(0);
        assertEquals(first.title, jsonFirst.get("书名"), "JSON CJK round trip");
        assertEquals(first.lastViewTime, jsonFirst.get("最后阅读时间"), "JSON time");

        System.out.println("PASS ShelfExportTest: merge/order/missing/UTC8/CSV-BOM-RFC4180/pretty-JSON");
    }

    private static void assertEquals(Object expected, Object actual, String label) {
        if (expected == null ? actual != null : !expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + " actual=" + actual);
        }
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
    }
}
