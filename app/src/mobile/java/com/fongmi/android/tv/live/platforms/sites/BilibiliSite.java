package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpArea;
import com.fongmi.android.tv.live.platforms.LpCategory;
import com.fongmi.android.tv.live.platforms.LpCrypto;
import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.fongmi.android.tv.live.platforms.LpPlayResolution;
import com.fongmi.android.tv.live.platforms.LpQuality;
import com.fongmi.android.tv.live.platforms.LpQualityLabel;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpSite;
import com.fongmi.android.tv.live.platforms.LpStatus;
import com.fongmi.android.tv.live.platforms.danmaku.BilibiliDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's BiliBiliSite (bilibili_site.dart), guest mode: pure_live
 * reads an optional account cookie from its settings; webhtv has no such
 * store, so requests run anonymously with a buvid3/buvid4 device cookie from
 * the spi endpoint, exactly like pure_live with an empty cookie setting.
 */
public class BilibiliSite implements LpSite {

    public static final String ID = "bilibili";
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/138.0.0.0 Safari/537.36";
    private static final String REFERER = "https://live.bilibili.com/";
    private static final String CAROUSEL_QUALITY_ID = "carousel";

    private static String buvid3 = "";
    private static String buvid4 = "";
    private static String imgKey = "";
    private static String subKey = "";
    private static long wbiKeysUpdatedAt = 0;
    private String accessId = "";

    private static final int[] MIXIN_KEY_ENC_TAB = {
            46, 47, 18, 2, 53, 8, 23, 32, 15, 50, 10, 31, 58, 3, 45, 35, 27, 43, 5, 49,
            33, 9, 42, 19, 29, 28, 14, 39, 12, 38, 41, 13, 37, 48, 7, 16, 24, 55, 40, 61,
            26, 17, 0, 1, 60, 51, 30, 4, 22, 25, 54, 21, 56, 59, 6, 63, 57, 62, 11, 36,
            20, 34, 44, 52
    };

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "哔哩哔哩直播";
    }

    // ------------------------------------------------------------------ headers / buvid / WBI

    private Map<String, String> getHeader() throws Exception {
        ensureBuvid();
        Map<String, String> header = new LinkedHashMap<>();
        header.put("user-agent", UA);
        header.put("referer", REFERER);
        header.put("cookie", "buvid3=" + buvid3 + ";buvid4=" + buvid4 + ";");
        return header;
    }

    private synchronized void ensureBuvid() {
        if (!buvid3.isEmpty()) return;
        try {
            Map<String, String> header = new HashMap<>();
            header.put("user-agent", UA);
            header.put("referer", REFERER);
            header.put("cookie", "");
            JsonObject data = LpJson.obj(LpJson.child(LpJson.obj(LpHttp.getJson("https://api.bilibili.com/x/frontend/finger/spi", header)), "data"));
            if (data != null) {
                buvid3 = LpJson.str(data, "b_3");
                buvid4 = LpJson.str(data, "b_4");
            }
        } catch (Exception ignored) {
            buvid3 = "";
            buvid4 = "";
        }
    }

    private synchronized String[] getWbiKeys(boolean forceRefresh) throws Exception {
        long now = System.currentTimeMillis();
        if (!forceRefresh && !imgKey.isEmpty() && !subKey.isEmpty() && now - wbiKeysUpdatedAt < 6L * 60 * 60 * 1000) {
            return new String[]{imgKey, subKey};
        }
        JsonElement resp = LpHttp.getJson("https://api.bilibili.com/x/web-interface/nav", getHeader());
        JsonObject wbiImg = LpJson.child(LpJson.child(LpJson.obj(resp), "data"), "wbi_img");
        String imgUrl = LpJson.str(wbiImg, "img_url");
        String subUrl = LpJson.str(wbiImg, "sub_url");
        imgKey = fileNameNoExt(imgUrl);
        subKey = fileNameNoExt(subUrl);
        wbiKeysUpdatedAt = System.currentTimeMillis();
        return new String[]{imgKey, subKey};
    }

    private static String fileNameNoExt(String url) {
        int slash = url.lastIndexOf('/');
        String name = slash >= 0 ? url.substring(slash + 1) : url;
        int dot = name.indexOf('.');
        return dot >= 0 ? name.substring(0, dot) : name;
    }

    private static String getMixinKey(String origin) {
        StringBuilder sb = new StringBuilder();
        for (int i : MIXIN_KEY_ENC_TAB) sb.append(origin.charAt(i));
        return sb.substring(0, 32);
    }

    /** Port of getWbiSign: returns the original params + wts + w_rid. */
    private Map<String, String> getWbiSign(String url, boolean forceRefresh) throws Exception {
        String[] keys = getWbiKeys(forceRefresh);
        String mixinKey = getMixinKey(keys[0] + keys[1]);
        Map<String, String> queryParams = parseQuery(url);
        queryParams.put("wts", String.valueOf(System.currentTimeMillis() / 1000));
        List<String> sortedKeys = new ArrayList<>(queryParams.keySet());
        Collections.sort(sortedKeys);
        StringBuilder query = new StringBuilder();
        for (String key : sortedKeys) {
            String value = queryParams.get(key).replaceAll("[!'()*]", "");
            if (query.length() > 0) query.append('&');
            query.append(key).append('=').append(LpHttp.encodeQueryComponent(value));
        }
        queryParams.put("w_rid", LpCrypto.md5Hex(query.toString() + mixinKey));
        return queryParams;
    }

    private static Map<String, String> parseQuery(String url) {
        Map<String, String> params = new LinkedHashMap<>();
        int q = url.indexOf('?');
        if (q < 0) return params;
        String query = url.substring(q + 1);
        for (String pair : query.split("&")) {
            if (pair.isEmpty()) continue;
            int eq = pair.indexOf('=');
            try {
                if (eq < 0) params.put(URLDecoder.decode(pair, StandardCharsets.UTF_8.name()), "");
                else params.put(URLDecoder.decode(pair.substring(0, eq), StandardCharsets.UTF_8.name()), URLDecoder.decode(pair.substring(eq + 1), StandardCharsets.UTF_8.name()));
            } catch (Exception ignored) {
            }
        }
        return params;
    }

    private static String signedUrl(String base, Map<String, String> params) {
        StringBuilder sb = new StringBuilder(base).append('?');
        boolean first = true;
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (!first) sb.append('&');
            first = false;
            sb.append(LpHttp.encodeQueryComponent(entry.getKey())).append('=').append(LpHttp.encodeQueryComponent(entry.getValue()));
        }
        return sb.toString();
    }

    private String getAccessId() throws Exception {
        if (!accessId.isEmpty()) return accessId;
        String resp = LpHttp.getText("https://live.bilibili.com/lol", getHeader());
        Matcher m = Pattern.compile("\"access_id\":\"(.*?)\"").matcher(resp);
        accessId = m.find() ? m.group(1).replace("\\", "") : "";
        return accessId;
    }

    // ------------------------------------------------------------------ categories / rooms

    @Override
    public List<LpCategory> getCategories() throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("need_entrance", "1");
        params.put("parent_id", "0");
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://api.live.bilibili.com/room/v1/Area/getList", params), getHeader());
        List<LpCategory> categories = new ArrayList<>();
        JsonArray data = LpJson.childArr(LpJson.obj(result), "data");
        if (data == null) return categories;
        for (JsonElement itemEl : data) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpCategory category = new LpCategory(LpJson.str(item, "id"), LpJson.str(item, "name"));
            JsonArray list = LpJson.childArr(item, "list");
            if (list != null) {
                for (JsonElement subEl : list) {
                    JsonObject sub = LpJson.obj(subEl);
                    if (sub == null) continue;
                    LpArea area = new LpArea(
                            LpJson.str(sub, "id"),
                            LpJson.str(sub, "name"),
                            LpJson.str(sub, "parent_id"),
                            LpJson.str(sub, "pic") + "@100w.png",
                            ID,
                            LpJson.str(sub, "parent_name"));
                    category.children.add(area);
                }
            }
            categories.add(category);
        }
        return categories;
    }

    @Override
    public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
        String baseUrl = "https://api.live.bilibili.com/xlive/web-interface/v1/second/getList";
        String url = baseUrl + "?platform=web&parent_area_id=" + category.areaType + "&area_id=" + category.areaId + "&sort_type=online&page=" + page + "&w_webid=" + getAccessId();
        Map<String, String> queryParams = getWbiSign(url, false);
        JsonElement result = LpHttp.getJson(signedUrl(baseUrl, queryParams), getHeader());
        JsonObject root = LpJson.obj(result);
        if (LpJson.intVal(root, "code", 0) == -352) throw new Exception("Bilibili getList rejected: -352");
        List<LpRoom> items = new ArrayList<>();
        JsonArray list = LpJson.childArr(LpJson.child(root, "data"), "list");
        if (list == null) return items;
        for (JsonElement itemEl : list) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "roomid"), ID);
            room.title = LpJson.str(item, "title");
            room.cover = LpJson.str(item, "cover") + "@400w.jpg";
            room.nick = LpJson.str(item, "uname");
            room.avatar = LpJson.str(item, "face");
            room.watching = LpJson.str(item, "online");
            room.popularity = room.watching;
            room.area = LpJson.str(item, "area_name");
            room.status = true;
            room.liveStatus = LpStatus.LIVE;
            items.add(room);
        }
        sortByPopularity(items);
        return items;
    }

    @Override
    public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
        Exception rankedError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("areaId", "0");
                params.put("parent_area_id", "0");
                params.put("sort", "online");
                params.put("pageSize", String.valueOf(Math.max(1, Math.min(pageSize, 30))));
                params.put("page", String.valueOf(page));
                JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://api.live.bilibili.com/room/v1/Area/getListByAreaID", params), getHeader());
                return parseRecommendRooms(result);
            } catch (Exception e) {
                rankedError = e;
                if (attempt == 0) Thread.sleep(180);
            }
        }
        try {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("platform", "web");
            params.put("page", String.valueOf(page));
            JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://api.live.bilibili.com/xlive/web-interface/v1/webMain/getMoreRecList", params), getHeader());
            return parseRecommendRooms(result);
        } catch (Exception fallbackError) {
            throw new Exception("Bilibili recommend failed: ranked=" + rankedError + "; fallback=" + fallbackError);
        }
    }

    private List<LpRoom> parseRecommendRooms(JsonElement response) throws Exception {
        JsonObject root = LpJson.obj(response);
        if (root == null) throw new Exception("Bilibili response is not an object");
        if (LpJson.intVal(root, "code", 0) != 0) {
            throw new Exception("Bilibili API code=" + LpJson.str(root, "code") + ": " + LpJson.str(root, "message"));
        }
        JsonElement data = LpJson.get(root, "data");
        JsonElement rawList = data != null && data.isJsonObject() ? LpJson.get(LpJson.obj(data), "recommend_room_list") : data;
        List<LpRoom> rooms = new ArrayList<>();
        JsonArray list = LpJson.arr(rawList);
        if (list == null) throw new Exception("Bilibili recommendation list is missing");
        for (JsonElement raw : list) {
            JsonObject item = LpJson.obj(raw);
            if (item == null) continue;
            String roomId = LpJson.str(item, "roomid");
            if (roomId.isEmpty()) roomId = LpJson.str(item, "room_id");
            if (roomId.isEmpty()) continue;
            String cover = LpJson.normalizeImageUrl(LpJson.str(item, "cover").isEmpty() ? LpJson.str(item, "user_cover") : LpJson.str(item, "cover"));
            LpRoom room = new LpRoom(roomId, ID);
            room.title = LpJson.str(item, "title");
            room.cover = cover.isEmpty() ? "" : cover + "@400w.jpg";
            room.area = LpJson.str(item, "area_v2_name").isEmpty() ? (LpJson.str(item, "area_name").isEmpty() ? LpJson.str(item, "areaName") : LpJson.str(item, "area_name")) : LpJson.str(item, "area_v2_name");
            room.nick = LpJson.str(item, "uname");
            room.avatar = LpJson.normalizeImageUrl(LpJson.str(item, "face"));
            room.watching = LpJson.str(item, "online");
            room.popularity = room.watching;
            room.status = true;
            room.liveStatus = LpStatus.LIVE;
            rooms.add(room);
        }
        sortByPopularity(rooms);
        return rooms;
    }

    /** Approximation of pure_live's compareAudienceRanking for popularity lists. */
    private static void sortByPopularity(List<LpRoom> rooms) {
        rooms.sort((left, right) -> {
            boolean leftHas = hasDigit(left.watching);
            boolean rightHas = hasDigit(right.watching);
            if (leftHas != rightHas) return leftHas ? -1 : 1;
            long lv = LpRoom.parseAudienceNumber(left.watching);
            long rv = LpRoom.parseAudienceNumber(right.watching);
            if (lv != rv) return Long.compare(rv, lv);
            return String.valueOf(left.roomId).compareTo(String.valueOf(right.roomId));
        });
    }

    private static boolean hasDigit(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); i++) if (Character.isDigit(text.charAt(i))) return true;
        return false;
    }

    private static LpStatus statusOf(JsonElement value) {
        int status = LpJson.intVal(value, -1);
        if (status == 1) return LpStatus.LIVE;
        if (status == 2) return LpStatus.CAROUSEL;
        return LpStatus.OFFLINE;
    }

    // ------------------------------------------------------------------ detail

    private JsonObject getRoomInfo(String roomId) throws Exception {
        String baseUrl = "https://api.live.bilibili.com/xlive/web-room/v1/index/getInfoByRoom";
        String url = baseUrl + "?room_id=" + roomId;
        Exception lastError = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            try {
                Map<String, String> queryParams = getWbiSign(url, attempt > 0);
                JsonElement result = LpHttp.getJson(signedUrl(baseUrl, queryParams), getHeader());
                JsonObject root = LpJson.obj(result);
                if (root == null) throw new Exception("Bilibili room response is not an object");
                int code = LpJson.intVal(root, "code", -1);
                if (code != 0) throw new Exception("Bilibili room request rejected: code=" + code);
                JsonObject data = LpJson.child(root, "data");
                if (data == null || LpJson.child(data, "room_info") == null || LpJson.child(data, "anchor_info") == null) {
                    throw new Exception("Bilibili room metadata is incomplete");
                }
                return data;
            } catch (Exception e) {
                lastError = e;
                if (attempt == 0) Thread.sleep(180);
            }
        }
        throw new Exception("Bilibili room info failed after WBI refresh: " + lastError);
    }

    @Override
    public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
        String roomId = liveroom.roomId == null ? "" : liveroom.roomId;
        JsonObject roomInfo = getRoomInfo(roomId);
        String realRoomId = LpJson.str(LpJson.child(roomInfo, "room_info"), "room_id");
        BilibiliDanmakuArgs danmakuArgs;
        try {
            danmakuArgs = discoverDanmaku(Long.parseLong(realRoomId), 1);
        } catch (Exception e) {
            Map<String, String> headers = getHeader();
            danmakuArgs = fallbackDanmakuArgs(Long.parseLong(realRoomId), headers);
        }
        return buildRoom(roomInfo, roomId, danmakuArgs);
    }

    private BilibiliDanmakuArgs fallbackDanmakuArgs(long realRoomId, Map<String, String> headers) {
        List<String> urls = new ArrayList<>();
        urls.add("wss://broadcastlv.chat.bilibili.com/sub");
        Map<String, String> wsHeaders = new LinkedHashMap<>();
        wsHeaders.put("user-agent", UA);
        wsHeaders.put("origin", "https://live.bilibili.com");
        wsHeaders.put("referer", "https://live.bilibili.com/" + realRoomId);
        if (headers.get("cookie") != null && !headers.get("cookie").isEmpty()) wsHeaders.put("cookie", headers.get("cookie"));
        return new BilibiliDanmakuArgs(realRoomId, 0, "", urls, buvid3, headers.getOrDefault("cookie", ""), wsHeaders, () -> discoverDanmaku(realRoomId, 4));
    }

    private BilibiliDanmakuArgs discoverDanmaku(long realRoomId, int maxAttempts) throws Exception {
        String baseUrl = "https://api.live.bilibili.com/xlive/web-room/v1/index/getDanmuInfo";
        Map<String, String> headers = getHeader();
        JsonObject data = null;
        Exception lastError = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                Map<String, String> signed = getWbiSign(baseUrl + "?id=" + realRoomId + "&type=0", attempt == 1 || attempt == 3);
                JsonElement response = LpHttp.getJson(signedUrl(baseUrl, signed), headers);
                JsonObject root = LpJson.obj(response);
                JsonObject candidate = LpJson.child(root, "data");
                if (LpJson.intVal(root, "code", -1) == 0 && candidate != null && !LpJson.str(candidate, "token").isEmpty()) {
                    data = candidate;
                    break;
                }
                lastError = new Exception("getDanmuInfo code=" + LpJson.str(root, "code"));
            } catch (Exception e) {
                lastError = e;
            }
            if (attempt + 1 < maxAttempts) Thread.sleep(180L * (attempt + 1));
        }
        if (data == null) throw new Exception("Bilibili danmaku discovery failed: " + lastError);
        List<String> serverUrls = new ArrayList<>();
        serverUrls.add("wss://broadcastlv.chat.bilibili.com/sub");
        JsonArray hostList = LpJson.childArr(data, "host_list");
        if (hostList != null) {
            for (JsonElement itemEl : hostList) {
                JsonObject item = LpJson.obj(itemEl);
                if (item == null) continue;
                String host = LpJson.str(item, "host").trim();
                if (host.isEmpty()) continue;
                int port = LpJson.intVal(item, "wss_port", 443);
                String endpoint = "wss://" + host + (port == 443 ? "" : ":" + port) + "/sub";
                if (!serverUrls.contains(endpoint)) serverUrls.add(endpoint);
            }
        }
        Map<String, String> wsHeaders = new LinkedHashMap<>();
        wsHeaders.put("user-agent", UA);
        wsHeaders.put("origin", "https://live.bilibili.com");
        wsHeaders.put("referer", "https://live.bilibili.com/" + realRoomId);
        if (headers.get("cookie") != null && !headers.get("cookie").isEmpty()) wsHeaders.put("cookie", headers.get("cookie"));
        return new BilibiliDanmakuArgs(realRoomId, 0, LpJson.str(data, "token"), serverUrls, buvid3, headers.getOrDefault("cookie", ""), wsHeaders, () -> discoverDanmaku(realRoomId, 4));
    }

    private LpRoom buildRoom(JsonObject roomInfo, String roomId, Object danmakuData) {
        JsonObject info = LpJson.child(roomInfo, "room_info");
        JsonObject anchor = LpJson.child(LpJson.child(roomInfo, "anchor_info"), "base_info");
        LpStatus state = statusOf(LpJson.get(info, "live_status"));
        LpRoom room = new LpRoom(roomId, ID);
        room.title = LpJson.str(info, "title");
        room.cover = LpJson.str(info, "cover");
        room.nick = LpJson.str(anchor, "uname");
        room.avatar = LpJson.str(anchor, "face") + "@100w.jpg";
        room.watching = LpJson.str(info, "online");
        room.popularity = room.watching;
        room.area = LpJson.str(info, "area_name");
        room.status = state == LpStatus.LIVE;
        room.liveStatus = state;
        room.link = "https://live.bilibili.com/" + roomId;
        room.introduction = LpJson.str(info, "description");
        room.danmakuData = danmakuData;
        return room;
    }

    // ------------------------------------------------------------------ playback

    private JsonElement requestPlayInfo(String roomId, Object qualityData) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("room_id", roomId);
        params.put("protocol", "0,1");
        params.put("format", "0,1,2");
        params.put("codec", "0");
        params.put("qn", qualityData == null ? "0" : qualityData.toString());
        params.put("platform", "web");
        params.put("ptype", "8");
        params.put("dolby", "5");
        params.put("panorama", "1");
        params.put("mask", "0");
        params.put("no_playurl", "0");
        return LpHttp.getJson(LpHttp.buildUrl("https://api.live.bilibili.com/xlive/web-room/v2/index/getRoomPlayInfo", params), getHeader());
    }

    private static boolean isCarouselResponse(JsonElement response) {
        JsonObject root = LpJson.obj(response);
        if (root == null || LpJson.intVal(root, "code", -1) != 0) return false;
        JsonObject data = LpJson.child(root, "data");
        if (data == null || LpJson.get(data, "playurl_info") != null) return false;
        return statusOf(LpJson.get(data, "live_status")) == LpStatus.CAROUSEL;
    }

    private static JsonObject playUrlPayload(JsonElement response) throws Exception {
        JsonObject root = LpJson.obj(response);
        if (root == null) throw new Exception("Bilibili play response is not an object");
        if (LpJson.intVal(root, "code", -1) != 0) {
            throw new Exception("Bilibili play API code=" + LpJson.str(root, "code") + ": " + LpJson.str(root, "message"));
        }
        JsonObject playUrl = LpJson.child(LpJson.child(LpJson.child(root, "data"), "playurl_info"), "playurl");
        if (playUrl == null) throw new Exception("Bilibili playurl payload is missing");
        return playUrl;
    }

    private static class CodecPayload {
        JsonObject codec;
        String format;
        String protocol;
    }

    private static List<CodecPayload> codecPayloads(JsonObject playUrl) {
        List<CodecPayload> out = new ArrayList<>();
        JsonArray streams = LpJson.childArr(playUrl, "stream");
        if (streams == null) return out;
        for (JsonElement rawStream : streams) {
            JsonObject stream = LpJson.obj(rawStream);
            if (stream == null) continue;
            String protocol = LpJson.str(stream, "protocol_name");
            JsonArray formats = LpJson.childArr(stream, "format");
            if (formats == null) continue;
            for (JsonElement rawFormat : formats) {
                JsonObject format = LpJson.obj(rawFormat);
                if (format == null) continue;
                String formatName = LpJson.str(format, "format_name");
                JsonArray codecs = LpJson.childArr(format, "codec");
                if (codecs == null) continue;
                for (JsonElement rawCodec : codecs) {
                    JsonObject codec = LpJson.obj(rawCodec);
                    if (codec == null) continue;
                    CodecPayload payload = new CodecPayload();
                    payload.codec = codec;
                    payload.format = formatName;
                    payload.protocol = protocol;
                    out.add(payload);
                }
            }
        }
        return out;
    }

    @Override
    public List<LpQuality> getPlayQualities(LpRoom liveroom) throws Exception {
        JsonElement result = requestPlayInfo(liveroom.roomId, 0);
        List<LpQuality> qualities = new ArrayList<>();
        if (isCarouselResponse(result)) {
            qualities.add(new LpQuality("轮播", CAROUSEL_QUALITY_ID, 0, CAROUSEL_QUALITY_ID));
            return qualities;
        }
        JsonObject playUrl = playUrlPayload(result);
        Map<Integer, String> descriptions = new HashMap<>();
        JsonArray qnDesc = LpJson.childArr(playUrl, "g_qn_desc");
        if (qnDesc != null) {
            for (JsonElement raw : qnDesc) {
                JsonObject item = LpJson.obj(raw);
                if (item == null) continue;
                int qn = LpJson.intVal(item, "qn", 0);
                if (qn <= 0) continue;
                String desc = LpJson.str(item, "desc").trim();
                descriptions.put(qn, desc.isEmpty() ? "未知清晰度" : desc);
            }
        }
        List<Integer> accepted = new ArrayList<>();
        for (CodecPayload payload : codecPayloads(playUrl)) {
            JsonArray acceptQn = LpJson.childArr(payload.codec, "accept_qn");
            if (acceptQn != null) {
                for (JsonElement rawQn : acceptQn) {
                    int qn = LpJson.intVal(rawQn, 0);
                    if (qn > 0 && !accepted.contains(qn)) accepted.add(qn);
                }
            }
            int current = LpJson.intVal(payload.codec, "current_qn", 0);
            if (current > 0 && !accepted.contains(current)) accepted.add(current);
        }
        accepted.sort(Comparator.reverseOrder());
        for (int qn : accepted) {
            qualities.add(new LpQuality(LpQualityLabel.normalize(ID, descriptions.getOrDefault(qn, ""), qn), qn, qn, qn));
        }
        return qualities;
    }

    @Override
    public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) throws Exception {
        JsonElement result = requestPlayInfo(liveroom.roomId, quality.data);
        if (isCarouselResponse(result)) return resolveCarouselVideo(liveroom);
        JsonObject playUrl = playUrlPayload(result);
        Integer requestedQn = quality.data == null ? null : parseIntOrNull(quality.data.toString());
        List<Candidate> candidates = new ArrayList<>();
        for (CodecPayload payload : codecPayloads(playUrl)) {
            int currentQn = LpJson.intVal(payload.codec, "current_qn", 0);
            String baseUrl = LpJson.str(payload.codec, "base_url");
            if (currentQn <= 0 || baseUrl.isEmpty()) continue;
            JsonArray urlInfo = LpJson.childArr(payload.codec, "url_info");
            if (urlInfo == null) continue;
            for (JsonElement rawUrl : urlInfo) {
                JsonObject info = LpJson.obj(rawUrl);
                if (info == null) continue;
                String url = (LpJson.str(info, "host") + baseUrl + LpJson.str(info, "extra")).trim();
                if (!url.startsWith("http")) continue;
                candidates.add(new Candidate(url, currentQn, payload.protocol, payload.format, LpJson.str(payload.codec, "codec_name")));
            }
        }
        candidates.sort((a, b) -> {
            int requestedOrder = Integer.compare(b.currentQn == (requestedQn == null ? -1 : requestedQn) ? 1 : 0, a.currentQn == (requestedQn == null ? -1 : requestedQn) ? 1 : 0);
            if (requestedOrder != 0) return requestedOrder;
            int protocolOrder = Integer.compare(protocolRank(a.protocol), protocolRank(b.protocol));
            if (protocolOrder != 0) return protocolOrder;
            int formatOrder = Integer.compare(formatRank(a.format), formatRank(b.format));
            if (formatOrder != 0) return formatOrder;
            int codecOrder = Integer.compare(codecRank(a.codec), codecRank(b.codec));
            if (codecOrder != 0) return codecOrder;
            int cdnOrder = Integer.compare(a.url.contains("mcdn") ? 1 : 0, b.url.contains("mcdn") ? 1 : 0);
            if (cdnOrder != 0) return cdnOrder;
            return a.url.compareTo(b.url);
        });
        if (candidates.isEmpty()) return new LpPlayResolution(new ArrayList<>(), quality.data);
        int appliedQn = candidates.get(0).currentQn;
        List<String> urls = new ArrayList<>();
        for (Candidate candidate : candidates) {
            if (candidate.currentQn != appliedQn || urls.contains(candidate.url)) continue;
            urls.add(candidate.url);
        }
        return new LpPlayResolution(urls, appliedQn);
    }

    private static class Candidate {
        final String url;
        final int currentQn;
        final String protocol;
        final String format;
        final String codec;

        Candidate(String url, int currentQn, String protocol, String format, String codec) {
            this.url = url;
            this.currentQn = currentQn;
            this.protocol = protocol;
            this.format = format;
            this.codec = codec;
        }
    }

    private static int protocolRank(String value) {
        return "http_stream".equals(value) ? 0 : 1;
    }

    private static int formatRank(String value) {
        switch (value) {
            case "flv": return 0;
            case "ts": return 1;
            case "fmp4": return 2;
            default: return 3;
        }
    }

    private static int codecRank(String value) {
        return "avc".equals(value) ? 0 : 1;
    }

    private static Integer parseIntOrNull(String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    private LpPlayResolution resolveCarouselVideo(LpRoom liveroom) throws Exception {
        Map<String, String> header = getHeader();
        Map<String, String> roundParams = new LinkedHashMap<>();
        roundParams.put("room_id", liveroom.roomId);
        JsonElement round = LpHttp.getJson(LpHttp.buildUrl("https://api.live.bilibili.com/live/getRoundPlayVideo", roundParams), header);
        JsonObject roundRoot = LpJson.obj(round);
        if (roundRoot == null || LpJson.intVal(roundRoot, "code", -1) != 0) {
            throw new Exception("Bilibili getRoundPlayVideo code=" + LpJson.str(roundRoot, "code") + ": " + LpJson.str(roundRoot, "message"));
        }
        JsonObject data = LpJson.child(roundRoot, "data");
        String bvid = LpJson.str(data, "bvid").trim();
        int cid = LpJson.intVal(data, "cid", 0);
        if (!bvid.matches("^BV[0-9A-Za-z]{10}$") || cid <= 0) throw new Exception("Bilibili getRoundPlayVideo: 没有正在轮播的视频");
        Map<String, String> playParams = new LinkedHashMap<>();
        playParams.put("bvid", bvid);
        playParams.put("cid", String.valueOf(cid));
        playParams.put("qn", "80");
        playParams.put("fnval", "0");
        playParams.put("fnver", "0");
        playParams.put("fourk", "1");
        playParams.put("platform", "html5");
        playParams.put("high_quality", "1");
        JsonElement play = LpHttp.getJson(LpHttp.buildUrl("https://api.bilibili.com/x/player/playurl", playParams), header);
        JsonObject playRoot = LpJson.obj(play);
        if (playRoot == null || LpJson.intVal(playRoot, "code", -1) != 0) {
            throw new Exception("Bilibili x/player/playurl code=" + LpJson.str(playRoot, "code") + ": " + LpJson.str(playRoot, "message"));
        }
        List<String> urls = new ArrayList<>();
        JsonArray durl = LpJson.childArr(LpJson.child(playRoot, "data"), "durl");
        if (durl != null) {
            for (JsonElement partEl : durl) {
                JsonObject part = LpJson.obj(partEl);
                if (part == null) continue;
                String main = LpJson.str(part, "url").trim();
                if (main.startsWith("http") && !urls.contains(main)) urls.add(main);
                JsonArray backups = LpJson.childArr(part, "backup_url");
                if (backups != null) {
                    for (JsonElement backup : backups) {
                        String url = LpJson.str(backup).trim();
                        if (url.startsWith("http") && !urls.contains(url)) urls.add(url);
                    }
                }
            }
        }
        if (urls.isEmpty()) throw new Exception("Bilibili 轮播视频没有可播放地址");
        // pure_live also returns a start offset (play_time); PlaybackActivity's
        // startPlayer has no position variant on this path, so the offset is
        // dropped — see the step-2 report.
        return new LpPlayResolution(urls, CAROUSEL_QUALITY_ID);
    }

    // ------------------------------------------------------------------ search

    @Override
    public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
        int effectivePageSize = Math.max(1, Math.min(pageSize, 50));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("order", "");
        params.put("keyword", keyword);
        params.put("category_id", "");
        params.put("__refresh__", "");
        params.put("_extra", "");
        params.put("highlight", "0");
        params.put("single_column", "0");
        params.put("page", String.valueOf(page));
        params.put("page_size", String.valueOf(effectivePageSize));
        String url = LpHttp.buildUrl("https://api.bilibili.com/x/web-interface/search/type?context=&search_type=live&cover_type=user_cover", params);
        JsonElement result = LpHttp.getJson(url, getHeader());
        List<LpRoom> items = new ArrayList<>();
        JsonArray queryList = LpJson.childArr(LpJson.child(LpJson.child(LpJson.obj(result), "data"), "result"), "live_room");
        if (queryList == null) return items;
        for (JsonElement itemEl : queryList) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "roomid"), ID);
            room.title = LpJson.str(item, "title").replaceAll("<.*?em.*?>", "");
            room.cover = "https:" + LpJson.str(item, "cover") + "@400w.jpg";
            room.nick = LpJson.str(item, "uname");
            room.watching = LpJson.str(item, "online");
            room.popularity = room.watching;
            room.followers = LpJson.str(item, "attentions");
            room.liveStatus = statusOf(LpJson.get(item, "live_status"));
            room.area = LpJson.str(item, "cate_name");
            room.status = LpJson.intVal(item, "live_status", 0) == 1;
            room.avatar = "https:" + LpJson.str(item, "uface") + "@400w.jpg";
            items.add(room);
        }
        return items;
    }

    @Override
    public LpDanmaku createDanmaku() {
        return new BilibiliDanmaku();
    }
}
