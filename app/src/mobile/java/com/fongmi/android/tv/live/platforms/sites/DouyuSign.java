package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpCrypto;
import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of the guest-mode parts of pure_live's DouyuUtils
 * (lib/core/network/douyu_utils.dart): process device id, the websec
 * encryption descriptor cache, and buildSignedData for getH5PlayV1.
 * The account-cookie session renewal (passport safeAuth) is NOT ported —
 * webhtv has no douyu cookie store; see the step-2 report.
 */
public final class DouyuSign {

    public static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36";
    private static final String API_ENC = "https://www.douyu.com/wgapi/livenc/liveweb/websec/getEncryption";
    private static final int EXPIRY_SAFETY_SECONDS = 30;
    private static final int MAXIMUM_CACHE_AGE_SECONDS = 5 * 60;

    private static final String DEVICE_ID = generateDeviceId();
    private static JsonObject encKey;
    private static long encKeyFetchedAtSeconds;
    private static String encKeyDeviceId;

    private DouyuSign() {
    }

    public static String deviceId() {
        return DEVICE_ID;
    }

    private static String generateDeviceId() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) sb.append(Character.forDigit(random.nextInt(16), 16));
        return sb.toString();
    }

    private static long nowSeconds() {
        return System.currentTimeMillis() / 1000;
    }

    public static Map<String, String> requestHeaders(String roomId) {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("accept", "application/json, text/plain, */*");
        headers.put("accept-language", "zh-CN,zh;q=0.9,en;q=0.7");
        headers.put("origin", "https://www.douyu.com");
        headers.put("referer", roomId == null || roomId.isEmpty() ? "https://www.douyu.com/" : "https://www.douyu.com/" + roomId);
        headers.put("user-agent", USER_AGENT);
        headers.put("cookie", "dy_did=" + DEVICE_ID + "; acf_did=" + DEVICE_ID);
        return headers;
    }

    public static boolean isEncryptionKeyUsable(JsonObject value, long nowSeconds, int safetySeconds) {
        if (value == null) return false;
        long expiresAt = LpJson.longVal(value, "expire_at", -1);
        int encTime = LpJson.intVal(value, "enc_time", -1);
        return expiresAt > nowSeconds + safetySeconds
                && encTime > 0 && encTime <= 16
                && !LpJson.str(value, "key").isEmpty()
                && !LpJson.str(value, "rand_str").isEmpty()
                && !LpJson.str(value, "enc_data").isEmpty();
    }

    private static synchronized void ensureEncKey(boolean forceRefresh) throws Exception {
        long now = nowSeconds();
        if (!forceRefresh
                && encKey != null
                && DEVICE_ID.equals(encKeyDeviceId)
                && now - encKeyFetchedAtSeconds < MAXIMUM_CACHE_AGE_SECONDS
                && isEncryptionKeyUsable(encKey, now, EXPIRY_SAFETY_SECONDS)) {
            return;
        }
        Map<String, String> params = new LinkedHashMap<>();
        params.put("did", DEVICE_ID);
        JsonElement response = LpHttp.getJson(LpHttp.buildUrl(API_ENC, params), requestHeaders(""));
        JsonObject data = LpJson.child(LpJson.obj(response), "data");
        if (data == null) throw new Exception("Douyu encryption response is missing data");
        if (!isEncryptionKeyUsable(data, nowSeconds(), EXPIRY_SAFETY_SECONDS)) {
            throw new Exception("Douyu encryption descriptor is incomplete or expired");
        }
        encKey = data;
        encKeyFetchedAtSeconds = nowSeconds();
        encKeyDeviceId = DEVICE_ID;
    }

    /** Port of buildSignedData: returns the ordered form fields for getH5PlayV1. */
    public static Map<String, String> buildSignedData(JsonObject encryptionKey, String roomId, long timestampSeconds, int rate, String cdn, String deviceId) {
        if (!isEncryptionKeyUsable(encryptionKey, timestampSeconds, 0)) {
            throw new IllegalStateException("Douyu encryption descriptor is incomplete or expired");
        }
        String key = LpJson.str(encryptionKey, "key");
        String randStr = LpJson.str(encryptionKey, "rand_str");
        int encTime = LpJson.intVal(encryptionKey, "enc_time", 0);
        String salt = LpJson.intVal(encryptionKey, "is_special", 0) == 1 ? "" : roomId + timestampSeconds;
        String secret = randStr;
        for (int i = 0; i < encTime; i++) secret = LpCrypto.md5Hex(secret + key);
        String auth = LpCrypto.md5Hex(secret + key + salt);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("enc_data", LpJson.str(encryptionKey, "enc_data"));
        form.put("tt", String.valueOf(timestampSeconds));
        form.put("did", deviceId);
        form.put("auth", auth);
        form.put("cdn", cdn == null ? "" : cdn);
        form.put("rate", String.valueOf(rate));
        form.put("hevc", "0");
        form.put("fa", "0");
        form.put("ive", "0");
        form.put("ver", "Douyu_new");
        form.put("iar", "0");
        return form;
    }

    public static Map<String, String> sign(String roomId, int rate, String cdn, boolean forceRefresh) throws Exception {
        ensureEncKey(forceRefresh);
        JsonObject key;
        synchronized (DouyuSign.class) {
            key = encKey;
        }
        return buildSignedData(key, roomId, nowSeconds(), rate, cdn, DEVICE_ID);
    }
}
