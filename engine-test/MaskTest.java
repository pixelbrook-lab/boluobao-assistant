package io.local.blbhook;

public final class MaskTest {
    public static void main(String[] args) {
        String input = "{\"status\":{\"httpCode\":200},\"data\":{"
                + "\"accountId\":12345,\"deviceToken\":\"secret-device\","
                + "\"nickName\":\"reader-name\",\"session_APP\":\"secret-session\","
                + "\"totalContinueDays\":2,\"items\":[{\"isSignIn\":false}]}}";
        String masked = Mask.json(input);
        assertTrue(masked.contains("\"totalContinueDays\":2"), "ordinary numeric field");
        assertTrue(masked.contains("\"isSignIn\":false"), "ordinary nested field");
        assertTrue(!masked.contains("12345"), "account id removed");
        assertTrue(!masked.contains("secret-device"), "device token removed");
        assertTrue(!masked.contains("reader-name"), "nickname removed");
        assertTrue(!masked.contains("secret-session"), "session removed");

        String longBody = "{\"message\":\"" + repeat('x', 2000) + "\"}";
        assertTrue(Mask.json(longBody).length() == 1501, "1500 characters plus ellipsis");
        assertTrue(Mask.json("raw-secret-body").equals("<non-json body len=15>"),
                "non-JSON body is not exposed");
        System.out.println("PASS MaskTest: sensitive keys, nested JSON, truncation, non-JSON");
    }

    private static String repeat(char value, int count) {
        StringBuilder result = new StringBuilder(count);
        for (int i = 0; i < count; i++) {
            result.append(value);
        }
        return result.toString();
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
    }
}
