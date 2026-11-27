package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpCrypto;
import com.fongmi.android.tv.live.platforms.LpHttp;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Port of pure_live's HuyaSite.buildAntiCode / rotateViewerUid32 /
 * secureHuyaCdnBase / replaceQueryParameter (huya_site.dart).
 */
public final class HuyaAntiCode {

    private static long lastSignatureMillis;

    private HuyaAntiCode() {
    }

    /** Rotates only the low 32 bits left by 8; truncating the uid causes CDN 403s. */
    public static long rotateViewerUid32(long uid) {
        long low = uid & 0xFFFFFFFFL;
        long rotated = ((low << 8) | (low >>> 24)) & 0xFFFFFFFFL;
        return (uid & ~0xFFFFFFFFL) | rotated;
    }

    public static String buildAntiCode(String stream, long viewerUid, String antiCode, long fallbackUid) {
        Map<String, String> original = parseQuery(antiCode);
        String encodedFm = original.getOrDefault("fm", "").trim();
        if (encodedFm.isEmpty()) return antiCode;

        String ctype = original.getOrDefault("ctype", "").trim();
        if (ctype.isEmpty()) ctype = "huya_webh5";
        String platformId = original.getOrDefault("t", "").trim();
        if (platformId.isEmpty()) platformId = "100";
        boolean isWap = "103".equals(platformId);

        long wallMillis = System.currentTimeMillis();
        long currentMillis;
        synchronized (HuyaAntiCode.class) {
            currentMillis = Math.max(wallMillis, lastSignatureMillis + 1);
            lastSignatureMillis = currentMillis;
        }
        long currentSeconds = currentMillis / 1000;
        long uid = viewerUid > 0 ? viewerUid : fallbackUid;

        String wsTimeRaw = original.getOrDefault("wsTime", "").trim();
        long wsTimeSeconds;
        try {
            wsTimeSeconds = Long.parseLong(wsTimeRaw, 16);
        } catch (Exception e) {
            throw new IllegalStateException("Huya AntiCode has no valid wsTime");
        }
        if (currentSeconds > wsTimeSeconds + 300) {
            throw new IllegalStateException("Huya AntiCode lease expired");
        }
        String wsTime = wsTimeRaw.toLowerCase();
        long seqId = uid + currentMillis;
        String secretHash = LpCrypto.md5Hex(seqId + "|" + ctype + "|" + platformId);

        long convertUid = rotateViewerUid32(uid);
        long calcUid = isWap ? uid : convertUid;
        String secretTemplate = new String(LpCrypto.base64Decode(base64Normalize(encodedFm)), StandardCharsets.UTF_8);
        if (!secretTemplate.contains("$0") || !secretTemplate.contains("$1") || !secretTemplate.contains("$2") || !secretTemplate.contains("$3")) {
            throw new IllegalStateException("Huya AntiCode fm template is incomplete");
        }
        String secretStr = replaceFirstLiteral(secretTemplate, "$0", String.valueOf(calcUid));
        secretStr = replaceFirstLiteral(secretStr, "$1", stream);
        secretStr = replaceFirstLiteral(secretStr, "$2", secretHash);
        secretStr = replaceFirstLiteral(secretStr, "$3", wsTime);
        String wsSecret = LpCrypto.md5Hex(secretStr);

        long ct = (long) ((wsTimeSeconds + Math.random()) * 1000);
        String uuid = String.valueOf((long) (((ct % 10000000000L) + Math.random()) * 1e3 % 0xFFFFFFFFL));

        Map<String, String> result = new LinkedHashMap<>(original);
        result.remove("wsSecret");
        result.remove("seqid");
        result.remove("u");
        result.remove("uid");
        result.remove("uuid");
        result.remove("fm");
        result.put("wsSecret", wsSecret);
        result.put("wsTime", wsTime);
        result.put("seqid", String.valueOf(seqId));
        result.put("ctype", ctype);
        result.put("ver", "1");
        result.put("fs", original.getOrDefault("fs", "bgct"));
        result.put("t", platformId);
        if (isWap) {
            result.put("uid", String.valueOf(uid));
            result.put("uuid", uuid);
        } else {
            result.put("u", String.valueOf(convertUid));
        }
        return buildQuery(result);
    }

    private static String replaceFirstLiteral(String text, String target, String replacement) {
        int index = text.indexOf(target);
        if (index < 0) return text;
        return text.substring(0, index) + replacement + text.substring(index + target.length());
    }

    private static String base64Normalize(String value) {
        String normalized = value.replace('-', '+').replace('_', '/');
        int remainder = normalized.length() % 4;
        if (remainder != 0) {
            StringBuilder sb = new StringBuilder(normalized);
            for (int i = 0; i < 4 - remainder; i++) sb.append('=');
            normalized = sb.toString();
        }
        return normalized;
    }

    public static Map<String, String> parseQuery(String query) {
        Map<String, String> result = new LinkedHashMap<>();
        if (query == null) return result;
        String q = query.startsWith("?") ? query.substring(1) : query;
        for (String pair : q.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            if (eq < 0) {
                result.put(urlDecode(pair), "");
            } else {
                result.put(urlDecode(pair.substring(0, eq)), urlDecode(pair.substring(eq + 1)));
            }
        }
        return result;
    }

    private static String urlDecode(String value) {
        try {
            return java.net.URLDecoder.decode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    public static String buildQuery(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (sb.length() > 0) sb.append('&');
            sb.append(LpHttp.encodeQueryComponent(entry.getKey()))
                    .append('=')
                    .append(LpHttp.encodeQueryComponent(entry.getValue()));
        }
        return sb.toString();
    }

    /** Sets (value != null) or removes (value == null) one parameter of a raw query string. */
    public static String replaceQueryParameter(String query, String name, String value) {
        StringBuilder sb = new StringBuilder();
        boolean replaced = false;
        for (String pair : (query == null ? "" : query).split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            if (key.equals(name)) {
                if (value != null && !replaced) {
                    if (sb.length() > 0) sb.append('&');
                    sb.append(name).append('=').append(value);
                    replaced = true;
                }
                continue;
            }
            if (sb.length() > 0) sb.append('&');
            sb.append(pair);
        }
        if (value != null && !replaced) {
            if (sb.length() > 0) sb.append('&');
            sb.append(name).append('=').append(value);
        }
        return sb.toString();
    }

    /** Upgrades http -> https only for huya.com hosts. */
    public static String secureHuyaCdnBase(String line) {
        String value = line == null ? "" : line.trim();
        try {
            java.net.URI uri = java.net.URI.create(value);
            String host = uri.getHost();
            if (host != null && "http".equalsIgnoreCase(uri.getScheme())
                    && ("huya.com".equals(host) || host.endsWith(".huya.com"))) {
                value = "https" + value.substring(value.indexOf("://"));
            }
        } catch (Exception ignored) {
        }
        return value.replaceAll("/+$", "");
    }
}
