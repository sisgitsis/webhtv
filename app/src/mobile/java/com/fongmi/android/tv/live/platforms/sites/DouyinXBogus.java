package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpCrypto;

import java.security.SecureRandom;

/** Port of pure_live's douyin_xbogus.dart (danmaku signature token). */
public final class DouyinXBogus {

    private static final String XBOGUS_ALPHABET = "Dkdpgh4ZKsQB80/Mfvw36XI1R25+WUAlEi7NLboqYTOPuzmFjJnryx9HVGcaStCe";
    private static final String STANDARD_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/";
    private static final int[] ALPHABET_LOOKUP = new int[128];

    static {
        for (int i = 0; i < 64; i++) {
            ALPHABET_LOOKUP[STANDARD_ALPHABET.charAt(i)] = XBOGUS_ALPHABET.charAt(i);
        }
    }

    private DouyinXBogus() {
    }

    private static void rc4Encrypt(int key, int[] data) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) s[i] = i;
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + s[i] + key) & 0xFF;
            int tmp = s[i];
            s[i] = s[j];
            s[j] = tmp;
        }
        int ii = 0;
        j = 0;
        for (int k = 0; k < data.length; k++) {
            ii = (ii + 1) & 0xFF;
            j = (j + s[ii]) & 0xFF;
            int tmp = s[ii];
            s[ii] = s[j];
            s[j] = tmp;
            data[k] ^= s[(s[ii] + s[j]) & 0xFF];
        }
    }

    private static String encodeBase64(int[] data) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < data.length; i += 3) {
            int b0 = data[i];
            int b1 = data[i + 1];
            int b2 = data[i + 2];
            out.append((char) ALPHABET_LOOKUP[STANDARD_ALPHABET.charAt((b0 >> 2) & 0x3F)]);
            out.append((char) ALPHABET_LOOKUP[STANDARD_ALPHABET.charAt(((b0 << 4) | (b1 >> 4)) & 0x3F)]);
            out.append((char) ALPHABET_LOOKUP[STANDARD_ALPHABET.charAt(((b1 << 2) | (b2 >> 6)) & 0x3F)]);
            out.append((char) ALPHABET_LOOKUP[STANDARD_ALPHABET.charAt(b2 & 0x3F)]);
        }
        return out.toString();
    }

    private static int[] md5Last2(String hexStr) {
        byte[] bytes = new byte[16];
        for (int i = 0; i < 16; i++) {
            bytes[i] = (byte) Integer.parseInt(hexStr.substring(i * 2, i * 2 + 2), 16);
        }
        byte[] digest = LpCrypto.md5(bytes);
        return new int[]{digest[14] & 0xFF, digest[15] & 0xFF};
    }

    public static String generateXBogus(String msStub, int counter) {
        if (msStub.length() != 32) throw new IllegalArgumentException("msStub must be 32-char md5 hex string");
        SecureRandom random = new SecureRandom();
        int random1 = random.nextInt(256);
        int random2 = random.nextInt(255);
        int header = 0x40 | (random1 & 0x1F);
        int[] md5Bytes = md5Last2(msStub);
        int[] payload = {
                counter & 0x3F, 0, 1, 0x0E, 0x45, 0x3F, md5Bytes[0], md5Bytes[1], random2, 0
        };
        int checksum = 0;
        for (int i = 0; i < 9; i++) checksum ^= payload[i];
        payload[9] = checksum;
        rc4Encrypt(random2, payload);
        int[] finalData = new int[12];
        finalData[0] = header;
        finalData[1] = random2;
        System.arraycopy(payload, 0, finalData, 2, 10);
        return encodeBase64(finalData);
    }
}
