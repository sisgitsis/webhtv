package com.fongmi.android.tv.live.platforms;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

/**
 * Null-safe Gson accessors shaped like the Dart adapters' dynamic map access
 * (result["data"]["list"], value?.toString() ?? "" etc.).
 */
public final class LpJson {

    private LpJson() {
    }

    public static JsonObject obj(JsonElement element) {
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    public static JsonArray arr(JsonElement element) {
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : null;
    }

    public static JsonElement get(JsonObject object, String key) {
        if (object == null || key == null) return null;
        JsonElement element = object.get(key);
        return element == null || element.isJsonNull() ? null : element;
    }

    public static JsonObject child(JsonObject object, String key) {
        return obj(get(object, key));
    }

    public static JsonArray childArr(JsonObject object, String key) {
        return arr(get(object, key));
    }

    /** Dart: value?.toString() ?? "" — numbers keep their literal form, booleans print lowercase. */
    public static String str(JsonElement element) {
        if (element == null || element.isJsonNull()) return "";
        if (element.isJsonPrimitive()) {
            if (element.getAsJsonPrimitive().isString()) return element.getAsString();
            if (element.getAsJsonPrimitive().isBoolean()) return element.getAsBoolean() ? "true" : "false";
            if (element.getAsJsonPrimitive().isNumber()) return numberToString(element.getAsNumber());
            return element.getAsString();
        }
        return "";
    }

    public static String str(JsonObject object, String key) {
        return str(get(object, key));
    }

    public static String str(JsonObject object, String key, String fallback) {
        String value = str(get(object, key));
        return value.isEmpty() ? fallback : value;
    }

    private static String numberToString(Number number) {
        String text = number.toString();
        // Gson keeps the source literal; a JSON "123.0" should print like Dart's double toString only
        // when the value is actually fractional in the payload, which the literal already reflects.
        return text;
    }

    public static int intVal(JsonElement element, int fallback) {
        if (element == null || element.isJsonNull()) return fallback;
        try {
            if (element.isJsonPrimitive()) {
                if (element.getAsJsonPrimitive().isNumber()) return element.getAsNumber().intValue();
                String text = element.getAsString().trim();
                if (text.isEmpty()) return fallback;
                return (int) Double.parseDouble(text);
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public static int intVal(JsonObject object, String key, int fallback) {
        return intVal(get(object, key), fallback);
    }

    public static long longVal(JsonElement element, long fallback) {
        if (element == null || element.isJsonNull()) return fallback;
        try {
            if (element.isJsonPrimitive()) {
                if (element.getAsJsonPrimitive().isNumber()) return element.getAsNumber().longValue();
                String text = element.getAsString().trim();
                if (text.isEmpty()) return fallback;
                return (long) Double.parseDouble(text);
            }
        } catch (Exception ignored) {
        }
        return fallback;
    }

    public static long longVal(JsonObject object, String key, long fallback) {
        return longVal(get(object, key), fallback);
    }

    public static boolean boolVal(JsonElement element, boolean fallback) {
        if (element == null || element.isJsonNull()) return fallback;
        if (element.isJsonPrimitive()) {
            if (element.getAsJsonPrimitive().isBoolean()) return element.getAsBoolean();
            String text = element.getAsString().trim().toLowerCase();
            if ("true".equals(text) || "1".equals(text)) return true;
            if ("false".equals(text) || "0".equals(text)) return false;
        }
        return fallback;
    }

    public static boolean boolVal(JsonObject object, String key, boolean fallback) {
        return boolVal(get(object, key), fallback);
    }

    /** LpHttp.parse that swallows malformed input (danmaku payloads, scraped JSON). */
    public static com.google.gson.JsonElement parseSafe(String text) {
        try {
            return LpHttp.parse(text);
        } catch (Exception e) {
            return null;
        }
    }

    /** Some endpoints answer with a JSON string that itself contains JSON (e.g. huya cache.php). */
    public static JsonElement decodePossiblyString(JsonElement element) {
        JsonElement current = element;
        for (int i = 0; i < 3 && current != null && current.isJsonPrimitive() && current.getAsJsonPrimitive().isString(); i++) {
            String text = current.getAsString().trim();
            if (!(text.startsWith("{") || text.startsWith("["))) break;
            current = LpHttp.parse(text);
        }
        return current;
    }

    /** pure_live: normalizeNetworkImageUrl (lib/core/network/network_image_url.dart). */
    public static String normalizeImageUrl(String source) {
        String value = source == null ? "" : source.trim();
        if (value.isEmpty() || "null".equalsIgnoreCase(value)) return "";
        if (value.length() >= 2 && ((value.startsWith("\"") && value.endsWith("\"")) || (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length() - 1).trim();
        }
        if (value.isEmpty()) return "";
        if (value.startsWith("//")) return "https:" + value;
        if (value.startsWith("http://") || value.startsWith("https://")) return value;
        return "";
    }

    /** Minimal HTML entity unescape covering what douyu's HtmlUnescape usage meets in stream URLs. */
    public static String htmlUnescape(String value) {
        if (value == null || value.indexOf('&') < 0) return value == null ? "" : value;
        StringBuilder out = new StringBuilder(value.length());
        int i = 0;
        while (i < value.length()) {
            char c = value.charAt(i);
            if (c == '&') {
                int semi = value.indexOf(';', i + 1);
                if (semi > i + 1 && semi - i <= 10) {
                    String entity = value.substring(i + 1, semi);
                    String replacement = null;
                    switch (entity) {
                        case "amp": replacement = "&"; break;
                        case "lt": replacement = "<"; break;
                        case "gt": replacement = ">"; break;
                        case "quot": replacement = "\""; break;
                        case "apos": replacement = "'"; break;
                        default:
                            try {
                                if (entity.startsWith("#x") || entity.startsWith("#X")) replacement = String.valueOf((char) Integer.parseInt(entity.substring(2), 16));
                                else if (entity.startsWith("#")) replacement = String.valueOf((char) Integer.parseInt(entity.substring(1)));
                            } catch (Exception ignored) {
                            }
                    }
                    if (replacement != null) {
                        out.append(replacement);
                        i = semi + 1;
                        continue;
                    }
                }
            }
            out.append(c);
            i++;
        }
        return out.toString();
    }
}
