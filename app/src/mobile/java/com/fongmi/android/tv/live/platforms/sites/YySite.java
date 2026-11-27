package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpArea;
import com.fongmi.android.tv.live.platforms.LpCategory;
import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.fongmi.android.tv.live.platforms.LpPlayResolution;
import com.fongmi.android.tv.live.platforms.LpQuality;
import com.fongmi.android.tv.live.platforms.LpQualityLabel;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpSite;
import com.fongmi.android.tv.live.platforms.LpStatus;
import com.fongmi.android.tv.live.platforms.danmaku.YyDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's YySite (yy_site.dart), guest mode.
 * Faithful quirk kept from the Dart code: the stream-manager request sends
 * the SUB channel id as both cid and sid (see getLiveStreamObj).
 */
public class YySite implements LpSite {

    public static final String ID = "yy";
    private static final String STREAM_SDK_VERSION = "5.23.0-beta.2";
    private static final String MOBILE_HLS_PREFIX = "mobile-hls:";
    private static final String[] MOBILE_HLS_RATES = {"1200", "4000"};
    private static final Pattern PAGE_INFO_PATTERN = Pattern.compile("pageInfo\\s*=\\s*(\\{[\\s\\S]*?\\})\\s*;", Pattern.MULTILINE);
    private static final Pattern MODULE_ID_PATTERN = Pattern.compile("moduleId\\s*:\\s*['\"]?(-?\\d+)");
    private static final Pattern BIZ_PATTERN = Pattern.compile("biz\\s*:\\s*['\"]([^'\"]+)");
    private static final Pattern SUB_BIZ_PATTERN = Pattern.compile("subBiz\\s*:\\s*['\"]([^'\"]+)");
    private static final Map<String, String> PRESET_BIZ_AREA_NAMES = new LinkedHashMap<>();

    static {
        PRESET_BIZ_AREA_NAMES.put("sing", "音乐");
        PRESET_BIZ_AREA_NAMES.put("talk", "脱口秀");
        PRESET_BIZ_AREA_NAMES.put("dance", "舞蹈");
        PRESET_BIZ_AREA_NAMES.put("red", "户外");
        PRESET_BIZ_AREA_NAMES.put("pretty", "颜值");
        PRESET_BIZ_AREA_NAMES.put("mc", "喊麦");
        PRESET_BIZ_AREA_NAMES.put("sport", "体育");
        PRESET_BIZ_AREA_NAMES.put("car", "二次元");
        PRESET_BIZ_AREA_NAMES.put("game", "王者荣耀");
        PRESET_BIZ_AREA_NAMES.put("zonghe", "综合");
    }

    private final Map<String, String> bizAreaNameMap = new HashMap<>();

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "YY直播";
    }

    static Map<String, String> getHeaders() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Accept", "*/*");
        headers.put("Origin", "https://www.yy.com");
        headers.put("Referer", "https://www.yy.com/");
        headers.put("Sec-Fetch-Dest", "empty");
        headers.put("Sec-Fetch-Mode", "cors");
        headers.put("Sec-Fetch-Site", "same-site");
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36");
        return headers;
    }

    static String validImgUrl(String url) {
        String value = url == null ? "" : url;
        if (value.startsWith("//")) return "https:" + value;
        if (value.startsWith("http://")) return "https://" + value.substring(7);
        return value;
    }

    private static String titleOf(String desc) {
        String title = desc == null ? "" : desc;
        if (title.endsWith("正在直播")) title = title.substring(0, title.length() - "正在直播".length());
        return title;
    }

    private String areaNameForBiz(String biz) {
        String mapped = bizAreaNameMap.get(biz);
        if (mapped != null) return mapped;
        String preset = PRESET_BIZ_AREA_NAMES.get(biz);
        return preset != null ? preset : biz;
    }

    // ------------------------------------------------------------------ categories

    @Override
    public List<LpCategory> getCategories() throws Exception {
        JsonElement result = LpHttp.getJson("https://www.yy.com/yyweb/module/data/header", getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        JsonArray tabs = LpJson.childArr(root, "categoryTabs");
        List<LpCategory> categories = new ArrayList<>();
        if (tabs == null) return categories;
        for (JsonElement itemEl : tabs) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpCategory category = new LpCategory(LpJson.str(item, "id"), LpJson.str(item, "title"));
            category.children.addAll(getAllSubCategories(category, 1, 120));
            categories.add(category);
        }
        return categories;
    }

    private List<LpArea> getAllSubCategories(LpCategory category, int page, int pageSize) {
        List<LpArea> all = new ArrayList<>();
        try {
            List<LpArea> subs = getSubCategories(category);
            all.addAll(subs);
            if (subs.size() >= pageSize) {
                all.addAll(getAllSubCategories(category, page + 1, pageSize));
            }
        } catch (Exception ignored) {
        }
        return all;
    }

    private List<LpArea> getSubCategories(LpCategory category) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("parentId", category.id);
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.yy.com/c/yycom/category/getCategory.action", params), getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        JsonArray data = LpJson.childArr(root, "data");
        List<LpArea> subs = new ArrayList<>();
        if (data == null) return subs;
        for (JsonElement itemEl : data) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpArea sub = new LpArea(
                    LpJson.str(item, "id"),
                    LpJson.str(item, "title"),
                    category.id,
                    LpJson.str(item, "cover"),
                    ID,
                    category.name);
            String url = validImgUrl(LpJson.str(item, "url").trim());
            if (!url.isEmpty()) {
                try {
                    String pageText = LpHttp.getText(url, getHeaders());
                    JsonObject pageInfo = parseCategoryPageInfo(pageText);
                    if (pageInfo != null) {
                        sub.shortName = pageInfo.toString();
                        String biz = LpJson.str(pageInfo, "biz");
                        if (!biz.isEmpty()) bizAreaNameMap.putIfAbsent(biz, sub.areaName);
                    }
                } catch (Exception ignored) {
                }
            }
            subs.add(sub);
        }
        return subs;
    }

    /** Port of parseCategoryPageInfo. Returns {moduleId:number, biz, subBiz} or null. */
    static JsonObject parseCategoryPageInfo(String html) {
        Matcher matcher = PAGE_INFO_PATTERN.matcher(html);
        if (!matcher.find()) return null;
        String source = matcher.group(1);
        Matcher moduleMatcher = MODULE_ID_PATTERN.matcher(source);
        if (!moduleMatcher.find()) return null;
        long moduleId;
        try {
            moduleId = Long.parseLong(moduleMatcher.group(1));
        } catch (Exception e) {
            return null;
        }
        Matcher bizMatcher = BIZ_PATTERN.matcher(source);
        String biz = bizMatcher.find() ? bizMatcher.group(1).trim() : "";
        Matcher subBizMatcher = SUB_BIZ_PATTERN.matcher(source);
        String subBiz = subBizMatcher.find() ? subBizMatcher.group(1).trim() : "";
        if (biz.isEmpty() || subBiz.isEmpty()) return null;
        JsonObject pageInfo = new JsonObject();
        pageInfo.addProperty("moduleId", moduleId);
        pageInfo.addProperty("biz", biz);
        pageInfo.addProperty("subBiz", subBiz);
        return pageInfo;
    }

    // ------------------------------------------------------------------ rooms

    @Override
    public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", String.valueOf(page));
        query.put("pageSize", String.valueOf(pageSize));
        JsonObject shortName = LpJson.obj(LpJson.parseSafe(category.shortName == null ? "{}" : category.shortName));
        if (shortName != null) {
            for (Map.Entry<String, JsonElement> entry : shortName.entrySet()) {
                query.put(entry.getKey(), LpJson.str(entry.getValue()));
            }
        }
        return fetchPageRooms(query, category.areaName);
    }

    @Override
    public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
        Map<String, String> query = new LinkedHashMap<>();
        query.put("page", String.valueOf(page));
        query.put("pageSize", String.valueOf(pageSize));
        query.put("biz", "other");
        query.put("subBiz", "idx");
        query.put("moduleId", "-1");
        return fetchRecommendRooms(query);
    }

    private List<LpRoom> fetchPageRooms(Map<String, String> query, String areaName) throws Exception {
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.yy.com/more/page.action", query), getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        JsonArray data = LpJson.childArr(LpJson.child(root, "data"), "data");
        List<LpRoom> items = new ArrayList<>();
        if (data == null) return items;
        for (JsonElement itemEl : data) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "sid"), ID);
            room.title = titleOf(LpJson.str(item, "desc"));
            room.cover = validImgUrl(LpJson.str(item, "thumb2"));
            room.nick = LpJson.str(item, "name");
            room.userId = LpJson.str(item, "uid");
            room.watching = LpJson.str(item, "users");
            room.popularity = room.watching;
            room.avatar = validImgUrl(LpJson.str(item, "avatar"));
            room.area = areaName;
            room.liveStatus = LpStatus.LIVE;
            room.status = true;
            items.add(room);
        }
        return items;
    }

    private List<LpRoom> fetchRecommendRooms(Map<String, String> query) throws Exception {
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.yy.com/more/page.action", query), getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        JsonArray data = LpJson.childArr(LpJson.child(root, "data"), "data");
        List<LpRoom> items = new ArrayList<>();
        if (data == null) return items;
        for (JsonElement itemEl : data) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "sid"), ID);
            room.title = titleOf(LpJson.str(item, "desc"));
            room.cover = validImgUrl(LpJson.str(item, "thumb2"));
            room.nick = LpJson.str(item, "name");
            room.userId = LpJson.str(item, "uid");
            room.watching = LpJson.str(item, "users");
            room.popularity = room.watching;
            room.avatar = validImgUrl(LpJson.str(item, "avatar"));
            room.area = areaNameForBiz(LpJson.str(item, "biz"));
            room.liveStatus = LpStatus.LIVE;
            room.status = true;
            items.add(room);
        }
        return items;
    }

    // ------------------------------------------------------------------ detail

    @Override
    public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
        String roomId = liveroom.roomId == null ? "" : liveroom.roomId;
        Map<String, String> params = new LinkedHashMap<>();
        JsonElement result = LpHttp.getJson("https://www.yy.com/api/liveInfoDetail/" + roomId + "/" + roomId + "/0", getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        if (root == null || LpJson.intVal(root, "resultCode", -1) != 0) {
            throw new Exception("YY room detail response is invalid");
        }
        JsonObject item = LpJson.child(root, "data");
        if (item == null) {
            LpRoom offline = new LpRoom(roomId, ID);
            offline.status = false;
            offline.liveStatus = LpStatus.OFFLINE;
            return offline;
        }
        Integer sidInt = asInt(LpJson.get(item, "sid"));
        long topSid = sidInt != null ? sidInt : parseLongOr(roomId, 0);
        Integer ssidInt = asInt(LpJson.get(item, "ssid"));
        long subSid = ssidInt != null ? ssidInt : topSid;
        LpRoom room = new LpRoom(LpJson.str(item, "sid").isEmpty() ? roomId : LpJson.str(item, "sid"), ID);
        room.title = titleOf(LpJson.str(item, "desc"));
        room.cover = validImgUrl(LpJson.str(item, "thumb2"));
        room.nick = LpJson.str(item, "name");
        room.userId = LpJson.str(item, "uid");
        room.watching = LpJson.str(item, "users");
        room.popularity = room.watching;
        room.avatar = validImgUrl(LpJson.str(item, "avatar"));
        room.area = areaNameForBiz(LpJson.str(item, "biz"));
        room.liveStatus = LpStatus.LIVE;
        room.status = true;
        room.danmakuData = new YyDanmakuArgs(topSid, subSid);
        room.link = "https://www.yy.com/" + roomId;
        return room;
    }

    private static Integer asInt(JsonElement value) {
        if (value == null || value.isJsonNull()) return null;
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()) return value.getAsNumber().intValue();
        try {
            return Integer.parseInt(LpJson.str(value).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static long parseLongOr(String text, long fallback) {
        try {
            return Long.parseLong(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ streams

    private String[] channelIds(LpRoom liveroom) {
        if (liveroom.danmakuData instanceof YyDanmakuArgs) {
            YyDanmakuArgs danmakuArgs = (YyDanmakuArgs) liveroom.danmakuData;
            if (danmakuArgs.topSid > 0) {
                return new String[]{String.valueOf(danmakuArgs.topSid), String.valueOf(danmakuArgs.subSid)};
            }
        }
        String roomId = liveroom.roomId == null ? "" : liveroom.roomId.trim();
        return new String[]{roomId, roomId};
    }

    JsonObject getLiveStreamObj(LpRoom liveroom, String qn) throws Exception {
        long sequence = System.currentTimeMillis();
        String[] channel = channelIds(liveroom);
        // Faithful to the Dart code: both cid and sid are set to channel.sid.
        String cid = channel[1];
        String sid = channel[1];
        JsonObject head = new JsonObject();
        head.addProperty("seq", sequence);
        head.addProperty("appidstr", "0");
        head.addProperty("bidstr", "121");
        head.addProperty("cidstr", cid);
        head.addProperty("sidstr", sid);
        head.addProperty("uid64", 0);
        head.addProperty("client_type", 108);
        head.addProperty("client_ver", STREAM_SDK_VERSION);
        head.addProperty("stream_sys_ver", 1);
        head.addProperty("app", "yylive_web");
        head.addProperty("playersdk_ver", STREAM_SDK_VERSION);
        head.addProperty("thundersdk_ver", "0");
        head.addProperty("streamsdk_ver", STREAM_SDK_VERSION);
        JsonObject clientAttribute = new JsonObject();
        clientAttribute.addProperty("client", "web");
        clientAttribute.addProperty("model", "web0");
        clientAttribute.addProperty("cpu", "");
        clientAttribute.addProperty("graphics_card", "");
        clientAttribute.addProperty("os", "chrome");
        clientAttribute.addProperty("osversion", "128.0.0.0");
        clientAttribute.addProperty("vsdk_version", "");
        clientAttribute.addProperty("app_identify", "");
        clientAttribute.addProperty("app_version", "");
        clientAttribute.addProperty("business", "");
        clientAttribute.addProperty("width", "1366");
        clientAttribute.addProperty("height", "768");
        clientAttribute.addProperty("scale", "");
        clientAttribute.addProperty("client_type", 8);
        clientAttribute.addProperty("h265", 0);
        JsonObject avpParameter = new JsonObject();
        avpParameter.addProperty("version", 1);
        avpParameter.addProperty("client_type", 8);
        avpParameter.addProperty("service_type", 0);
        avpParameter.addProperty("imsi", 0);
        avpParameter.addProperty("send_time", sequence / 1000);
        avpParameter.addProperty("line_seq", -1);
        avpParameter.addProperty("gear", Integer.parseInt(qn));
        avpParameter.addProperty("ssl", 1);
        avpParameter.addProperty("stream_format", 0);
        JsonObject body = new JsonObject();
        body.add("head", head);
        body.add("client_attribute", clientAttribute);
        body.add("avp_parameter", avpParameter);

        Map<String, String> query = new LinkedHashMap<>();
        query.put("uid", "0");
        query.put("cid", cid);
        query.put("sid", sid);
        query.put("appid", "0");
        query.put("sequence", String.valueOf(sequence));
        query.put("encode", "json");
        Map<String, String> headers = getHeaders();
        headers.put("Content-Type", "text/plain;charset=UTF-8");
        headers.put("Referer", "https://www.yy.com/" + channel[0] + "/" + channel[1]);
        JsonElement result = LpHttp.postJson(
                LpHttp.buildUrl("https://stream-manager.yy.com/v3/channel/streams", query),
                headers, body.toString(), "text/plain;charset=UTF-8");
        JsonObject decoded = LpJson.obj(LpJson.decodePossiblyString(result));
        if (decoded == null) throw new Exception("YY stream response is not an object");
        return decoded;
    }

    @Override
    public List<LpQuality> getPlayQualities(LpRoom liveroom) throws Exception {
        try {
            List<LpQuality> qualities = parsePlayQualities(getLiveStreamObj(liveroom, "1"));
            if (!qualities.isEmpty()) return qualities;
        } catch (Exception ignored) {
        }
        return getMobileHlsQualities(liveroom);
    }

    static List<LpQuality> parsePlayQualities(JsonObject payload) {
        List<LpQuality> qualities = new ArrayList<>();
        JsonArray streams = LpJson.childArr(LpJson.child(payload, "channel_stream_info"), "streams");
        if (streams == null) return qualities;
        List<String[]> records = new ArrayList<>(); // {name, gear, rate}
        java.util.Set<String> seenGears = new java.util.HashSet<>();
        for (JsonElement streamEl : streams) {
            JsonObject stream = LpJson.obj(streamEl);
            if (stream == null) continue;
            String jsonText = LpJson.str(stream, "json").trim();
            if (jsonText.isEmpty()) continue;
            JsonObject decoded = LpJson.obj(LpJson.parseSafe(jsonText));
            if (decoded == null) continue;
            JsonObject gearInfo = LpJson.child(decoded, "gear_info");
            if (gearInfo == null) continue;
            String recordName = LpJson.str(gearInfo, "name").trim();
            String gear = LpJson.str(gearInfo, "gear").trim();
            int rate = LpJson.intVal(decoded, "rate", 0);
            if (recordName.isEmpty() || gear.isEmpty() || !seenGears.add(gear)) continue;
            records.add(new String[]{recordName, gear, String.valueOf(rate)});
        }
        Map<String, Integer> nameCounts = new HashMap<>();
        for (String[] record : records) nameCounts.merge(record[0], 1, Integer::sum);
        for (String[] record : records) {
            int rate = Integer.parseInt(record[2]);
            String rawLabel = nameCounts.get(record[0]) == 1 ? record[0] : record[0] + " · " + record[1];
            qualities.add(new LpQuality(
                    LpQualityLabel.normalize(ID, rawLabel, record[1], rate > 0 ? (long) rate * 1000 : null),
                    record[1],
                    rate,
                    record[1]));
        }
        qualities.sort((a, b) -> Integer.compare(b.sort, a.sort));
        return qualities;
    }

    @Override
    public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) throws Exception {
        String qn = quality.data == null ? "" : quality.data.toString();
        List<String> urls = new ArrayList<>();
        if (qn.isEmpty()) return LpPlayResolution.of(urls);
        if (qn.startsWith(MOBILE_HLS_PREFIX)) {
            JsonObject payload = getMobileHlsStream(liveroom, qn.substring(MOBILE_HLS_PREFIX.length()));
            String url = payload == null ? "" : LpJson.str(payload, "hls").trim();
            if (!url.isEmpty()) urls.add(url);
            return LpPlayResolution.of(urls);
        }
        try {
            List<String> parsed = parsePlayUrls(getLiveStreamObj(liveroom, qn));
            if (!parsed.isEmpty()) return LpPlayResolution.of(parsed);
        } catch (Exception ignored) {
        }
        String fallbackRate = quality.sort >= 2000 ? MOBILE_HLS_RATES[MOBILE_HLS_RATES.length - 1] : MOBILE_HLS_RATES[0];
        JsonObject payload = getMobileHlsStream(liveroom, fallbackRate);
        String url = payload == null ? "" : LpJson.str(payload, "hls").trim();
        if (!url.isEmpty()) urls.add(url);
        return LpPlayResolution.of(urls);
    }

    static List<String> parsePlayUrls(JsonObject payload) {
        List<String> urls = new ArrayList<>();
        JsonObject streamLineAddr = LpJson.child(LpJson.child(payload, "avp_info_res"), "stream_line_addr");
        if (streamLineAddr == null) return urls;
        for (Map.Entry<String, JsonElement> entry : streamLineAddr.entrySet()) {
            JsonObject cdnInfo = LpJson.child(LpJson.obj(entry.getValue()), "cdn_info");
            if (cdnInfo == null) continue;
            String url = LpJson.str(cdnInfo, "url").trim();
            if (url.startsWith("//")) url = "https:" + url;
            if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
            if (!urls.contains(url)) urls.add(url);
        }
        return urls;
    }

    // ------------------------------------------------------------------ mobile HLS fallback

    static JsonObject parseMobileHlsPayload(String payload) {
        if (payload == null) return null;
        String source = payload.trim();
        int jsonStart = source.indexOf('{');
        int jsonEnd = source.lastIndexOf('}');
        if (jsonStart < 0 || jsonEnd < jsonStart) return null;
        JsonObject value = LpJson.obj(LpJson.parseSafe(source.substring(jsonStart, jsonEnd + 1)));
        if (value == null) return null;
        if (LpJson.intVal(value, "code", -1) != 0) return null;
        String url = LpJson.str(value, "hls").trim();
        if (!url.startsWith("http://") && !url.startsWith("https://")) return null;
        return value;
    }

    private JsonObject getMobileHlsStream(LpRoom liveroom, String rate) throws Exception {
        String[] channel = channelIds(liveroom);
        Map<String, String> params = new LinkedHashMap<>();
        params.put("source", "wapyy");
        params.put("callback", "");
        Map<String, String> headers = getHeaders();
        headers.put("Referer", "https://wap.yy.com/mobileweb/" + channel[0] + "/" + channel[1]);
        headers.put("User-Agent", "Mozilla/5.0 (iPhone; CPU iPhone OS 17_0 like Mac OS X) AppleWebKit/605.1.15 Version/17.0 Mobile/15E148 Safari/604.1");
        String text = LpHttp.getText(
                LpHttp.buildUrl("https://interface.yy.com/hls/new/get/" + channel[0] + "/" + channel[1] + "/" + rate, params),
                headers);
        return parseMobileHlsPayload(text);
    }

    private List<LpQuality> getMobileHlsQualities(LpRoom liveroom) {
        Map<String, LpQuality> byStream = new LinkedHashMap<>();
        for (String rate : MOBILE_HLS_RATES) {
            JsonObject payload;
            try {
                payload = getMobileHlsStream(liveroom, rate);
            } catch (Exception e) {
                continue;
            }
            if (payload == null) continue;
            int width = LpJson.intVal(payload, "width", 0);
            int height = LpJson.intVal(payload, "height", 0);
            int shortEdge = width > 0 && height > 0 ? Math.min(width, height) : 0;
            String streamKey = LpJson.str(payload, "video").trim();
            String identity = !streamKey.isEmpty() ? streamKey : width + "x" + height;
            int rateValue = parseIntOr(rate, 0);
            String tier = MOBILE_HLS_RATES[0].equals(rate) ? "流畅" : "高清";
            String label = tier + (shortEdge > 0 ? " · " + shortEdge + "p" : "");
            byStream.put(identity, new LpQuality(label, MOBILE_HLS_PREFIX + rate, rateValue, MOBILE_HLS_PREFIX + rate));
        }
        List<LpQuality> qualities = new ArrayList<>(byStream.values());
        qualities.sort((a, b) -> Integer.compare(b.sort, a.sort));
        return qualities;
    }

    private static int parseIntOr(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    // ------------------------------------------------------------------ search

    @Override
    public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("q", keyword);
        params.put("t", "120");
        params.put("n", String.valueOf(page));
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.yy.com/apiSearch/doSearch.json", params), getHeaders());
        JsonObject root = LpJson.obj(LpJson.decodePossiblyString(result));
        JsonObject response = LpJson.child(LpJson.child(LpJson.child(root, "data"), "searchResult"), "response");
        JsonArray docs = LpJson.childArr(LpJson.child(response, "120"), "docs");
        List<LpRoom> items = new ArrayList<>();
        if (docs == null) return items;
        for (JsonElement itemEl : docs) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            boolean live = isLiveValue(LpJson.get(item, "liveOn"));
            LpRoom room = new LpRoom(LpJson.str(item, "sid"), ID);
            room.title = titleOf(LpJson.str(item, "channelName"));
            room.cover = validImgUrl(LpJson.str(item, "posterurl"));
            room.nick = LpJson.str(item, "name");
            room.userId = LpJson.str(item, "uid");
            room.watching = LpJson.str(item, "users");
            room.popularity = room.watching;
            room.avatar = validImgUrl(LpJson.str(item, "headurl"));
            room.area = areaNameForBiz(LpJson.str(item, "biz"));
            room.liveStatus = live ? LpStatus.LIVE : LpStatus.OFFLINE;
            room.status = live;
            room.link = "https://www.yy.com/" + room.roomId;
            items.add(room);
        }
        return items;
    }

    static boolean isLiveValue(JsonElement value) {
        if (value == null || value.isJsonNull()) return false;
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean()) return value.getAsBoolean();
        String normalized = LpJson.str(value).trim().toLowerCase();
        return "1".equals(normalized) || "true".equals(normalized) || "live".equals(normalized);
    }

    @Override
    public LpDanmaku createDanmaku() {
        return new YyDanmaku();
    }
}
