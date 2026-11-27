package com.fongmi.android.tv.live.platforms;

import com.github.catvod.net.OkHttp;
import com.google.gson.JsonElement;
import com.google.gson.JsonParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import okhttp3.FormBody;
import okhttp3.HttpUrl;
import okhttp3.MediaType;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

/**
 * Synchronous HTTP facade over the app's shared OkHttp stack
 * (com.github.catvod.net.OkHttp), mirroring the semantics of pure_live's
 * HttpClient: JSON responses are decoded, HTTP error statuses throw.
 * All methods block; call off the UI thread.
 */
public final class LpHttp {

    private LpHttp() {
    }

    public static okhttp3.OkHttpClient client() {
        return OkHttp.client();
    }

    private static Request.Builder request(String url, Map<String, String> headers) {
        Request.Builder builder = new Request.Builder().url(url);
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) builder.header(entry.getKey(), entry.getValue());
            }
        }
        return builder;
    }

    private static String body(Response response) throws IOException {
        if (!response.isSuccessful()) {
            response.close();
            throw new IOException("HTTP " + response.code());
        }
        try (Response res = response) {
            return res.body() == null ? "" : res.body().string();
        }
    }

    public static String getText(String url, Map<String, String> headers) throws IOException {
        return body(client().newCall(request(url, headers).get().build()).execute());
    }

    public static JsonElement getJson(String url, Map<String, String> headers) throws IOException {
        return parse(getText(url, headers));
    }

    public static JsonElement postJson(String url, Map<String, String> headers, String jsonBody, String contentType) throws IOException {
        MediaType type = MediaType.parse(contentType == null ? "application/json; charset=utf-8" : contentType);
        RequestBody requestBody = RequestBody.create(jsonBody == null ? "" : jsonBody, type);
        return parse(body(client().newCall(request(url, headers).post(requestBody).build()).execute()));
    }

    public static JsonElement postForm(String url, Map<String, String> headers, Map<String, String> form) throws IOException {
        FormBody.Builder formBuilder = new FormBody.Builder();
        if (form != null) {
            for (Map.Entry<String, String> entry : form.entrySet()) formBuilder.add(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
        }
        return parse(body(client().newCall(request(url, headers).post(formBuilder.build()).build()).execute()));
    }

    /** POST a pre-encoded form string (douyu's signed body is built as a query string in pure_live). */
    public static JsonElement postFormEncoded(String url, Map<String, String> headers, String encodedForm) throws IOException {
        RequestBody requestBody = RequestBody.create(encodedForm == null ? "" : encodedForm, MediaType.parse("application/x-www-form-urlencoded"));
        return parse(body(client().newCall(request(url, headers).post(requestBody).build()).execute()));
    }

    /** Raw response for flows that harvest Set-Cookie headers (douyin/kuaishou anonymous sessions). Caller closes. */
    public static Response execute(String url, Map<String, String> headers, boolean head) throws IOException {
        Request.Builder builder = request(url, headers);
        if (head) builder.head();
        else builder.get();
        return client().newCall(builder.build()).execute();
    }

    public static JsonElement parse(String text) {
        if (text == null || text.trim().isEmpty()) return null;
        return JsonParser.parseString(text);
    }

    /** Builds a URL with query parameters (insertion order preserved). */
    public static String buildUrl(String base, Map<String, String> params) {
        HttpUrl parsed = HttpUrl.parse(base);
        if (parsed == null) return base;
        HttpUrl.Builder builder = parsed.newBuilder();
        if (params != null) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                builder.addQueryParameter(entry.getKey(), entry.getValue() == null ? "" : entry.getValue());
            }
        }
        return builder.build().toString();
    }

    /**
     * Dart's Uri.encodeQueryComponent, used verbatim by the bilibili WBI and
     * douyin aBogus signers: UTF-8 percent-encoding, space becomes '+',
     * [A-Za-z0-9-_.!~*'()] stay literal.
     */
    public static String encodeQueryComponent(String value) {
        StringBuilder out = new StringBuilder();
        byte[] bytes = value.getBytes(StandardCharsets.UTF_8);
        for (byte b : bytes) {
            int c = b & 0xFF;
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || c == '-' || c == '_' || c == '.' || c == '!' || c == '~' || c == '*' || c == '\'' || c == '(' || c == ')') {
                out.append((char) c);
            } else if (c == ' ') {
                out.append('+');
            } else {
                out.append('%');
                out.append(Character.toUpperCase(Character.forDigit((c >> 4) & 0xF, 16)));
                out.append(Character.toUpperCase(Character.forDigit(c & 0xF, 16)));
            }
        }
        return out.toString();
    }
}
