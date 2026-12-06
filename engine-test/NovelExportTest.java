package io.local.blbhook.export;

import java.io.StringWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

public final class NovelExportTest {
    public static void main(String[] args) throws Exception {
        testCatalog();
        testPlainText();
        testFileNames();
        testTaskSuccessSkipAndOrder();
        testTaskCancellation();
        System.out.println("PASS NovelExportTest: catalog/HTML/order/skip/report/filename/fake-DAO/cancel");
    }

    private static void testCatalog() {
        String detail = "{\"status\":{\"httpCode\":200},\"data\":{"
                + "\"novelName\":\"雪の書\",\"authorName\":\"作者\"}}";
        String dirs = "{\"status\":{\"httpCode\":200},\"data\":{\"volumeList\":["
                + "{\"title\":\"第一卷\",\"chapterList\":["
                + "{\"chapId\":11,\"title\":\"一\",\"order\":1},"
                + "{\"chapterId\":\"12\",\"title\":\"二\",\"order\":2}]},"
                + "{\"title\":\"第二卷\",\"chapterList\":["
                + "{\"chapId\":21,\"title\":\"三\",\"order\":1}]}]}}";
        ExportCatalog.Catalog catalog = ExportCatalog.parse(detail, dirs);
        assertEquals("雪の書", catalog.title, "detail title");
        assertEquals("作者", catalog.author, "detail author");
        assertEquals(2, catalog.volumes.size(), "nested volumes");
        assertEquals(2, catalog.volumes.get(0).chapters.size(), "first volume chapters");
        assertEquals(11L, catalog.volumes.get(0).chapters.get(0).chapId, "chapId spelling");
        assertEquals(12L, catalog.volumes.get(0).chapters.get(1).chapId, "chapterId spelling/string id");
        assertEquals("三", catalog.volumes.get(1).chapters.get(0).title, "dirs order retained");

        StringBuilder big = new StringBuilder("{\"data\":{\"volumeList\":[{\"title\":\"大卷\",\"chapterList\":[");
        for (int i = 0; i < 1500; i++) {
            if (i > 0) {
                big.append(',');
            }
            big.append("{\"chapId\":").append(i + 1).append(",\"title\":\"第")
                    .append(i + 1).append("章\",\"order\":").append(i + 1).append('}');
        }
        big.append("]}]}}");
        ExportCatalog.Catalog large = ExportCatalog.parse(detail, big.toString());
        assertEquals(1500, large.volumes.get(0).chapters.size(), "large directory");
        assertEquals(1500L, large.volumes.get(0).chapters.get(1499).chapId, "large directory tail");

        expectCatalogError(detail, "{\"data\":{\"unexpected\":[]}}");
        expectCatalogError("{\"data\":[]}", dirs);
        expectCatalogError(detail, "{\"data\":{\"volumeList\":[{\"title\":\"bad\","
                + "\"chapterList\":[{\"title\":\"missing id\"}]}]}}");
    }

    private static void testPlainText() {
        String html = "<p>中文 &amp; &lt; &gt; &quot; &#39; &#20013; &#x96EA;   </p>"
                + "<div><span>甲<br>乙</span><img src=\"not-logged.png\"></div>"
                + "<p><b>末段</b>&unknown;</p>";
        String plain = TxtExportWriter.toPlainText(html);
        assertEquals("中文 & < > \" ' 中 雪\n\n甲\n\n乙\n\n[插图]\n\n末段&unknown;",
                plain, "HTML tags/entities/images/CJK/blank lines");
        assertTrue(plain.indexOf('\r') < 0, "CRLF-free");
        assertTrue(!plain.contains("   \n"), "trailing spaces removed");
        assertEquals("甲乙\n\n[插图]", TxtExportWriter.toPlainText("甲<div>乙</div>\r\n<img>"),
                "div break and CR normalization");
        String histogram = TxtExportWriter.tagHistogram(
                "<p>A</p><P>B<br><img src=x><div><span>C</span></div>");
        assertEquals("br=1,div=2,img=1,p=3,span=2", histogram,
                "tag names only, case folded, opening and closing counted");
        assertEquals("", TxtExportWriter.toPlainText(null), "null content");
    }

    private static void testFileNames() {
        assertEquals("雪-全部.txt", TxtExportWriter.suggestedFileName("雪:/\\*?\"<>|\n", "全部"),
                "reserved characters sanitized");
        assertEquals("书名-第一卷.txt", TxtExportWriter.suggestedFileName("书名", "第一卷"),
                "volume filename");
        assertEquals("小说-全部.txt", TxtExportWriter.suggestedFileName(" ... ", "全部"),
                "blank/dot-only fallback");
        String longName = TxtExportWriter.suggestedFileName("书".repeat(200), "全部");
        assertTrue(longName.length() <= 100 && longName.endsWith("-全部.txt"), "bounded filename");
    }

    private static void testTaskSuccessSkipAndOrder() throws Exception {
        ExportCatalog.Catalog catalog = ExportCatalog.parse(
                "{\"data\":{\"novelName\":\"书\",\"authorName\":\"人\"}}",
                "{\"data\":{\"volumeList\":["
                        + "{\"title\":\"A\",\"chapterList\":["
                        + "{\"chapId\":1,\"title\":\"一\"},{\"chapId\":2,\"title\":\"二\"}]},"
                        + "{\"title\":\"B\",\"chapterList\":["
                        + "{\"chapId\":3,\"title\":\"三\"},{\"chapId\":4,\"title\":\"四\"}]}]}}");
        final Map<Long, String> cached = new HashMap<Long, String>();
        cached.put(1L, "<p>正文一</p>");
        cached.put(4L, "   ");
        final List<Long> calls = new ArrayList<Long>();
        ExportTask.ChapterLoader loader = new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) throws Exception {
                calls.add(chapId);
                if (chapId == 3L) {
                    throw new Exception("synthetic read failure");
                }
                return cached.get(chapId);
            }
        };
        final List<String> progress = new ArrayList<String>();
        StringWriter output = new StringWriter();
        ExportTask task = new ExportTask(loader, new ExportTask.Cancellation() {
            @Override
            public boolean isCancelled() {
                return false;
            }
        }, new ExportTask.ProgressListener() {
            @Override
            public void onProgress(ExportTask.Progress value) {
                progress.add(value.volumeTitle + "/" + value.chapterTitle + ":"
                        + value.exported + "/" + value.skipped);
            }
        });
        ExportTask.Result result = task.run(catalog,
                new HashSet<Integer>(Arrays.asList(0, 1)), "2026-12-06 20:00:00 +08:00", output);
        assertEquals(1, result.exported, "one non-empty cached chapter");
        assertEquals(3, result.skipped, "null/error/empty skipped");
        assertTrue(!result.cancelled, "not cancelled");
        assertEquals(Arrays.asList(1L, 2L, 3L, 4L), calls, "dirs load order");
        String text = output.toString();
        assertTrue(text.startsWith("书名：书\n作者：人\n导出时间：2026-12-06 20:00:00 +08:00\n"
                + "来源：菠萝包轻小说个人缓存\n"), "TXT header");
        assertInOrder(text, "卷：A", "章：一", "正文一", "卷：B", "未导出章节");
        assertTrue(text.contains("二：未缓存"), "uncached report");
        assertTrue(text.contains("三：读取失败"), "failure report");
        assertTrue(text.contains("四：未缓存"), "empty report");
        assertTrue(!text.contains("章：二") && !text.contains("章：三") && !text.contains("章：四"),
                "skipped chapters have no body heading");
        assertEquals(4, progress.size(), "per-chapter progress");
        assertEquals("B/四:1/3", progress.get(3), "current volume/chapter and totals");
    }

    private static void testTaskCancellation() throws Exception {
        ExportCatalog.Catalog catalog = ExportCatalog.parse(
                "{\"data\":{\"novelName\":\"书\",\"authorName\":\"人\"}}",
                "{\"data\":{\"volumeList\":[{\"title\":\"A\",\"chapterList\":["
                        + "{\"chapId\":1,\"title\":\"一\"},{\"chapId\":2,\"title\":\"二\"}]}]}}");
        final AtomicBoolean cancelled = new AtomicBoolean(false);
        final List<Long> calls = new ArrayList<Long>();
        ExportTask task = new ExportTask(new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) {
                calls.add(chapId);
                return "正文";
            }
        }, new ExportTask.Cancellation() {
            @Override
            public boolean isCancelled() {
                return cancelled.get();
            }
        }, new ExportTask.ProgressListener() {
            @Override
            public void onProgress(ExportTask.Progress value) {
                cancelled.set(true);
            }
        });
        StringWriter output = new StringWriter();
        ExportTask.Result result = task.run(catalog, Collections.singleton(0), "时间", output);
        assertTrue(result.cancelled, "cooperative cancellation");
        assertEquals(1, result.exported, "chapter completed before cancellation retained in result");
        assertEquals(Collections.singletonList(1L), calls, "no load after cancellation");
        assertTrue(!output.toString().contains("章：二"), "cancelled before second chapter");
    }

    private static void expectCatalogError(String detail, String dirs) {
        try {
            ExportCatalog.parse(detail, dirs);
            throw new AssertionError("Expected defensive catalog parse failure");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void assertInOrder(String text, String... parts) {
        int previous = -1;
        for (String part : parts) {
            int index = text.indexOf(part, previous + 1);
            assertTrue(index > previous, "missing/out-of-order part: " + part);
            previous = index;
        }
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
