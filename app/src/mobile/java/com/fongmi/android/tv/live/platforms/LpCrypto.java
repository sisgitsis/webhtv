package com.fongmi.android.tv.live.platforms;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;

/** Small digest/encoding helpers the platform signers need (md5/sha1/hex/base64). */
public final class LpCrypto {

    private LpCrypto() {
    }

    public static byte[] digest(String algorithm, byte[] data) {
        try {
            return MessageDigest.getInstance(algorithm).digest(data);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public static byte[] md5(byte[] data) {
        return digest("MD5", data);
    }

    public static String md5Hex(String text) {
        return hex(md5(text.getBytes(StandardCharsets.UTF_8)));
    }

    public static String md5Hex(byte[] data) {
        return hex(md5(data));
    }

    public static String sha1Hex(String text) {
        return hex(digest("SHA-1", text.getBytes(StandardCharsets.UTF_8)));
    }

    public static String hex(byte[] data) {
        StringBuilder out = new StringBuilder(data.length * 2);
        for (byte b : data) {
            out.append(Character.forDigit((b >> 4) & 0xF, 16));
            out.append(Character.forDigit(b & 0xF, 16));
        }
        return out.toString();
    }

    public static byte[] unhex(String text) {
        if (text == null || (text.length() & 1) == 1) return new byte[0];
        byte[] out = new byte[text.length() / 2];
        for (int i = 0; i < out.length; i++) {
            int hi = Character.digit(text.charAt(i * 2), 16);
            int lo = Character.digit(text.charAt(i * 2 + 1), 16);
            if (hi < 0 || lo < 0) return new byte[0];
            out[i] = (byte) ((hi << 4) | lo);
        }
        return out;
    }

    private static final char[] B64 = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final int[] B64_REVERSE = new int[128];

    static {
        java.util.Arrays.fill(B64_REVERSE, -1);
        for (int i = 0; i < B64.length; i++) B64_REVERSE[B64[i]] = i;
    }

    public static String base64Encode(byte[] data) {
        StringBuilder out = new StringBuilder((data.length + 2) / 3 * 4);
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i] & 0xFF;
            int b1 = i + 1 < data.length ? data[i + 1] & 0xFF : 0;
            int b2 = i + 2 < data.length ? data[i + 2] & 0xFF : 0;
            out.append(B64[b0 >> 2]);
            out.append(B64[((b0 & 0x3) << 4) | (b1 >> 4)]);
            out.append(i + 1 < data.length ? B64[((b1 & 0xF) << 2) | (b2 >> 6)] : '=');
            out.append(i + 2 < data.length ? B64[b2 & 0x3F] : '=');
        }
        return out.toString();
    }

    /** Lenient decode (padding optional), matching Dart's base64.normalize + decode usage. */
    public static byte[] base64Decode(String text) {
        if (text == null) return new byte[0];
        StringBuilder clean = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < 128 && B64_REVERSE[c] >= 0) clean.append(c);
            else if (c == '=') break;
        }
        int length = clean.length();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream(length * 3 / 4 + 3);
        int buffer = 0;
        int bits = 0;
        for (int i = 0; i < length; i++) {
            buffer = (buffer << 6) | B64_REVERSE[clean.charAt(i)];
            bits += 6;
            if (bits >= 8) {
                bits -= 8;
                out.write((buffer >> bits) & 0xFF);
            }
        }
        return out.toByteArray();
    }
}
