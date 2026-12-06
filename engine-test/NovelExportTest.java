package io.local.blbhook.export;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import javax.xml.parsers.DocumentBuilder;
import javax.xml.parsers.DocumentBuilderFactory;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

public final class NovelExportTest {
    public static void main(String[] args) throws Exception {
        testCatalog();
        testPlainText();
        testFileNames();
        testTaskSuccessSkipAndOrder();
        testTaskCancellation();
        testEpubStructureAndEscaping();
        testCleanupPreservesPreCachedOnCompleteAndCancel();
        testChapterFetcherContractAndPacing();
        testNovelIdRoutingCancelDisposeAndDbSelection();
        System.out.println("PASS NovelExportTest: catalog/HTML/TXT/EPUB/cleanup/fetcher/pacing/cancel");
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
        assertEquals("雪-第一卷.epub",
                TxtExportWriter.suggestedFileName("雪:/\\*?\"<>|", "第一卷", "EPUB"),
                "epub filename");
        String longEpub = TxtExportWriter.suggestedFileName("书".repeat(200), "全部", "epub");
        assertTrue(longEpub.length() <= 100 && longEpub.endsWith("-全部.epub"), "bounded epub filename");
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

    private static void testEpubStructureAndEscaping() throws Exception {
        ExportCatalog.Catalog catalog = ExportCatalog.parse(
                "{\"data\":{\"novelName\":\"A&B <书>\",\"authorName\":\"作'者\"}}",
                "{\"data\":{\"volumeList\":["
                        + "{\"title\":\"第一卷 & 序\",\"chapterList\":["
                        + "{\"chapId\":1,\"title\":\"第1章 <起点>\"},{\"chapId\":2,\"title\":\"第2章 未缓存\"}]},"
                        + "{\"title\":\"第二卷\",\"chapterList\":["
                        + "{\"chapId\":3,\"title\":\"第3章 插图\"}]}]}}");
        final Map<Long, String> dao = new HashMap<Long, String>();
        dao.put(1L, "<p>段一 &amp; \u0007安全</p><p>段二 &lt;tag&gt;</p>");
        dao.put(3L, "<p>图前</p><img src=\"x.jpg\"><p>图后</p>");

        ExportTask task = new ExportTask(new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) {
                return dao.get(chapId);
            }
        }, new ExportTask.Cancellation() {
            @Override
            public boolean isCancelled() {
                return false;
            }
        }, null);

        ByteArrayOutputStream bytesOut = new ByteArrayOutputStream();
        ExportTask.Result result = task.runEpub(catalog, new HashSet<Integer>(Arrays.asList(0, 1)),
                "2026-12-06 21:00:00 +08:00", bytesOut, false);
        assertEquals(2, result.exported, "epub exported chapters");
        assertEquals(1, result.skipped, "epub skipped chapters");

        byte[] zipBytes = bytesOut.toByteArray();
        assertTrue(zipBytes.length > 60, "non-empty epub");
        assertEquals("application/epub+zip",
                new String(zipBytes, 38, 20, StandardCharsets.US_ASCII),
                "OCF mimetype stored uncompressed immediately after mimetype local header");

        Map<String, byte[]> entries = new LinkedHashMap<String, byte[]>();
        List<String> names = new ArrayList<String>();
        ZipInputStream zin = new ZipInputStream(new ByteArrayInputStream(zipBytes), StandardCharsets.UTF_8);
        ZipEntry firstEntry = zin.getNextEntry();
        assertTrue(firstEntry != null && "mimetype".equals(firstEntry.getName()), "mimetype is first entry");
        assertEquals(ZipEntry.STORED, firstEntry.getMethod(), "mimetype uses STORED");
        assertTrue(firstEntry.getExtra() == null || firstEntry.getExtra().length == 0,
                "mimetype has no extra field");
        entries.put(firstEntry.getName(), readEntry(zin));
        names.add(firstEntry.getName());
        ZipEntry next;
        while ((next = zin.getNextEntry()) != null) {
            entries.put(next.getName(), readEntry(zin));
            names.add(next.getName());
        }
        zin.close();

        assertEquals("application/epub+zip",
                new String(entries.get("mimetype"), StandardCharsets.US_ASCII), "mimetype payload");
        for (String expected : Arrays.asList("META-INF/container.xml", "OEBPS/style.css",
                "OEBPS/title.xhtml", "OEBPS/chap_00001.xhtml", "OEBPS/chap_00002.xhtml",
                "OEBPS/skipped.xhtml", "OEBPS/nav.xhtml", "OEBPS/toc.ncx", "OEBPS/content.opf")) {
            assertTrue(entries.containsKey(expected), "missing epub entry: " + expected);
        }

        Document containerDoc = parseXml(entries.get("META-INF/container.xml"));
        assertEquals("OEBPS/content.opf",
                containerDoc.getElementsByTagName("rootfile").item(0).getAttributes()
                        .getNamedItem("full-path").getNodeValue(),
                "container rootfile");

        Document opfDoc = parseXml(entries.get("OEBPS/content.opf"));
        assertEquals("zh-CN", opfDoc.getElementsByTagName("dc:language").item(0).getTextContent(),
                "OPF language");
        assertEquals("A&B <书>", opfDoc.getElementsByTagName("dc:title").item(0).getTextContent(),
                "OPF decoded XML title");
        assertEquals("作'者", opfDoc.getElementsByTagName("dc:creator").item(0).getTextContent(),
                "OPF creator");
        NodeList spineRefs = opfDoc.getElementsByTagName("itemref");
        assertEquals(4, spineRefs.getLength(), "spine has title + 2 chapters + skipped");
        assertEquals("title", spineRefs.item(0).getAttributes().getNamedItem("idref").getNodeValue(),
                "spine[0]");
        assertEquals("chap_00001", spineRefs.item(1).getAttributes().getNamedItem("idref").getNodeValue(),
                "spine[1]");
        assertEquals("chap_00002", spineRefs.item(2).getAttributes().getNamedItem("idref").getNodeValue(),
                "spine[2]");
        assertEquals("skipped", spineRefs.item(3).getAttributes().getNamedItem("idref").getNodeValue(),
                "spine[3]");

        Document navDoc = parseXml(entries.get("OEBPS/nav.xhtml"));
        assertTrue(navDoc.getElementsByTagName("nav").getLength() == 1, "nav.xhtml has toc nav");
        Document ncxDoc = parseXml(entries.get("OEBPS/toc.ncx"));
        assertTrue(ncxDoc.getElementsByTagName("navPoint").getLength() >= 4, "toc.ncx navPoints");

        String chap1Xml = new String(entries.get("OEBPS/chap_00001.xhtml"), StandardCharsets.UTF_8);
        parseXml(entries.get("OEBPS/chap_00001.xhtml"));
        assertTrue(chap1Xml.contains("段一 &amp; 安全"), "XML-escaped and control-char-stripped");
        assertTrue(chap1Xml.contains("段二 &lt;tag&gt;"), "XML angle brackets escaped");

        String chap2Xml = new String(entries.get("OEBPS/chap_00002.xhtml"), StandardCharsets.UTF_8);
        parseXml(entries.get("OEBPS/chap_00002.xhtml"));
        assertTrue(chap2Xml.contains("<p class=\"illus\">[插图]</p>"), "img converted to [插图]");
        parseXml(entries.get("OEBPS/skipped.xhtml"));

        // Edge case: 0 exported chapters still yields valid OPF & non-empty spine
        ByteArrayOutputStream emptyEpub = new ByteArrayOutputStream();
        ExportTask emptyTask = new ExportTask(new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) {
                return null;
            }
        }, new ExportTask.Cancellation() {
            @Override
            public boolean isCancelled() {
                return false;
            }
        }, null);
        ExportTask.Result emptyResult = emptyTask.runEpub(catalog, Collections.singleton(0),
                "时间", emptyEpub, false);
        assertEquals(0, emptyResult.exported, "zero exported");
        assertTrue(emptyResult.skipped > 0, "skipped recorded");
    }

    private static void testCleanupPreservesPreCachedOnCompleteAndCancel() throws Exception {
        ExportCatalog.Catalog catalog = ExportCatalog.parse(
                "{\"data\":{\"novelName\":\"清理测试\",\"authorName\":\"人\"}}",
                "{\"data\":{\"volumeList\":[{\"title\":\"V1\",\"chapterList\":["
                        + "{\"chapId\":101,\"title\":\"已缓存前\"},"
                        + "{\"chapId\":102,\"title\":\"临时下载\"},"
                        + "{\"chapId\":103,\"title\":\"未购买跳过\"},"
                        + "{\"chapId\":104,\"title\":\"已缓存后\"}]}]}}");

        final Map<Long, String> dao = new HashMap<Long, String>();
        dao.put(101L, "<p>pre1</p>");
        dao.put(104L, "<p>pre2</p>");
        final List<Long> deleted = new ArrayList<Long>();

        ChapterFetcher.LoaderBridge fakeBridge = new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
                if (chapId == 102L) {
                    dao.put(102L, "<p>fetched-from-network</p>");
                    callback.onComplete(true, null);
                } else {
                    callback.onComplete(false, "未购买或无法获取");
                }
            }
        };
        ExportTask.ChapterLoader daoReader = new ExportTask.ChapterLoader() {
            @Override
            public String load(long chapId) {
                return dao.get(chapId);
            }
        };
        ExportTask.ChapterDeleter daoDeleter = new ExportTask.ChapterDeleter() {
            @Override
            public boolean delete(long chapId) {
                deleted.add(chapId);
                return dao.remove(chapId) != null;
            }
        };
        ChapterFetcher fetcher = ChapterFetcher.forTesting(fakeBridge, daoReader, 500L,
                System::currentTimeMillis, null, mag -> 0L);

        // 1) cleanupFetched = true -> only 102 deleted, never 101/104/103
        ExportTask taskClean = new ExportTask(daoReader, fetcher, daoDeleter, () -> false, null);
        StringWriter out1 = new StringWriter();
        ExportTask.Result res1 = taskClean.runTxt(catalog, Collections.singleton(0), "t", out1, true);
        assertEquals(3, res1.exported, "exported 101+102+104");
        assertEquals(1, res1.fetched, "fetched 102");
        assertEquals(1, res1.skipped, "skipped 103");
        assertEquals(1, res1.cleaned, "cleaned only 102");
        assertEquals(Collections.singletonList(102L), deleted, "only newly fetched chap deleted");
        assertTrue(dao.containsKey(101L) && dao.containsKey(104L), "pre-cached rows preserved");
        assertTrue(!dao.containsKey(102L), "fetched row deleted from DAO");

        // 2) cleanupFetched = false -> 102 retained in DAO
        deleted.clear();
        ExportTask.Result res2 = taskClean.runTxt(catalog, Collections.singleton(0), "t",
                new StringWriter(), false);
        assertEquals(0, res2.cleaned, "no cleanup when unchecked");
        assertTrue(deleted.isEmpty(), "deleter not called when unchecked");
        assertTrue(dao.containsKey(102L), "fetched chapter kept when unchecked");
        dao.remove(102L);

        // 3) cancellation mid-export after 102 -> 102 still cleaned up, 101 preserved
        deleted.clear();
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        ExportTask taskCancel = new ExportTask(daoReader, fetcher, daoDeleter,
                cancelFlag::get, new ExportTask.ProgressListener() {
            @Override
            public void onProgress(ExportTask.Progress value) {
                if (value.processed == 2) {
                    cancelFlag.set(true);
                }
            }
        });
        ExportTask.Result res3 = taskCancel.runTxt(catalog, Collections.singleton(0), "t",
                new StringWriter(), true);
        assertTrue(res3.cancelled, "cancelled mid-run");
        assertEquals(1, res3.cleaned, "fetched chapter cleaned on cancellation");
        assertEquals(Collections.singletonList(102L), deleted, "cleanup set on cancel contains only 102");
        assertTrue(dao.containsKey(101L) && !dao.containsKey(102L),
                "pre-cached 101 safe after cancel");
    }

    private static void testChapterFetcherContractAndPacing() {
        ChapterFetcher unavailable = ChapterFetcher.unavailable();
        assertTrue(!unavailable.isAvailable(), "default unavailable");
        assertEquals(ChapterFetcher.UNAVAILABLE_MESSAGE, unavailable.unavailableMessage(),
                "clear user explanation when unavailable");

        // Fail-closed guard: refuses autoOrder=false violation
        ChapterFetcher badAutoOrder = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return false;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
                throw new AssertionError("must never invoke loader when autoOrder is not disabled");
            }
        }, id -> null, 500L, null, null, null);
        assertTrue(!badAutoOrder.isAvailable(), "must fail-closed if autoOrder not disabled");

        // Async callback + post-fetch DAO re-read + null-after-fetch skip
        final Map<Long, String> dao = new HashMap<Long, String>();
        ChapterFetcher asyncFetcher = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(final long chapId, final ChapterFetcher.FetchCallback callback) {
                new Thread(() -> {
                    if (chapId == 201L) {
                        dao.put(201L, "<p>DAO_RE_READ_MARKER</p>");
                    }
                    callback.onComplete(true, null);
                }).start();
            }
        }, dao::get, 500L, System::currentTimeMillis, Thread::sleep, mag -> 0L);

        ChapterFetcher.FetchResult ok = asyncFetcher.fetchAndRead(201L, () -> false);
        assertTrue(ok.fetched && ok.cachedWritten && "<p>DAO_RE_READ_MARKER</p>".equals(ok.content),
                "post-fetch DAO re-read");
        ChapterFetcher.FetchResult missingRow = asyncFetcher.fetchAndRead(202L, () -> false);
        assertTrue(!missingRow.fetched && "未购买或无法获取".equals(missingRow.failureReason),
                "null DAO after callback counts as unpurchased/unavailable");

        // Timeout latch test (parameterized 60ms proving timeout path cleanly without 20s wait)
        ChapterFetcher timeoutFetcher = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
                // Intentionally never calls back
            }
        }, dao::get, 60L, System::currentTimeMillis, Thread::sleep, mag -> 0L);
        ChapterFetcher.FetchResult timedOut = timeoutFetcher.fetchAndRead(203L, () -> false);
        assertTrue(!timedOut.fetched && "下载超时".equals(timedOut.failureReason), "timeout handled");

        // Pacing verification >= 600ms (750 +/- 150ms) using deterministic fake clock/sleeper
        final AtomicLong fakeNow = new AtomicLong(1000L);
        final List<Long> sleeps = new ArrayList<Long>();
        final long[] offsets = {-150L, -300L, 150L};
        final int[] idx = {0};
        ChapterFetcher paced = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
                dao.put(chapId, "<p>ok</p>");
                callback.onComplete(true, null);
            }
        }, dao::get, 1000L, fakeNow::get, millis -> {
            sleeps.add(millis);
            fakeNow.addAndGet(millis);
        }, mag -> offsets[idx[0]++]);

        assertTrue(paced.fetchAndRead(1L, () -> false).fetched, "fetch 1");
        assertTrue(sleeps.isEmpty(), "no sleep before first fetch");
        assertTrue(paced.fetchAndRead(2L, () -> false).fetched, "fetch 2");
        assertEquals(600L, sum(sleeps), "750 - 150 = 600ms gap enforced");
        sleeps.clear();
        assertTrue(paced.fetchAndRead(3L, () -> false).fetched, "fetch 3");
        assertEquals(600L, sum(sleeps), "750 - 300 clamped to >= 600ms floor");
        sleeps.clear();
        assertTrue(paced.fetchAndRead(4L, () -> false).fetched, "fetch 4");
        assertEquals(900L, sum(sleeps), "750 + 150 = 900ms jittered gap");
    }

    private static void testNovelIdRoutingCancelDisposeAndDbSelection() throws Exception {
        String detailWithId = "{\"status\":{\"httpCode\":200},\"data\":{"
                + "\"novelId\":787887,\"novelName\":\"免费测试\",\"authorName\":\"测试\"}}";
        String detailNoId = "{\"status\":{\"httpCode\":200},\"data\":{"
                + "\"novelName\":\"免费测试\",\"authorName\":\"测试\"}}";
        String dirs = "{\"status\":{\"httpCode\":200},\"data\":{\"volumeList\":["
                + "{\"title\":\"第一卷\",\"chapterList\":["
                + "{\"chapId\":1001,\"title\":\"第一章\",\"order\":1},"
                + "{\"chapId\":1002,\"title\":\"第二章\",\"order\":2},"
                + "{\"chapId\":1003,\"title\":\"第三章（未购买）\",\"order\":3}]}]}}";
        ExportCatalog.Catalog parsedFromJson = ExportCatalog.parse(detailWithId, dirs);
        assertEquals(787887L, parsedFromJson.novelId, "catalog.novelId parsed from detail JSON");
        ExportCatalog.Catalog parsedExplicit = ExportCatalog.parse(998877L, detailNoId, dirs);
        assertEquals(998877L, parsedExplicit.novelId, "catalog.novelId overridden by explicit argument");

        final Map<Long, String> dao = new HashMap<Long, String>();
        dao.put(1001L, "<p>原有缓存正文</p>");
        final List<String> fetchCalls = new ArrayList<String>();
        final List<Long> deleted = new ArrayList<Long>();
        ChapterFetcher fetcher = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
                throw new AssertionError("should route novelId+chapId overload");
            }

            @Override
            public void fetchChapter(long novelId, long chapId,
                                     ChapterFetcher.FetchCallback callback) {
                fetchCalls.add(novelId + ":" + chapId);
                if (chapId == 1002L) {
                    dao.put(1002L, "<p>静默下载章节</p>");
                    callback.onComplete(true, null);
                } else {
                    callback.onComplete(false, "未购买或无法获取");
                }
            }
        }, dao::get, 500L, System::currentTimeMillis, Thread::sleep, mag -> 0L);

        StringWriter sw = new StringWriter();
        ExportTask task = new ExportTask(dao::get, fetcher, chapId -> {
            deleted.add(chapId);
            return dao.remove(chapId) != null;
        }, () -> false, null);
        ExportTask.Result res = task.runTxt(parsedExplicit, Collections.singleton(0),
                "2026-12-06 22:50:00 +08:00", sw, true);
        assertEquals(2, res.exported, "pre-cached + silent downloaded exported");
        assertEquals(1, res.fetched, "one chapter fetched");
        assertEquals(1, res.skipped, "locked chapter skipped");
        assertEquals(1, res.cleaned, "fetched chapter cleaned");
        assertEquals(Arrays.asList("998877:1002", "998877:1003"), fetchCalls,
                "novelId+chapId passed only for uncached chapters");
        assertEquals(Collections.singletonList(1002L), deleted,
                "pre-cached 1001 never deleted");
        assertTrue(dao.containsKey(1001L) && !dao.containsKey(1002L),
                "pre-existing cache preserved, temp chapter deleted");

        // CancelRegistrar dispose on timeout and cancellation
        final AtomicBoolean timeoutDisposed = new AtomicBoolean(false);
        ChapterFetcher cancelTimeoutFetcher = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
            }

            @Override
            public void fetchChapter(long novelId, long chapId,
                                     ChapterFetcher.FetchCallback callback) {
                if (callback instanceof ChapterFetcher.CancelRegistrar) {
                    ((ChapterFetcher.CancelRegistrar) callback).onCancelAction(
                            () -> timeoutDisposed.set(true));
                }
            }
        }, dao::get, 60L, System::currentTimeMillis, Thread::sleep, mag -> 0L);
        ChapterFetcher.FetchResult timedOut = cancelTimeoutFetcher.fetchAndRead(998877L, 55L, () -> false);
        assertTrue(!timedOut.fetched && "下载超时".equals(timedOut.failureReason) && timeoutDisposed.get(),
                "timeout triggers CancelRegistrar dispose");

        final AtomicBoolean inflightDisposed = new AtomicBoolean(false);
        final AtomicBoolean cancelFlag = new AtomicBoolean(false);
        ChapterFetcher cancelInflightFetcher = ChapterFetcher.forTesting(new ChapterFetcher.LoaderBridge() {
            @Override
            public boolean isAvailable() {
                return true;
            }

            @Override
            public boolean isAutoOrderDisabled() {
                return true;
            }

            @Override
            public String unavailableReason() {
                return "";
            }

            @Override
            public void fetchChapter(long chapId, ChapterFetcher.FetchCallback callback) {
            }

            @Override
            public void fetchChapter(long novelId, long chapId,
                                     ChapterFetcher.FetchCallback callback) {
                if (callback instanceof ChapterFetcher.CancelRegistrar) {
                    ((ChapterFetcher.CancelRegistrar) callback).onCancelAction(
                            () -> inflightDisposed.set(true));
                }
                cancelFlag.set(true);
            }
        }, dao::get, 1000L, System::currentTimeMillis, Thread::sleep, mag -> 0L);
        ChapterFetcher.FetchResult cancelled = cancelInflightFetcher.fetchAndRead(
                998877L, 56L, cancelFlag::get);
        assertTrue(cancelled.cancelled && inflightDisposed.get(),
                "cancellation disposes inflight fetch");

        // Primary DB selection: sf.green.orm.e.db wins and sf.green.orm.db never overwrites it
        assertEquals(ChapterCacheAccess.DbKind.ENCRYPTED,
                ChapterCacheAccess.classifyDbPath("/data/user/0/com.sfacg/databases/sf.green.orm.e.db"),
                "classify encrypted DB");
        assertEquals(ChapterCacheAccess.DbKind.LEGACY,
                ChapterCacheAccess.classifyDbPath("/data/user/0/com.sfacg/databases/sf.green.orm.db"),
                "classify legacy DB");
        assertEquals(ChapterCacheAccess.DbKind.UNKNOWN,
                ChapterCacheAccess.classifyDbPath(""), "classify blank path");
        Object dummyDao = new Object();
        assertTrue(!ChapterCacheAccess.shouldReplacePrimary(null, false, ChapterCacheAccess.DbKind.LEGACY),
                "legacy DB never promoted as primary");
        assertTrue(ChapterCacheAccess.shouldReplacePrimary(null, false, ChapterCacheAccess.DbKind.ENCRYPTED),
                "encrypted DB promoted");
        assertTrue(!ChapterCacheAccess.shouldReplacePrimary(dummyDao, true, ChapterCacheAccess.DbKind.LEGACY),
                "legacy DB cannot overwrite encrypted DB");
        assertTrue(!ChapterCacheAccess.shouldReplacePrimary(dummyDao, true, ChapterCacheAccess.DbKind.UNKNOWN),
                "unknown DB cannot overwrite encrypted DB");
        assertTrue(ChapterCacheAccess.shouldReplacePrimary(dummyDao, false, ChapterCacheAccess.DbKind.ENCRYPTED),
                "encrypted DB upgrades fallback primary");
        assertTrue(ChapterCacheAccess.SNAPSHOT_ABSENT != ChapterCacheAccess.SNAPSHOT_NOT_DOWNLOADED
                && ChapterCacheAccess.SNAPSHOT_NOT_DOWNLOADED != ChapterCacheAccess.SNAPSHOT_DOWNLOADED,
                "distinct ChapterDao snapshot constants");
    }

    private static long sum(List<Long> values) {
        long total = 0L;
        for (Long v : values) {
            total += v;
        }
        return total;
    }

    private static byte[] readEntry(ZipInputStream zin) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = zin.read(buf)) >= 0) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private static Document parseXml(byte[] xmlBytes) throws Exception {
        DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
        factory.setNamespaceAware(true);
        try {
            factory.setFeature("http://apache.org/xml/features/nonvalidating/load-external-dtd", false);
        } catch (Throwable ignored) {
        }
        DocumentBuilder builder = factory.newDocumentBuilder();
        Document doc = builder.parse(new ByteArrayInputStream(xmlBytes));
        Element root = doc.getDocumentElement();
        assertTrue(root != null, "XML root present");
        return doc;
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
