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
                + "privateUse=2 otherNonAscii=2 htmlImg=1 htmlP=1 distinctExtA=2";
        assertEquals(expected, ChapterProbe.rangeHistogram(sample));
        assertEquals("total=0 ascii=0 cjkUnified=0 cjkExtA=0 cjkExtBPlus=0 "
                + "privateUse=0 otherNonAscii=0 htmlImg=0 htmlP=0 distinctExtA=0",
                ChapterProbe.rangeHistogram(""));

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
        System.out.println("PASS ChapterProbeTest: ranges, shelf schema, masking, safe raw fields, first-item bound");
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
