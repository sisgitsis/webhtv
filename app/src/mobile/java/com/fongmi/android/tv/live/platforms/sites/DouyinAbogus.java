package com.fongmi.android.tv.live.platforms.sites;

import java.nio.charset.StandardCharsets;
import java.util.Random;

/**
 * Port of pure_live's ABogus (lib/shared/platforms/douyin/abogus.dart),
 * including the SM3-based params hashing, the RC4 UA token, the mutating
 * bigArray transform and the custom base64 alphabets. A fresh instance is
 * created per signed request, exactly like the Dart code, because
 * transformBytes mutates bigArray.
 *
 * Dart "strings" in the algorithm are sequences of char codes (some values
 * exceed 255), so this port models them as int[] code arrays.
 */
public class DouyinAbogus {

    private static final String ALPHABET_0 = "Dkdpgh2ZmsQB80/MfvV36XI1R45-WUAlEixNLwoqYTOPuzKFjJnry79HbGcaStCe";
    private static final String ALPHABET_1 = "ckdp1h4ZKsUB80/Mfvw36XIgR25+WQAlEi7NLboqYTOPuzmFjJnryx9HVGDaStCe";
    private static final int AID = 6383;
    private static final int PAGE_ID = 0;
    private static final int[] OPTIONS = {0, 1, 14};
    private static final byte[] UA_KEY = {0, 1, 14};

    private static final int[] SORT_INDEX = {
            18, 20, 52, 26, 30, 34, 58, 38, 40, 53, 42, 21, 27, 54, 55, 31, 35, 57, 39, 41, 43, 22,
            28, 32, 60, 36, 23, 29, 33, 37, 44, 45, 59, 46, 47, 48, 49, 50, 24, 25, 65, 66, 70, 71
    };
    private static final int[] SORT_INDEX_2 = {
            18, 20, 26, 30, 34, 38, 40, 42, 21, 27, 31, 35, 39, 41, 43, 22, 28, 32, 36, 23, 29, 33,
            37, 44, 45, 46, 47, 48, 49, 50, 24, 25, 52, 53, 54, 55, 57, 58, 59, 60, 65, 66, 70, 71
    };

    // Copied verbatim from abogus.dart (CryptoUtility.bigArray).
    private static final int[] BIG_ARRAY_SEED = {
            121, 243, 55, 234, 103, 36, 47, 228, 30, 231, 106, 6, 115, 95, 78, 101,
            250, 207, 198, 50, 139, 227, 220, 105, 97, 143, 34, 28, 194, 215, 18, 100,
            159, 160, 43, 8, 169, 217, 180, 120, 247, 45, 90, 11, 27, 197, 46, 3,
            84, 72, 5, 68, 62, 56, 221, 75, 144, 79, 73, 161, 178, 81, 64, 187,
            134, 117, 186, 118, 16, 241, 130, 71, 89, 147, 122, 129, 65, 40, 88, 150,
            110, 219, 199, 255, 181, 254, 48, 4, 195, 248, 208, 32, 116, 167, 69, 201,
            17, 124, 125, 104, 96, 83, 80, 127, 236, 108, 154, 126, 204, 15, 20, 135,
            112, 158, 13, 1, 188, 164, 210, 237, 222, 98, 212, 77, 253, 42, 170, 202,
            26, 22, 29, 182, 251, 10, 173, 152, 58, 138, 54, 141, 185, 33, 157, 31,
            252, 132, 233, 235, 102, 196, 191, 223, 240, 148, 39, 123, 92, 82, 128, 109,
            57, 24, 38, 113, 209, 245, 2, 119, 153, 229, 189, 214, 230, 174, 232, 63,
            52, 205, 86, 140, 66, 175, 111, 171, 246, 133, 238, 193, 99, 60, 74, 91,
            225, 51, 76, 37, 145, 211, 166, 151, 213, 206, 0, 200, 244, 176, 218, 44,
            184, 172, 49, 216, 93, 168, 53, 21, 183, 41, 67, 85, 224, 155, 226, 242,
            87, 177, 146, 70, 190, 12, 162, 19, 137, 114, 25, 165, 163, 192, 23, 59,
            9, 94, 179, 107, 35, 7, 142, 131, 239, 203, 149, 136, 61, 249, 14, 156
    };

    private final String userAgent;
    private final String browserFp;
    private final int[] bigArray = BIG_ARRAY_SEED.clone();
    private final Random random = new Random();

    public DouyinAbogus(String userAgent) {
        this.userAgent = userAgent;
        this.browserFp = generateFingerprint();
    }

    private String generateFingerprint() {
        int innerWidth = 1024 + random.nextInt(897);
        int innerHeight = 768 + random.nextInt(313);
        int outerWidth = innerWidth + 24 + random.nextInt(9);
        int outerHeight = innerHeight + 75 + random.nextInt(16);
        int screenY = new int[]{0, 30}[random.nextInt(2)];
        int sizeWidth = 1024 + random.nextInt(897);
        int sizeHeight = 768 + random.nextInt(313);
        int availWidth = 1280 + random.nextInt(641);
        int availHeight = 800 + random.nextInt(281);
        return innerWidth + "|" + innerHeight + "|" + outerWidth + "|" + outerHeight
                + "|0|" + screenY + "|0|0|" + sizeWidth + "|" + sizeHeight
                + "|" + availWidth + "|" + availHeight + "|" + innerWidth + "|" + innerHeight + "|24|24|Win32";
    }

    private static byte[] sm3(byte[] input) {
        return DouyinSm3.hash(input);
    }

    /** paramsToArray for a String input (salt "cus" appended when addSalt). */
    private static int[] paramsToArray(String param, boolean addSalt) {
        byte[] digest = sm3((addSalt ? param + "cus" : param).getBytes(StandardCharsets.UTF_8));
        return toCodes(digest);
    }

    /** paramsToArray for a byte-list input (hashed directly, never salted). */
    private static int[] paramsToArray(byte[] param) {
        return toCodes(sm3(param));
    }

    private static int[] toCodes(byte[] bytes) {
        int[] codes = new int[bytes.length];
        for (int i = 0; i < bytes.length; i++) codes[i] = bytes[i] & 0xFF;
        return codes;
    }

    private static byte[] toBytes(int[] codes) {
        byte[] bytes = new byte[codes.length];
        for (int i = 0; i < codes.length; i++) bytes[i] = (byte) codes[i];
        return bytes;
    }

    static byte[] rc4Encrypt(byte[] key, int[] plaintextCodes) {
        int[] s = new int[256];
        for (int i = 0; i < 256; i++) s[i] = i;
        int j = 0;
        for (int i = 0; i < 256; i++) {
            j = (j + s[i] + (key[i % key.length] & 0xFF)) % 256;
            int tmp = s[i];
            s[i] = s[j];
            s[j] = tmp;
        }
        int i = 0;
        j = 0;
        byte[] out = new byte[plaintextCodes.length];
        for (int n = 0; n < plaintextCodes.length; n++) {
            i = (i + 1) % 256;
            j = (j + s[i]) % 256;
            int tmp = s[i];
            s[i] = s[j];
            s[j] = tmp;
            int k = s[(s[i] + s[j]) % 256];
            out[n] = (byte) (plaintextCodes[n] ^ k);
        }
        return out;
    }

    /** CryptoUtility.base64Encode over char codes with the selected alphabet. */
    private static String base64EncodeCodes(int[] codes, String alphabet) {
        StringBuilder binary = new StringBuilder(codes.length * 8);
        for (int code : codes) {
            String bits = Integer.toBinaryString(code & 0xFF);
            for (int i = bits.length(); i < 8; i++) binary.append('0');
            binary.append(bits);
        }
        int paddingLength = (6 - binary.length() % 6) % 6;
        for (int i = 0; i < paddingLength; i++) binary.append('0');
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < binary.length(); i += 6) {
            int index = Integer.parseInt(binary.substring(i, i + 6), 2);
            out.append(alphabet.charAt(index));
        }
        for (int i = 0; i < paddingLength / 2; i++) out.append('=');
        return out.toString();
    }

    private int[] transformBytes(int[] codes) {
        int[] result = new int[codes.length];
        int indexB = bigArray[1];
        int initialValue = 0;
        int valueE = 0;
        for (int index = 0; index < codes.length; index++) {
            int sumInitial;
            if (index == 0) {
                initialValue = bigArray[indexB];
                sumInitial = indexB + initialValue;
                bigArray[1] = initialValue;
                bigArray[indexB] = indexB;
            } else {
                sumInitial = initialValue + valueE;
            }
            sumInitial %= bigArray.length;
            int valueF = bigArray[sumInitial];
            result[index] = codes[index] ^ valueF;
            valueE = bigArray[(index + 2) % bigArray.length];
            sumInitial = (indexB + valueE) % bigArray.length;
            initialValue = bigArray[sumInitial];
            bigArray[sumInitial] = bigArray[(index + 2) % bigArray.length];
            bigArray[(index + 2) % bigArray.length] = initialValue;
            indexB = sumInitial;
        }
        return result;
    }

    private int[] generateRandomBytes() {
        int[] result = new int[12];
        for (int group = 0; group < 3; group++) {
            int rd = random.nextInt(10000);
            result[group * 4] = ((rd & 255) & 170) | 1;
            result[group * 4 + 1] = ((rd & 255) & 85) | 2;
            result[group * 4 + 2] = ((rd >>> 8) & 170) | 5;
            result[group * 4 + 3] = ((rd >>> 8) & 85) | 40;
        }
        return result;
    }

    private static String abogusEncode(int[] codes, String alphabet) {
        StringBuilder out = new StringBuilder();
        int[] shifts = {18, 12, 6, 0};
        int[] masks = {0xFC0000, 0x03F000, 0x0FC0, 0x3F};
        for (int i = 0; i < codes.length; i += 3) {
            int n;
            if (i + 2 < codes.length) {
                n = (codes[i] << 16) | (codes[i + 1] << 8) | codes[i + 2];
            } else if (i + 1 < codes.length) {
                n = (codes[i] << 16) | (codes[i + 1] << 8);
            } else {
                n = codes[i] << 16;
            }
            for (int j = 0; j < shifts.length; j++) {
                if (shifts[j] == 6 && i + 1 >= codes.length) break;
                if (shifts[j] == 0 && i + 2 >= codes.length) break;
                out.append(alphabet.charAt((n & masks[j]) >> shifts[j]));
            }
        }
        int pad = (4 - out.length() % 4) % 4;
        for (int i = 0; i < pad; i++) out.append('=');
        return out.toString();
    }

    private static int jsShiftRight(long value, int n) {
        return (int) ((value & 0xFFFFFFFFL) >>> n);
    }

    /** Returns the a_bogus value for the given query string (Dart returns a list; the token is element 1). */
    public String generateAbogus(String params) {
        long[] abDir = new long[72];
        abDir[8] = 3;
        abDir[18] = 44;
        abDir[66] = 0;
        abDir[69] = 0;
        abDir[70] = 0;
        abDir[71] = 0;

        long startMs = System.currentTimeMillis();
        int[] array1 = paramsToArray(toBytes(paramsToArray(params, true)));
        int[] array2 = paramsToArray(toBytes(paramsToArray("", true)));
        int[] uaCodes = new int[userAgent.length()];
        for (int i = 0; i < userAgent.length(); i++) uaCodes[i] = userAgent.charAt(i);
        String uaToken = base64EncodeCodes(toCodes(rc4Encrypt(UA_KEY, uaCodes)), ALPHABET_1);
        int[] array3 = paramsToArray(uaToken, false);
        long endMs = System.currentTimeMillis();

        abDir[20] = (startMs >> 24) & 255;
        abDir[21] = (startMs >> 16) & 255;
        abDir[22] = (startMs >> 8) & 255;
        abDir[23] = startMs & 255;
        abDir[24] = jsShiftRight(startMs, 32);
        abDir[25] = jsShiftRight(startMs, 40);
        abDir[26] = (OPTIONS[0] >> 24) & 255;
        abDir[27] = (OPTIONS[0] >> 16) & 255;
        abDir[28] = (OPTIONS[0] >> 8) & 255;
        abDir[29] = OPTIONS[0] & 255;
        abDir[30] = (OPTIONS[1] / 256) & 255;
        abDir[31] = (OPTIONS[1] % 256) & 255;
        abDir[32] = (OPTIONS[1] >> 24) & 255;
        abDir[33] = (OPTIONS[1] >> 16) & 255;
        abDir[34] = (OPTIONS[2] >> 24) & 255;
        abDir[35] = (OPTIONS[2] >> 16) & 255;
        abDir[36] = (OPTIONS[2] >> 8) & 255;
        abDir[37] = OPTIONS[2] & 255;
        abDir[38] = array1[21];
        abDir[39] = array1[22];
        abDir[40] = array2[21];
        abDir[41] = array2[22];
        abDir[42] = array3[23];
        abDir[43] = array3[24];
        abDir[44] = (endMs >> 24) & 255;
        abDir[45] = (endMs >> 16) & 255;
        abDir[46] = (endMs >> 8) & 255;
        abDir[47] = endMs & 255;
        abDir[48] = abDir[8];
        abDir[49] = jsShiftRight(endMs, 32);
        abDir[50] = jsShiftRight(endMs, 40);
        abDir[51] = (PAGE_ID >> 24) & 255;
        abDir[52] = (PAGE_ID >> 16) & 255;
        abDir[53] = (PAGE_ID >> 8) & 255;
        abDir[54] = PAGE_ID & 255;
        abDir[55] = PAGE_ID;
        abDir[56] = AID;
        abDir[57] = AID & 255;
        abDir[58] = (AID >> 8) & 255;
        abDir[59] = (AID >> 16) & 255;
        abDir[60] = (AID >> 24) & 255;
        abDir[64] = browserFp.length();
        abDir[65] = browserFp.length();

        int[] sorted = new int[SORT_INDEX.length + browserFp.length() + 1];
        int p = 0;
        for (int index : SORT_INDEX) sorted[p++] = (int) abDir[index];
        for (int i = 0; i < browserFp.length(); i++) sorted[p++] = browserFp.charAt(i);
        long abXor = 0;
        for (int i = 0; i < SORT_INDEX_2.length; i++) {
            abXor = i == 0 ? abDir[SORT_INDEX_2[i]] : abXor ^ abDir[SORT_INDEX_2[i]];
        }
        sorted[p] = (int) abXor;

        int[] randomPrefix = generateRandomBytes();
        int[] transformed = transformBytes(sorted);
        int[] combined = new int[randomPrefix.length + transformed.length];
        System.arraycopy(randomPrefix, 0, combined, 0, randomPrefix.length);
        System.arraycopy(transformed, 0, combined, randomPrefix.length, transformed.length);
        return abogusEncode(combined, ALPHABET_0);
    }
}
