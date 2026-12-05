package io.local.blbhook.sfacg;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public final class MiniJsonTest {
    @SuppressWarnings("unchecked")
    public static void main(String[] args) {
        String sample = "{\"status\":{\"httpCode\":200,\"msg\":\"成功\\n\\u4e2d\\u6587\"},"
                + "\"data\":{\"items\":[1,-2.5e2,true,false,null,{\"x\":\"\\\"\\\\\\/\\b\\f\\r\\t\"}],"
                + "\"big\":123456789012345678901234567890}}";
        Map<String, Object> root = (Map<String, Object>) MiniJson.parse(sample);
        Map<String, Object> status = (Map<String, Object>) root.get("status");
        assertEquals(200L, status.get("httpCode"), "integer");
        assertEquals("成功\n中文", status.get("msg"), "escapes");
        Map<String, Object> data = (Map<String, Object>) root.get("data");
        List<Object> items = (List<Object>) data.get("items");
        assertEquals(6, items.size(), "array size");
        assertEquals(-250.0, items.get(1), "decimal exponent");
        assertEquals(Boolean.TRUE, items.get(2), "true");
        assertEquals(Boolean.FALSE, items.get(3), "false");
        assertTrue(items.get(4) == null, "null");
        assertEquals(new BigDecimal("123456789012345678901234567890"), data.get("big"), "big integer");

        Object roundTripped = MiniJson.parse(MiniJson.stringify(root));
        assertEquals(root, roundTripped, "nested round trip");
        assertEquals("{\"a\":[true,null,\"雪😀\"],\"n\":1}",
                MiniJson.stringify(nestedWriterSample()), "writer");

        String[] invalid = {
                "", "01", "1.", "[1,]", "{\"a\":1,}", "{\"a\":1,\"a\":2}",
                "\"\\x\"", "\"unterminated", "true false", "NaN", "[1e9999]"
        };
        for (String text : invalid) {
            expectParseFailure(text);
        }
        expectWriterFailure(Double.NaN);
        expectWriterFailure(new Object());
        System.out.println("PASS MiniJsonTest: nested objects/arrays/escapes/numbers/writer/strict-errors");
    }

    private static Object nestedWriterSample() {
        LinkedHashMap<String, Object> root = new LinkedHashMap<String, Object>();
        ArrayList<Object> array = new ArrayList<Object>();
        array.add(true);
        array.add(null);
        array.add("雪😀");
        root.put("a", array);
        root.put("n", 1);
        return root;
    }

    private static void expectParseFailure(String text) {
        try {
            MiniJson.parse(text);
            throw new AssertionError("Expected parse failure: " + text);
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void expectWriterFailure(Object value) {
        try {
            MiniJson.stringify(value);
            throw new AssertionError("Expected writer failure");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void assertEquals(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + ": expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
    }
}
