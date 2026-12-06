package io.local.blbhook.probe;

import java.util.List;

public final class ChapterProbeTest {
    public static void main(String[] args) {
        String sample = "A 中文"
                + new String(Character.toChars(0x3400))
                + new String(Character.toChars(0x3400))
                + new String(Character.toChars(0x3401))
                + new String(Character.toChars(0xE000))
                + new String(Character.toChars(0xF8FF))
                + new String(Character.toChars(0x20000))
                + "é"
                + new String(Character.toChars(0x1F600))
                + "<img><p>";
        String expected = "total=20 ascii=10 cjkUnified=2 cjkExtA=3 cjkExtBPlus=1 "
                + "privateUse=2 otherNonAscii=2 asciiPm=500 cjkUnifiedPm=100 cjkExtAPm=150 "
                + "cjkExtBPlusPm=50 privateUsePm=100 otherNonAsciiPm=100 "
                + "htmlImg=1 htmlP=1 distinctExtA=2";
        assertEquals(expected, ChapterProbe.rangeHistogram(sample));
        assertEquals("total=0 ascii=0 cjkUnified=0 cjkExtA=0 cjkExtBPlus=0 "
                + "privateUse=0 otherNonAscii=0 asciiPm=0 cjkUnifiedPm=0 cjkExtAPm=0 "
                + "cjkExtBPlusPm=0 privateUsePm=0 otherNonAsciiPm=0 htmlImg=0 htmlP=0 distinctExtA=0",
                ChapterProbe.rangeHistogram(""));

        List<String> chapter = ChapterProbe.chapterSchemaLines("{\"status\":200,\"data\":{"
                + "\"content\":\"A\u3400\ue000<p>\",\"isContentEncrypted\":true,"
                + "\"paragraphs\":[\"DO_NOT_LOG\",\"DO_NOT_LOG\"],\"title\":\"DO_NOT_LOG\","
                + "\"chapId\":123456789,\"novelId\":234567890,\"volumeId\":345678901,"
                + "\"other\":\"DO_NOT_LOG\",\"expand\":{\"content\":\"中\u3401<img>\","
                + "\"isContentEncrypted\":false,\"paragraphs\":[\"DO_NOT_LOG\"]}}}");
        String chapterJoined = String.join("\n", chapter);
        assertContains(chapterJoined, "data.field key=content type=String");
        assertContains(chapterJoined, "data.field key=expand type=LinkedHashMap");
        assertContains(chapterJoined, "data.content.present=true data.content.type=String data.content.length=6");
        assertContains(chapterJoined, "data.expand.content.present=true data.expand.content.type=String data.expand.content.length=7");
        assertContains(chapterJoined, "data.isContentEncrypted.present=true data.isContentEncrypted.type=Boolean data.isContentEncrypted.value=true");
        assertContains(chapterJoined, "data.expand.isContentEncrypted.present=true data.expand.isContentEncrypted.type=Boolean data.expand.isContentEncrypted.value=false");
        assertContains(chapterJoined, "data.paragraphs.present=true data.paragraphs.type=ArrayList data.paragraphs.length=2");
        assertContains(chapterJoined, "data.expand.paragraphs.present=true data.expand.paragraphs.type=ArrayList data.expand.paragraphs.length=1");
        assertContains(chapterJoined, "data.title.present=true data.title.type=String data.title.length=10");
        assertContains(chapterJoined, "data.chapId.present=true data.chapId.type=Long data.chapId.value=123…89");
        assertContains(chapterJoined, "data.novelId.present=true data.novelId.type=Long data.novelId.value=234…90");
        assertContains(chapterJoined, "data.volumeId.present=true data.volumeId.type=Long data.volumeId.value=345…01");
        assertContains(chapterJoined, "source=data.content total=6 ascii=4 cjkUnified=0 cjkExtA=1 "
                + "cjkExtBPlus=0 privateUse=1 otherNonAscii=0 asciiPm=667 cjkUnifiedPm=0 cjkExtAPm=167");
        assertContains(chapterJoined, "source=data.expand.content total=7 ascii=5 cjkUnified=1 cjkExtA=1 "
                + "cjkExtBPlus=0 privateUse=0 otherNonAscii=0 asciiPm=714 cjkUnifiedPm=143 cjkExtAPm=143");
        assertContains(chapterJoined, "source=data.content+data.expand.content total=13 ascii=9 cjkUnified=1 cjkExtA=2 "
                + "cjkExtBPlus=0 privateUse=1 otherNonAscii=0 asciiPm=692 cjkUnifiedPm=77 cjkExtAPm=154");
        assertContains(chapterJoined, "htmlImg=1 htmlP=1 distinctExtA=2");
        assertNotContains(chapterJoined, "DO_NOT_LOG");
        List<String> charCount = ChapterProbe.chapterSchemaLines(
                "{\"status\":200,\"data\":{\"charCount\":2345,\"title\":\"DO_NOT_LOG\"}}");
        assertContains(String.join("\n", charCount), "[CHAP-PROBE] charCount=2345");
        assertNotContains(String.join("\n", charCount), "DO_NOT_LOG");

        StackTraceElement[] stack = new StackTraceElement[] {
                new StackTraceElement("android.graphics.Typeface", "createFromAsset", null, -1),
                new StackTraceElement("io.local.blbhook.probe.ChapterProbe", "hook", null, -1),
                new StackTraceElement("com.sf.ui.novel.reader.ReaderActivity", "loadFont", null, -1),
                new StackTraceElement("okhttp3.internal.Util", "ignore", null, -1)
        };
        assertEquals("com.sf.ui.novel.reader.ReaderActivity.loadFont|okhttp3.internal.Util.ignore",
                ChapterProbe.stackSummary(stack));

        StackTraceElement[] producerStack = new StackTraceElement[] {
                new StackTraceElement("org.matrix.vector.impl.hooks.VectorChain", "proceed", null, -1),
                new StackTraceElement("io.local.blbhook.probe.ChapterProbe", "observe", null, -1),
                new StackTraceElement("java.lang.reflect.Method", "invoke", null, -1),
                new StackTraceElement("w20.g", "run", null, -1),
                new StackTraceElement("com.tencent.wcdb.core.PreparedStatement", "getOneObject", null, -1),
                new StackTraceElement("com.sf.data.ChapterRepository", "fill", null, -1),
                new StackTraceElement("p20.a", "load", null, -1),
                new StackTraceElement("zw.se.P1", "subscribe", null, -1)
        };
        assertEquals("com.sf.data.ChapterRepository.fill|p20.a.load",
                ChapterProbe.producerStackSummary(producerStack, 12));
        StackTraceElement[] rxOnlyStack = new StackTraceElement[] {
                new StackTraceElement("io.local.blbhook.probe.ChapterProbe", "observe", null, -1),
                new StackTraceElement("w20.g", "run", null, -1),
                new StackTraceElement("zw.se.P1", "subscribe", null, -1)
        };
        assertEquals("w20.g.run|zw.se.P1.subscribe",
                ChapterProbe.producerStackSummary(rxOnlyStack, 12));
        assertEquals("true", Boolean.toString(ChapterProbe.isContentSetterName("setContent")));
        assertEquals("true", Boolean.toString(ChapterProbe.isContentSetterName("setChapterText")));
        assertEquals("false", Boolean.toString(ChapterProbe.isContentSetterName("getContent")));
        assertEquals("false", Boolean.toString(ChapterProbe.isContentSetterName("setTitle")));
        StackTraceElement[] filteredStack = new StackTraceElement[] {
                new StackTraceElement("org.matrix.vector.impl.hooks.VectorChain", "proceed", null, -1),
                new StackTraceElement("java.lang.reflect.Method", "invoke", null, -1),
                new StackTraceElement("de.robv.android.xposed.XposedBridge", "invoke", null, -1),
                new StackTraceElement("LSPosed.bridge.HookBridge", "invoke", null, -1),
                new StackTraceElement("android.graphics.Typeface$Builder", "build", null, -1),
                new StackTraceElement("com.sf.ui.novel.reader.single.PagerView", "loadFont", null, -1)
        };
        assertEquals("com.sf.ui.novel.reader.single.PagerView.loadFont",
                ChapterProbe.stackSummary(filteredStack));

        assertEquals("/Chaps/123…89/v1/987…65?expand&flag",
                ChapterProbe.safeRequestTarget("https://api.sfacg.com/Chaps/123456789/v1/98765"
                        + "?expand=DO_NOT_LOG&flag"));
        assertEquals("/objects/123…45/<image>.webp?token&size",
                ChapterProbe.safeRequestTarget("https://cdn.example.com/objects/12345/DO_NOT_LOG.webp"
                        + "?token=DO_NOT_LOG&size=DO_NOT_LOG"));
        assertEquals("/reader/<segment>/abc123…89?key",
                ChapterProbe.safeRequestTarget("https://api.sfacg.com/reader/%E4%B8%AD/abc123456789"
                        + "?key=DO_NOT_LOG"));
        assertNotContains(ChapterProbe.safeRequestTarget("https://cdn.example.com/a.png?x=DO_NOT_LOG"),
                "DO_NOT_LOG");
        assertEquals("autoOrder=false queryKeys=[expand,autoOrder]",
                ChapterProbe.autoOrderTrace("https://api.sfacg.com/Chaps/123456789?expand=DO_NOT_LOG&autoOrder=false"));
        assertEquals("autoOrder=absent queryKeys=[expand]",
                ChapterProbe.autoOrderTrace("https://api.sfacg.com/Chaps/123456789?expand=DO_NOT_LOG"));
        assertEquals("autoOrder=other queryKeys=[autoOrder]",
                ChapterProbe.autoOrderTrace("https://api.sfacg.com/Chaps/123456789?autoOrder=DO_NOT_LOG"));
        assertNotContains(ChapterProbe.autoOrderTrace(
                "https://api.sfacg.com/Chaps/123456789?expand=DO_NOT_LOG&autoOrder=DO_NOT_LOG"),
                "DO_NOT_LOG");

        List<String> schema = ChapterProbe.shelfSchemaLines("{\"status\":200,\"msg\":\"DO_NOT_LOG\","
                + "\"data\":{\"page\":1,\"list\":[{\"novelName\":\"DO_NOT_LOG\","
                + "\"novelId\":123456,\"chapterId\":\"123456\","
                + "\"lastTime\":\"2026-12-06 01:02:03\",\"progress\":\"12.5%\","
                + "\"record\":\"raw-record\",\"isVip\":true,\"score\":98.75},"
                + "{\"lastTime\":\"SECOND_DO_NOT_LOG\"}]}}");
        String joined = String.join("\n", schema);
        assertContains(joined, "[SHELF-PROBE] keys=[status,msg,data]");
        assertContains(joined, "data.field key=list type=ArrayList");
        assertContains(joined, "data.list.count=2");
        assertContains(joined, "data.list.first key=novelName type=String stringLength=10");
        assertContains(joined, "data.list.first key=novelId type=Long masked=12…");
        assertContains(joined, "data.list.first key=chapterId type=String stringLength=6 raw=123456");
        assertContains(joined, "data.list.first key=lastTime type=String stringLength=19 raw=2026-12-06 01:02:03");
        assertContains(joined, "data.list.first key=progress type=String stringLength=5 raw=12.5%");
        assertContains(joined, "data.list.first key=record type=String stringLength=10 raw=raw-record");
        assertContains(joined, "data.list.first key=isVip type=Boolean value=true");
        assertContains(joined, "data.list.first key=score type=Double masked=98…");
        assertNotContains(joined, "DO_NOT_LOG");

        String direct = String.join("\n", ChapterProbe.shelfSchemaLines("{\"data\":[{\"record\":\"r\"}]}"));
        assertContains(direct, "data.count=1");
        assertContains(direct, "data.first key=record type=String stringLength=1 raw=r");

        String census = ChapterProbe.textCensus("A中" + new String(Character.toChars(0x3400))
                + new String(Character.toChars(0x20000)) + new String(Character.toChars(0xE000)) + "é");
        assertContains(census, "length=7");
        assertContains(census, "total=6 ascii=1 cjkUnified=1 cjkExtA=1 cjkExtBPlus=1 privateUse=1 otherNonAscii=1");
        assertNotContains(census, "A中");
        assertEquals("length=0 total=0 ascii=0 cjkUnified=0 cjkExtA=0 cjkExtBPlus=0 privateUse=0 otherNonAscii=0",
                ChapterProbe.textCensus(null));

        StackTraceElement[] drawStack = new StackTraceElement[] {
                new StackTraceElement("org.matrix.vector.impl.hooks.VectorChain", "proceed", null, -1),
                new StackTraceElement("io.local.blbhook.probe.ChapterProbe", "observe", null, -1),
                new StackTraceElement("java.lang.reflect.Method", "invoke", null, -1),
                new StackTraceElement("android.graphics.RecordingCanvas", "drawText", null, -1),
                new StackTraceElement("android.view.View", "draw", null, -1),
                new StackTraceElement("com.sf.ui.novel.reader.helper.c", "drawPage", null, -1),
                new StackTraceElement("com.sf.ui.novel.reader.single.PagerView", "onDraw", null, -1),
                new StackTraceElement("com.sf.ui.novel.reader.ReaderActivity", "onResume", null, -1)
        };
        assertEquals("com.sf.ui.novel.reader.helper.c.drawPage"
                        + "|com.sf.ui.novel.reader.single.PagerView.onDraw"
                        + "|com.sf.ui.novel.reader.ReaderActivity.onResume",
                ChapterProbe.drawStackSummary(drawStack));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawText")));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawTextRun")));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawTextOnPath")));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawGlyphs")));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawBitmap")));
        assertEquals("true", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawPicture")));
        assertEquals("false", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawPosText")));
        assertEquals("false", Boolean.toString(ChapterProbe.isRuntimeDrawMethod("drawRenderNode")));

        assertEquals("true", Boolean.toString(ChapterProbe.isAccessMethodName("getChapterContent")));
        assertEquals("true", Boolean.toString(ChapterProbe.isAccessMethodName("decodeText")));
        assertEquals("false", Boolean.toString(ChapterProbe.isAccessMethodName("getLayoutHeight")));
        assertEquals("true", Boolean.toString(ChapterProbe.isLayoutMemberName("reloadChapter")));
        assertEquals("true", Boolean.toString(ChapterProbe.isLayoutMemberName("mPaint")));
        assertEquals("false", Boolean.toString(ChapterProbe.isLayoutMemberName("toString")));
        String accessCensus = ChapterProbe.accessTextCensus("中".repeat(200));
        assertContains(accessCensus, "len=200");
        assertContains(accessCensus, "cjkUnifiedPm=1000 cjkExtAPm=0 privateUsePm=0");
        assertNotContains(accessCensus, "中");
        assertEquals("gzip", ChapterProbe.byteHeuristic(new byte[] {0x1f, (byte) 0x8b, 0, 0}));
        assertEquals("zlib", ChapterProbe.byteHeuristic(new byte[] {0x78, (byte) 0x9c, 0, 0}));
        assertEquals("utf8-cjk", ChapterProbe.byteHeuristic("中".repeat(100)
                .getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        assertEquals("other", ChapterProbe.byteHeuristic(new byte[200]));

        java.util.Map<String, Object> extras = new java.util.LinkedHashMap<String, Object>();
        extras.put("novelId", 123456L);
        extras.put("chapterTitle", "SECRET_TITLE_DO_NOT_LOG");
        extras.put("autoOrder", false);
        extras.put("chapIds", java.util.Arrays.asList(101L, 102L, 103L));
        String extrasFormatted = ChapterProbe.formatExtrasMap(extras);
        assertContains(extrasFormatted, "novelId:Long(123…56)");
        assertContains(extrasFormatted, "chapterTitle:String(len=23)");
        assertContains(extrasFormatted, "autoOrder:Boolean(false)");
        assertContains(extrasFormatted, "size=3");
        assertNotContains(extrasFormatted, "SECRET_TITLE_DO_NOT_LOG");
        assertEquals("true", Boolean.toString(ChapterProbe.containsDownloadKeyword(
                "com.sf.ui.novel.reader.download.ReaderDownloadActivity")));
        assertEquals("false", Boolean.toString(ChapterProbe.containsDownloadKeyword(
                "com.sf.ui.novel.detail.NovelDetailListActivity")));
        String dlNet = ChapterProbe.formatDlNetSummary(10L, 25L, "[false]", "[200]", 1200L, 4800L, 30000L);
        assertContains(dlNet, "[DL-NET] window5s count=10 total=25 autoOrder=[false] codes=[200]");
        assertContains(dlNet, "minBytes=1200 maxBytes=4800 totalBytes=30000");

        System.out.println("PASS ChapterProbeTest: data schema, ranges, stack, draw census, access heuristics");
    }

    private static void assertContains(String actual, String expected) {
        if (!actual.contains(expected)) {
            throw new AssertionError("missing=" + expected + "\nactual=" + actual);
        }
    }

    private static void assertNotContains(String actual, String unexpected) {
        if (actual.contains(unexpected)) {
            throw new AssertionError("unexpected=" + unexpected);
        }
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected=" + expected + ", actual=" + actual);
        }
    }
}
