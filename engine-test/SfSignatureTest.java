package io.local.blbhook.sfacg;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

public final class SfSignatureTest {
    private static final Pattern UUID = Pattern.compile(
            "[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}");

    @SuppressWarnings("unchecked")
    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            throw new IllegalArgumentException("usage: SfSignatureTest signature_vectors.json");
        }
        String json = new String(Files.readAllBytes(Path.of(args[0])), StandardCharsets.UTF_8);
        List<Object> vectors = (List<Object>) MiniJson.parse(json);
        int v2 = 0;
        int legacy = 0;
        for (Object item : vectors) {
            Map<String, Object> vector = (Map<String, Object>) item;
            String variant = (String) vector.get("variant");
            String actual = SfSignature.header(
                    (String) vector.get("salt"),
                    SfSignature.Variant.valueOf(variant),
                    (String) vector.get("nonce"),
                    (String) vector.get("deviceToken"),
                    ((Number) vector.get("timestampMs")).longValue());
            assertEquals(vector.get("expected"), actual, variant + " vector " + (v2 + legacy + 1));
            if ("V2".equals(variant)) {
                v2++;
            } else {
                legacy++;
            }
        }
        assertEquals(6, v2, "V2 vector count");
        assertEquals(4, legacy, "LEGACY vector count");
        String nonce = SfSignature.newNonce();
        assertTrue(UUID.matcher(nonce).matches(), "newNonce format");
        assertTrue(!nonce.equals(SfSignature.newNonce()), "newNonce must be random");
        expectFailure(() -> SfSignature.header("lPQDb9AKO7$LjkPG", SfSignature.Variant.V2,
                "not-a-uuid", "910D166A-736E-3231-8B21-8D12DFD75F16", 1700000000000L));
        expectFailure(() -> SfSignature.header("lPQDb9AKO7$LjkPG", SfSignature.Variant.V2,
                nonce, "910D166A-736E-3231-8B21-8D12DFD75F16", 1700000000L));
        System.out.println("PASS SfSignatureTest: V2=" + v2 + "/" + v2
                + ", LEGACY=" + legacy + "/" + legacy + ", nonce/validation=PASS");
    }

    private static void expectFailure(Runnable action) {
        try {
            action.run();
            throw new AssertionError("Expected IllegalArgumentException");
        } catch (IllegalArgumentException expected) {
        }
    }

    private static void assertEquals(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new AssertionError(label + "\nexpected=" + expected + "\nactual=" + actual);
        }
    }

    private static void assertTrue(boolean value, String label) {
        if (!value) {
            throw new AssertionError(label);
        }
    }
}
