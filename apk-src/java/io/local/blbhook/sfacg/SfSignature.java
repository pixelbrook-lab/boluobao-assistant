package io.local.blbhook.sfacg;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

public final class SfSignature {
    public enum Variant {
        V2,
        LEGACY
    }

    private static final int[] SEGMENT_SIZES = {13, 16, 36, 36};
    private static final Pattern UUID_PATTERN = Pattern.compile(
            "[0-9A-F]{8}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{4}-[0-9A-F]{12}");

    private SfSignature() {
    }

    public static String newNonce() {
        return UUID.randomUUID().toString().toUpperCase(Locale.ROOT);
    }

    public static String header(String salt, Variant variant, String nonce,
                                String deviceToken, long timestampMs) {
        if (salt == null || salt.isEmpty()) {
            throw new IllegalArgumentException("salt must not be empty");
        }
        if (variant == null) {
            throw new IllegalArgumentException("variant must not be null");
        }
        String normalizedNonce = normalizeUuid(nonce, "nonce");
        String normalizedDevice = normalizeUuid(deviceToken, "deviceToken");
        String timestamp = Long.toString(timestampMs);
        String sign;
        if (variant == Variant.V2) {
            if (timestampMs < 0 || timestamp.length() != 13) {
                throw new IllegalArgumentException("V2 timestampMs must contain exactly 13 digits");
            }
            if (salt.length() != 16 || !isAscii(salt)) {
                throw new IllegalArgumentException("V2 salt must be 16 ASCII characters");
            }
            sign = signV2(salt, normalizedNonce, normalizedDevice, timestamp);
        } else {
            if (timestampMs < 0) {
                throw new IllegalArgumentException("timestampMs must not be negative");
            }
            sign = md5Upper((normalizedNonce + timestamp + normalizedDevice + salt)
                    .getBytes(StandardCharsets.UTF_8));
        }
        return "nonce=" + normalizedNonce
                + "&timestamp=" + timestamp
                + "&devicetoken=" + normalizedDevice
                + "&sign=" + sign;
    }

    private static String normalizeUuid(String value, String name) {
        if (value == null) {
            throw new IllegalArgumentException(name + " must not be null");
        }
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        if (!UUID_PATTERN.matcher(normalized).matches()) {
            throw new IllegalArgumentException(name + " must be a 36-character UUID");
        }
        return normalized;
    }

    private static boolean isAscii(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (value.charAt(i) > 0x7F) {
                return false;
            }
        }
        return true;
    }

    private static String signV2(String salt, String nonce, String deviceToken, String timestamp) {
        byte[] repeated = (nonce + nonce + nonce + nonce).getBytes(StandardCharsets.US_ASCII);
        byte[] mask = new byte[101];
        int maskOffset = 0;
        for (int index = 0; index < SEGMENT_SIZES.length; index++) {
            int start = repeated[index + 1] % 36;
            int size = SEGMENT_SIZES[index];
            System.arraycopy(repeated, start, mask, maskOffset, size);
            maskOffset += size;
        }

        byte[] source = (timestamp + salt + deviceToken + nonce).getBytes(StandardCharsets.US_ASCII);
        byte[] mixed = new byte[101];
        for (int i = 0; i < mixed.length; i++) {
            mixed[i] = (byte) (((source[i] & 0xFF) + (mask[i] & 0xFF)) >> 1);
        }

        byte[] reordered = new byte[101];
        System.arraycopy(mixed, 65, reordered, 0, 36);
        System.arraycopy(mixed, 0, reordered, 36, 13);
        System.arraycopy(mixed, 29, reordered, 49, 36);
        System.arraycopy(mixed, 13, reordered, 85, 16);

        for (int i = 0; i < reordered.length; i++) {
            int value = reordered[i] & 0xFF;
            if (value < 0x30) {
                int shifted = value + 19;
                reordered[i] = (byte) (shifted > 0x39 && shifted < 0x41 ? 0x39 : shifted);
            } else if ((value > 0x39 && value < 0x41) || (value > 0x5A && value < 0x61)) {
                reordered[i] = (byte) (value + 19);
            }
        }
        return md5Upper(reordered);
    }

    private static String md5Upper(byte[] input) {
        try {
            byte[] digest = MessageDigest.getInstance("MD5").digest(input);
            StringBuilder result = new StringBuilder(32);
            for (byte value : digest) {
                result.append(String.format(Locale.ROOT, "%02X", value & 0xFF));
            }
            return result.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("MD5 is unavailable", e);
        }
    }
}
