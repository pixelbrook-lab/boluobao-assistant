package io.local.blbhook.probe;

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
        System.out.println("PASS ChapterProbeTest: range counts, distinct Ext-A, HTML tags, empty input");
    }

    private static void assertEquals(String expected, String actual) {
        if (!expected.equals(actual)) {
            throw new AssertionError("expected=" + expected + ", actual=" + actual);
        }
    }
}
