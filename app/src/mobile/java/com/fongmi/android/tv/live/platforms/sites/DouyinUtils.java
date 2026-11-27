package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.google.gson.JsonObject;

import java.security.SecureRandom;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's DouyinUtils.buildRequestUrl / getMSToken
 * (douyin_utils.dart), the audience resolvers (douyin_audience.dart) and the
 * anonymous-identity helpers used by douyin_site.dart.
 */
public final class DouyinUtils {

    public static final String BROWSER_VERSION = "5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/134.0.0.0 Safari/537.36";
    public static final String USER_AGENT = "Mozilla/" + BROWSER_VERSION;
    public static final String AID = "6383";
    public static final String VERSION_CODE = "180800";
    public static final String SDK_VERSION = "1.0.15";

    private static final SecureRandom RANDOM = new SecureRandom();
    private static String anonymousUserUniqueId;
    private static String cachedCookie;

    private DouyinUtils() {
    }

    public static String getMSToken() {
        return getMSToken(184);
    }

    public static String getMSToken(int randomLength) {
        String baseStr = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789=";
        StringBuilder sb = new StringBuilder(randomLength);
        for (int i = 0; i < randomLength; i++) sb.append(baseStr.charAt(RANDOM.nextInt(baseStr.length())));
        return sb.toString();
    }

    /** Port of buildRequestUrl: merges params, forces the web fields, appends msToken and a_bogus. */
    public static String buildRequestUrl(String baseUrl, Map<String, String> params) {
        DouyinAbogus abogus = new DouyinAbogus(USER_AGENT);
        Map<String, String> merged = new LinkedHashMap<>();
        int q = baseUrl.indexOf('?');
        String base = q >= 0 ? baseUrl.substring(0, q) : baseUrl;
        if (q >= 0) {
            for (String pair : baseUrl.substring(q + 1).split("&")) {
                if (pair.isEmpty()) continue;
                int eq = pair.indexOf('=');
                if (eq < 0) merged.put(urlDecode(pair), "");
                else merged.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
            }
        }
        merged.putAll(params);
        merged.put("aid", AID);
        merged.put("compress", "gzip");
        merged.put("device_platform", "web");
        merged.put("browser_language", "zh-CN");
        merged.put("browser_platform", "Win32");
        merged.put("browser_name", "Edge");
        merged.put("browser_version", "125.0.0.0");
        if (!merged.containsKey("msToken")) merged.put("msToken", getMSToken());
        StringBuilder query = new StringBuilder();
        for (Map.Entry<String, String> entry : merged.entrySet()) {
            if (query.length() > 0) query.append('&');
            query.append(LpHttp.encodeQueryComponent(entry.getKey()))
                    .append('=')
                    .append(LpHttp.encodeQueryComponent(entry.getValue()));
        }
        String signed = query + "&a_bogus=" + abogus.generateAbogus(query.toString());
        return base + "?" + signed;
    }

    private static String urlDecode(String value) {
        try {
            return java.net.URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    /** Process-wide anonymous user_unique_id: "7" + digit 3-9 + 17 random digits. */
    public static synchronized String anonymousUserUniqueId() {
        if (anonymousUserUniqueId != null) return anonymousUserUniqueId;
        StringBuilder sb = new StringBuilder("7");
        sb.append(3 + RANDOM.nextInt(7));
        for (int i = 0; i < 17; i++) sb.append(RANDOM.nextInt(10));
        anonymousUserUniqueId = sb.toString();
        return anonymousUserUniqueId;
    }

    /** Harvests the anonymous ttwid/UIFID_TEMP cookie pair from live.douyin.com (cached). */
    public static synchronized String anonymousCookie() throws Exception {
        if (cachedCookie != null) return cachedCookie;
        cachedCookie = fetchAnonymousCookie();
        return cachedCookie;
    }

    public static String fetchAnonymousCookie() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        try (okhttp3.Response response = LpHttp.execute("https://live.douyin.com/?from_nav=1", headers, false)) {
            return harvestCookie(response);
        }
    }

    static String harvestCookie(okhttp3.Response response) {
        Map<String, String> found = new LinkedHashMap<>();
        for (String setCookie : response.headers("Set-Cookie")) {
            int semi = setCookie.indexOf(';');
            String pair = (semi >= 0 ? setCookie.substring(0, semi) : setCookie).trim();
            int eq = pair.indexOf('=');
            if (eq <= 0) continue;
            String name = pair.substring(0, eq).trim();
            if ("ttwid".equals(name) || "UIFID_TEMP".equals(name)) {
                found.put(name, pair);
            }
        }
        return String.join("; ", found.values());
    }

    // ------------------------------------------------------------------ audience

    private static final Pattern HAS_DIGIT = Pattern.compile("[0-9]");
    private static final Pattern NUMBER = Pattern.compile("[0-9]+(?:\\.[0-9]+)?");

    private static String firstNumericText(String... candidates) {
        for (String text : candidates) {
            if (text == null) continue;
            String value = text.trim();
            if (!value.isEmpty() && !"null".equals(value) && HAS_DIGIT.matcher(value).find()) return value;
        }
        return "";
    }

    private static String nestedStr(JsonObject parent, String childKey, String key) {
        JsonObject child = LpJson.child(parent, childKey);
        return child == null ? null : LpJson.str(child, key);
    }

    /** Port of douyinOnlineViewers. */
    public static String onlineViewers(JsonObject room) {
        if (room == null) return "";
        return firstNumericText(
                LpJson.str(room, "user_count"),
                LpJson.str(room, "user_count_str"),
                LpJson.str(room, "online_user_count"),
                LpJson.str(room, "online_user_for_anchor"),
                nestedStr(room, "room_view_stats", "user_count"),
                nestedStr(room, "room_view_stats", "online_user_count"),
                nestedStr(room, "room_view_stats", "online_user_for_anchor"),
                nestedStr(room, "stats", "user_count"),
                nestedStr(room, "stats", "online_user_count"),
                nestedStr(room, "stats", "online_user_for_anchor"));
    }

    /** Port of douyinTotalViewers. */
    public static String totalViewers(JsonObject room) {
        if (room == null) return "";
        String[] candidates = {
                nestedStr(room, "room_view_stats", "display_value"),
                nestedStr(room, "room_view_stats", "total_user_str"),
                nestedStr(room, "room_view_stats", "total_user"),
                nestedStr(room, "stats", "total_user_str"),
                nestedStr(room, "stats", "total_user"),
                LpJson.str(room, "total_user_str"),
                LpJson.str(room, "total_user")
        };
        for (String candidate : candidates) {
            if (candidate == null) continue;
            String text = candidate.trim();
            if (text.isEmpty() || "null".equals(text) || !HAS_DIGIT.matcher(text).find()) continue;
            String normalized = text.replace(",", "").replace("，", "");
            Matcher matcher = NUMBER.matcher(normalized);
            double number = 0;
            if (matcher.find()) {
                try {
                    number = Double.parseDouble(matcher.group());
                } catch (Exception ignored) {
                }
            }
            if (number > 0) return text;
        }
        return "";
    }
}
