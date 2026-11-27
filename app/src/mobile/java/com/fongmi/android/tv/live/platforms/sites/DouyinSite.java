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
import com.fongmi.android.tv.live.platforms.danmaku.DouyinDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's DouyinSite (douyin_site.dart), anonymous/guest mode:
 * homepage-HTML categories, aBogus-signed partition rooms and room-enter
 * detail, reflow detail for long room ids, sdk_key-joined stream qualities.
 */
public class DouyinSite implements LpSite {

    public static final String ID = "douyin";

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "抖音直播";
    }

    private Map<String, String> requestHeaders() throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authority", "live.douyin.com");
        headers.put("Referer", "https://live.douyin.com");
        headers.put("User-Agent", DouyinUtils.USER_AGENT);
        try {
            String cookie = DouyinUtils.anonymousCookie();
            if (!cookie.isEmpty()) headers.put("cookie", cookie);
        } catch (Exception ignored) {
        }
        return headers;
    }

    // ------------------------------------------------------------------ categories

    static String extractCategoryDataJson(String source) {
        String startPattern = "{\\\"pathname\\\":\\\"/\\\",\\\"categoryData\\\":";
        int startIndex = source.indexOf(startPattern);
        if (startIndex < 0) return "";
        int openBraces = 0;
        boolean foundFirstBrace = false;
        for (int i = startIndex; i < source.length(); i++) {
            char c = source.charAt(i);
            if (c == '{') {
                openBraces++;
                foundFirstBrace = true;
            } else if (c == '}') {
                openBraces--;
            }
            if (foundFirstBrace && openBraces == 0) {
                String rawData = source.substring(startIndex, i + 1);
                return rawData.replace("\\\\\"", "\"").replace("\\\\", "\\");
            }
        }
        return "";
    }

    @Override
    public List<LpCategory> getCategories() throws Exception {
        String html = LpHttp.getText("https://live.douyin.com/?from_nav=1", requestHeaders());
        String extracted = extractCategoryDataJson(html);
        JsonObject renderData = LpJson.obj(LpJson.parseSafe(extracted));
        JsonArray data = LpJson.childArr(renderData, "categoryData");
        List<LpCategory> categories = new ArrayList<>();
        if (data == null) return categories;
        for (JsonElement itemEl : data) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            JsonObject partition = LpJson.child(item, "partition");
            String categoryId = LpJson.str(partition, "id_str") + "," + LpJson.str(partition, "type");
            String categoryName = LpJson.str(partition, "title");
            LpCategory category = new LpCategory(categoryId, categoryName);
            category.children.add(new LpArea(categoryId, categoryName, categoryId, "", ID, categoryName));
            JsonArray subs = LpJson.childArr(item, "sub_partition");
            if (subs != null) {
                for (JsonElement subEl : subs) {
                    JsonObject subPartition = LpJson.child(LpJson.obj(subEl), "partition");
                    String subId = LpJson.str(subPartition, "id_str") + "," + LpJson.str(subPartition, "type");
                    category.children.add(new LpArea(subId, LpJson.str(subPartition, "title"), categoryId, "", ID, categoryName));
                }
            }
            categories.add(category);
        }
        return categories;
    }

    // ------------------------------------------------------------------ rooms

    @Override
    public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
        String[] ids = category.areaId.split(",");
        String partitionId = ids.length > 0 ? ids[0] : "";
        String partitionType = ids.length > 1 ? ids[1] : "";
        Map<String, String> params = new LinkedHashMap<>();
        params.put("aid", "6383");
        params.put("app_name", "douyin_web");
        params.put("live_id", "1");
        params.put("device_platform", "web");
        params.put("language", "zh-CN");
        params.put("enter_from", "link_share");
        params.put("cookie_enabled", "true");
        params.put("screen_width", "1980");
        params.put("screen_height", "1080");
        params.put("browser_language", "zh-CN");
        params.put("browser_platform", "Win32");
        params.put("browser_name", "Edge");
        params.put("browser_version", "125.0.0.0");
        params.put("browser_online", "true");
        params.put("count", "15");
        params.put("offset", String.valueOf((page - 1) * 15));
        params.put("partition", partitionId);
        params.put("partition_type", partitionType);
        params.put("req_from", "2");
        String targetUrl = DouyinUtils.buildRequestUrl("https://live.douyin.com/webcast/web/partition/detail/room/v2/", params);
        JsonElement result = LpHttp.getJson(targetUrl, requestHeaders());
        JsonArray list = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "data");
        List<LpRoom> items = new ArrayList<>();
        if (list == null) return items;
        for (JsonElement itemEl : list) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            JsonObject room = LpJson.child(item, "room");
            if (room == null) continue;
            JsonObject owner = LpJson.child(room, "owner");
            LpRoom liveRoom = new LpRoom(LpJson.str(item, "web_rid"), ID);
            liveRoom.title = LpJson.str(room, "title");
            liveRoom.cover = firstUrl(LpJson.child(room, "cover"));
            liveRoom.nick = LpJson.str(owner, "nickname");
            liveRoom.avatar = firstUrl(LpJson.child(owner, "avatar_thumb"));
            liveRoom.area = LpJson.str(item, "tag_name");
            liveRoom.liveStatus = LpStatus.LIVE;
            liveRoom.status = true;
            String total = DouyinUtils.totalViewers(room);
            String online = DouyinUtils.onlineViewers(room);
            liveRoom.totalViewers = total;
            liveRoom.onlineViewers = online;
            liveRoom.watching = !total.isEmpty() ? total : online;
            items.add(liveRoom);
        }
        return items;
    }

    @Override
    public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("aid", "6383");
        params.put("app_name", "douyin_web");
        params.put("need_map", "1");
        params.put("is_draw", "1");
        params.put("inner_from_drawer", "0");
        params.put("enter_source", "web_homepage_hot_web_live_card");
        params.put("source_key", "web_homepage_hot_web_live_card");
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://live.douyin.com/webcast/feed/", params), requestHeaders());
        return parseRecommendRooms(result);
    }

    /** Port of parseRecommendRooms: handles both feed generations. */
    static List<LpRoom> parseRecommendRooms(JsonElement payload) throws Exception {
        JsonObject root = LpJson.obj(payload);
        if (root == null) throw new Exception("Douyin feed response is not an object");
        JsonElement statusEl = LpJson.get(root, "status_code");
        if (statusEl != null && !statusEl.isJsonNull()) {
            int statusCode = LpJson.intVal(statusEl, 0);
            if (statusCode != 0) throw new Exception("Douyin feed rejected request: code=" + statusCode);
        }
        JsonElement rawRooms = LpJson.get(root, "data");
        if (rawRooms != null && rawRooms.isJsonObject()) rawRooms = LpJson.get(rawRooms.getAsJsonObject(), "data");
        if (rawRooms == null || !rawRooms.isJsonArray()) throw new Exception("Douyin feed room list is missing");
        List<LpRoom> rooms = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (JsonElement rawItem : rawRooms.getAsJsonArray()) {
            JsonObject envelope = LpJson.obj(rawItem);
            if (envelope == null) continue;
            JsonObject embedded = decodeEmbeddedMap(LpJson.get(envelope, "data"));
            JsonObject nestedRoom = LpJson.child(envelope, "room");
            JsonObject room = null;
            for (JsonObject candidate : new JsonObject[]{embedded, nestedRoom, envelope}) {
                if (candidate != null && looksLikeRoom(candidate)) {
                    room = candidate;
                    break;
                }
            }
            if (room == null) continue;
            JsonObject owner = LpJson.child(room, "owner");
            if (owner == null) owner = LpJson.child(envelope, "owner");
            if (owner == null) owner = new JsonObject();
            String roomId = firstText(
                    LpJson.str(envelope, "web_rid"),
                    LpJson.str(owner, "web_rid"),
                    LpJson.str(room, "web_rid"),
                    LpJson.str(room, "id_str"),
                    LpJson.str(room, "id"));
            if (roomId.isEmpty() || !seen.add(roomId)) continue;
            LpRoom liveRoom = new LpRoom(roomId, ID);
            liveRoom.title = firstText(LpJson.str(room, "title"), LpJson.str(envelope, "title"), LpJson.str(owner, "nickname"));
            liveRoom.nick = firstText(LpJson.str(owner, "nickname"), LpJson.str(envelope, "nickname"));
            liveRoom.cover = firstImageUrl(LpJson.child(room, "cover"), LpJson.child(envelope, "cover"));
            liveRoom.avatar = firstImageUrl(
                    LpJson.child(owner, "avatar_thumb"),
                    LpJson.child(owner, "avatar_large"),
                    LpJson.child(envelope, "avatar_thumb"));
            liveRoom.area = feedArea(envelope, room);
            String total = DouyinUtils.totalViewers(room);
            String online = DouyinUtils.onlineViewers(room);
            liveRoom.totalViewers = total;
            liveRoom.onlineViewers = online;
            liveRoom.watching = !total.isEmpty() ? total : online;
            liveRoom.status = true;
            liveRoom.liveStatus = LpStatus.LIVE;
            liveRoom.link = "https://live.douyin.com/" + roomId;
            rooms.add(liveRoom);
        }
        return rooms;
    }

    private static JsonObject decodeEmbeddedMap(JsonElement value) {
        JsonObject direct = LpJson.obj(value);
        if (direct != null) return direct;
        if (value == null || !value.isJsonPrimitive() || !value.getAsJsonPrimitive().isString()) return null;
        String text = value.getAsString();
        if (!text.trim().startsWith("{")) return null;
        return LpJson.obj(LpJson.parseSafe(text));
    }

    private static boolean looksLikeRoom(JsonObject value) {
        return LpJson.child(value, "owner") != null
                || LpJson.get(value, "title") != null && !LpJson.get(value, "title").isJsonNull()
                || LpJson.get(value, "id_str") != null && !LpJson.get(value, "id_str").isJsonNull()
                || LpJson.child(value, "stream_url") != null;
    }

    private static String firstText(String... candidates) {
        for (String text : candidates) {
            if (text == null) continue;
            String value = text.trim();
            if (!value.isEmpty() && !"null".equals(value)) return value;
        }
        return "";
    }

    private static String firstImageUrl(JsonObject... candidates) {
        for (JsonObject image : candidates) {
            if (image == null) continue;
            JsonArray urlList = LpJson.childArr(image, "url_list");
            if (urlList != null) {
                for (JsonElement url : urlList) {
                    String text = LpJson.str(url).trim();
                    if (!text.isEmpty() && !"null".equals(text)) return text;
                }
            }
        }
        return "";
    }

    private static String feedArea(JsonObject envelope, JsonObject room) {
        String direct = firstText(LpJson.str(room, "tag_name"), LpJson.str(envelope, "tag_name"));
        if (!direct.isEmpty()) return direct;
        JsonArray[] sources = {LpJson.childArr(room, "partition_road_map"), LpJson.childArr(envelope, "tags")};
        for (JsonArray source : sources) {
            if (source == null) continue;
            for (JsonElement rawTag : source) {
                JsonObject tag = LpJson.obj(rawTag);
                if (tag == null) continue;
                String text = firstText(LpJson.str(tag, "title"), LpJson.str(tag, "name"), LpJson.str(tag, "tag_name"));
                if (!text.isEmpty()) return text;
            }
        }
        return "热门推荐";
    }

    private static String firstUrl(JsonObject imageObject) {
        JsonArray urlList = LpJson.childArr(imageObject, "url_list");
        if (urlList == null || urlList.size() == 0) return "";
        return LpJson.str(urlList.get(0));
    }

    // ------------------------------------------------------------------ detail

    @Override
    public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
        LpRoom fresh = resolveDetail(liveroom.roomId == null ? "" : liveroom.roomId);
        // Pad fields the endpoint left empty with the card's values (fillFromDetail).
        if (fresh.cover == null || fresh.cover.isEmpty()) fresh.cover = liveroom.cover;
        if (fresh.nick == null || fresh.nick.isEmpty()) fresh.nick = liveroom.nick;
        if (fresh.avatar == null || fresh.avatar.isEmpty()) fresh.avatar = liveroom.avatar;
        if (fresh.area == null || fresh.area.isEmpty()) fresh.area = liveroom.area;
        if (fresh.title == null || fresh.title.isEmpty()) fresh.title = liveroom.title;
        return fresh;
    }

    private LpRoom resolveDetail(String roomId) throws Exception {
        if (roomId.length() <= 16) return getRoomDetailByWebRid(roomId);
        return getRoomDetailByRoomId(roomId);
    }

    private LpRoom getRoomDetailByWebRid(String webRid) throws Exception {
        try {
            return getRoomDetailByWebRidApi(webRid);
        } catch (Exception ignored) {
        }
        return getRoomDetailByWebRidHtml(webRid);
    }

    private LpRoom getRoomDetailByWebRidApi(String webRid) throws Exception {
        JsonObject data = getRoomDataByApi(webRid);
        JsonArray dataArr = data != null && data.has("data") && data.get("data").isJsonArray() ? data.getAsJsonArray("data") : null;
        // NOTE: _getRoomDataByApi returns result["data"], which is an envelope
        // object whose "data" field is the room list; mirror the Dart indexing.
        JsonObject roomData = dataArr != null && dataArr.size() > 0 ? LpJson.obj(dataArr.get(0)) : null;
        if (roomData == null) throw new Exception("Douyin room enter response has no room");
        JsonObject userData = LpJson.child(data, "user");
        String roomId = LpJson.str(roomData, "id_str");
        JsonObject owner = LpJson.child(roomData, "owner");
        boolean live = isLive(roomData, data);
        LpRoom room = new LpRoom(webRid, ID);
        room.title = LpJson.str(roomData, "title");
        room.cover = live ? firstUrl(LpJson.child(roomData, "cover")) : "";
        room.nick = live ? LpJson.str(owner, "nickname") : LpJson.str(userData, "nickname");
        room.avatar = live ? firstUrl(LpJson.child(owner, "avatar_thumb")) : firstUrl(LpJson.child(userData, "avatar_thumb"));
        room.status = live;
        room.liveStatus = live ? LpStatus.LIVE : LpStatus.OFFLINE;
        room.link = "https://live.douyin.com/" + webRid;
        room.area = detailArea(roomData, LpJson.child(data, "partition_road_map"));
        room.introduction = LpJson.str(owner, "signature");
        String total = live ? DouyinUtils.totalViewers(roomData) : "";
        String online = live ? DouyinUtils.onlineViewers(roomData) : "";
        room.totalViewers = total;
        room.onlineViewers = online;
        room.watching = !total.isEmpty() ? total : online;
        Map<String, String> headers = requestHeaders();
        room.danmakuData = new DouyinDanmakuArgs(webRid, roomId, DouyinUtils.anonymousUserUniqueId(), headers.getOrDefault("cookie", ""));
        room.data = live ? streamUrlOrEmpty(roomData) : new JsonObject();
        return room;
    }

    private LpRoom getRoomDetailByWebRidHtml(String webRid) throws Exception {
        JsonObject state = getRoomDataByHtml(webRid);
        JsonObject roomInfoRoot = LpJson.child(LpJson.child(state, "roomStore"), "roomInfo");
        JsonObject roomInfo = LpJson.child(roomInfoRoot, "room");
        if (roomInfo == null) throw new Exception("Douyin HTML detail has no room info");
        JsonObject anchor = LpJson.child(roomInfoRoot, "anchor");
        String realRoomId = LpJson.str(roomInfo, "id_str");
        String rawUserUniqueId = LpJson.str(LpJson.child(LpJson.child(state, "userStore"), "odin"), "user_unique_id");
        String userUniqueId = rawUserUniqueId.matches("^\\d{19}$") ? rawUserUniqueId : DouyinUtils.anonymousUserUniqueId();
        JsonObject owner = LpJson.child(roomInfo, "owner");
        boolean live = LpJson.intVal(roomInfo, "status", 0) == 2;
        LpRoom room = new LpRoom(webRid, ID);
        room.title = LpJson.str(roomInfo, "title");
        room.introduction = room.title;
        room.cover = live ? firstUrl(LpJson.child(roomInfo, "cover")) : "";
        room.nick = live ? LpJson.str(owner, "nickname") : LpJson.str(anchor, "nickname");
        room.avatar = live ? firstUrl(LpJson.child(owner, "avatar_thumb")) : firstUrl(LpJson.child(anchor, "avatar_thumb"));
        room.liveStatus = live ? LpStatus.LIVE : LpStatus.OFFLINE;
        room.status = live;
        room.link = "https://live.douyin.com/" + webRid;
        room.area = "";
        String total = live ? DouyinUtils.totalViewers(roomInfo) : "";
        String online = live ? DouyinUtils.onlineViewers(roomInfo) : "";
        room.totalViewers = total;
        room.onlineViewers = online;
        room.watching = !total.isEmpty() ? total : online;
        Map<String, String> headers = requestHeaders();
        room.danmakuData = new DouyinDanmakuArgs(webRid, realRoomId, userUniqueId, headers.getOrDefault("cookie", ""));
        room.data = live ? streamUrlOrEmpty(roomInfo) : new JsonObject();
        return room;
    }

    private LpRoom getRoomDetailByRoomId(String roomId) throws Exception {
        JsonElement result = LpHttp.getJson(buildReflowUrl(roomId), requestHeaders());
        JsonObject room = LpJson.child(LpJson.child(LpJson.obj(result), "data"), "room");
        if (room == null) throw new Exception("Douyin reflow response has no room");
        JsonObject owner = LpJson.child(room, "owner");
        String webRid = LpJson.str(owner, "web_rid");
        int status = LpJson.intVal(room, "status", 0);
        if (status == 4) {
            return getRoomDetailByWebRid(webRid);
        }
        boolean live = status == 2;
        LpRoom liveRoom = new LpRoom(webRid, ID);
        liveRoom.title = LpJson.str(room, "title");
        liveRoom.cover = live ? firstUrl(LpJson.child(room, "cover")) : "";
        liveRoom.nick = LpJson.str(owner, "nickname");
        liveRoom.avatar = firstUrl(LpJson.child(owner, "avatar_thumb"));
        liveRoom.status = live;
        liveRoom.liveStatus = live ? LpStatus.LIVE : LpStatus.OFFLINE;
        liveRoom.link = "https://live.douyin.com/" + webRid;
        liveRoom.area = detailArea(room, null);
        liveRoom.introduction = LpJson.str(owner, "signature");
        String total = live ? DouyinUtils.totalViewers(room) : "";
        String online = live ? DouyinUtils.onlineViewers(room) : "";
        liveRoom.totalViewers = total;
        liveRoom.onlineViewers = online;
        liveRoom.watching = !total.isEmpty() ? total : online;
        Map<String, String> headers = requestHeaders();
        liveRoom.danmakuData = new DouyinDanmakuArgs(webRid, roomId, DouyinUtils.anonymousUserUniqueId(), headers.getOrDefault("cookie", ""));
        liveRoom.data = streamUrlOrEmpty(room);
        return liveRoom;
    }

    private static String buildReflowUrl(String roomId) {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type_id", "0");
        params.put("live_id", "1");
        params.put("room_id", roomId);
        params.put("sec_user_id", "");
        params.put("version_code", "99.99.99");
        params.put("app_id", "6383");
        return LpHttp.buildUrl("https://webcast.amemv.com/webcast/room/reflow/info/", params);
    }

    private static JsonObject streamUrlOrEmpty(JsonObject room) {
        JsonObject streamUrl = LpJson.child(room, "stream_url");
        return streamUrl != null ? streamUrl : new JsonObject();
    }

    private static boolean isLive(JsonObject room, JsonObject envelope) {
        JsonElement statusEl = LpJson.get(room, "status");
        if (statusEl != null && !statusEl.isJsonNull()) {
            return LpJson.intVal(statusEl, 0) == 2;
        }
        return LpJson.intVal(envelope, "room_status", -1) == 0;
    }

    private static String detailArea(JsonObject room, JsonObject roadMap) {
        JsonObject gameTagInfo = LpJson.child(LpJson.child(room, "game_data"), "game_tag_info");
        String gameName = LpJson.str(gameTagInfo, "game_tag_name").trim();
        if (!gameName.isEmpty()) return gameName;
        String sub = partitionTitle(roadMap == null ? null : LpJson.child(roadMap, "sub_partition"));
        if (sub != null && !sub.isEmpty()) return sub;
        String top = partitionTitle(roadMap);
        return top == null ? "" : top;
    }

    private static String partitionTitle(JsonObject node) {
        JsonObject partition = LpJson.child(node, "partition");
        if (partition == null) return null;
        String value = LpJson.str(partition, "title").trim();
        return value.isEmpty() ? null : value;
    }

    private JsonObject getRoomDataByApi(String webRid) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_name", "douyin_web");
        params.put("enter_from", "web_live");
        params.put("live_id", "1");
        params.put("web_rid", webRid);
        params.put("is_need_double_stream", "false");
        String targetUrl = DouyinUtils.buildRequestUrl("https://live.douyin.com/webcast/room/web/enter/", params);
        JsonElement result = LpHttp.getJson(targetUrl, requestHeaders());
        JsonObject data = LpJson.child(LpJson.obj(result), "data");
        if (data == null) throw new Exception("Douyin room enter response has no data");
        return data;
    }

    private static final Pattern RENDER_DATA_PATTERN = Pattern.compile("\\{\\\\\"state\\\\\":\\{\\\\\"appStore.*?\\]\\\\n", Pattern.DOTALL);

    private JsonObject getRoomDataByHtml(String webRid) throws Exception {
        String dyCookie = getWebCookie(webRid);
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authority", "live.douyin.com");
        headers.put("Referer", "https://live.douyin.com");
        headers.put("Cookie", dyCookie);
        headers.put("User-Agent", DouyinUtils.USER_AGENT);
        String html = LpHttp.getText("https://live.douyin.com/" + webRid, headers);
        Matcher matcher = RENDER_DATA_PATTERN.matcher(html);
        String renderData = matcher.find() ? matcher.group() : "";
        String str = renderData.trim()
                .replace("\\\\\"", "\"")
                .replace("\\\\", "\\")
                .replace("]\\\\n", "");
        JsonObject root = LpJson.obj(LpJson.parseSafe(str));
        JsonObject state = LpJson.child(root, "state");
        if (state == null) throw new Exception("Douyin HTML detail has no state");
        return state;
    }

    private String getWebCookie(String webRid) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Authority", "live.douyin.com");
        headers.put("Referer", "https://live.douyin.com");
        headers.put("User-Agent", DouyinUtils.USER_AGENT);
        StringBuilder dyCookie = new StringBuilder();
        try (okhttp3.Response response = LpHttp.execute("https://live.douyin.com/" + webRid, headers, true)) {
            for (String element : response.headers("Set-Cookie")) {
                int semi = element.indexOf(';');
                String cookie = semi >= 0 ? element.substring(0, semi) : element;
                if (cookie.contains("ttwid")) dyCookie.append(cookie).append(';');
                if (cookie.contains("__ac_nonce")) dyCookie.append(cookie).append(';');
                if (cookie.contains("msToken")) dyCookie.append(cookie).append(';');
            }
        }
        return dyCookie.toString();
    }

    // ------------------------------------------------------------------ qualities

    @Override
    public List<LpQuality> getPlayQualities(LpRoom liveroom) {
        if (liveroom.data instanceof JsonObject) return parseStreamQualities((JsonObject) liveroom.data);
        return new ArrayList<>();
    }

    @Override
    public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) {
        List<String> urls = new ArrayList<>();
        if (quality.data instanceof List) {
            for (Object item : (List<?>) quality.data) {
                if (item == null) continue;
                String url = item.toString();
                if (!url.isEmpty()) urls.add(url);
            }
        }
        return LpPlayResolution.of(urls);
    }

    /** Port of parseStreamQualities: renditions joined by sdk_key, never by position. */
    static List<LpQuality> parseStreamQualities(JsonObject rawStreamUrl) {
        List<LpQuality> result = new ArrayList<>();
        if (rawStreamUrl == null) return result;
        JsonObject liveCore = LpJson.child(rawStreamUrl, "live_core_sdk_data");
        JsonObject pullData = LpJson.child(liveCore, "pull_data");
        JsonObject options = LpJson.child(pullData, "options");
        JsonArray optionQualities = LpJson.childArr(options, "qualities");

        JsonObject decodedStreams = new JsonObject();
        String streamDataText = LpJson.str(pullData, "stream_data").trim();
        if (streamDataText.startsWith("{")) {
            JsonObject decoded = LpJson.obj(LpJson.parseSafe(streamDataText));
            JsonObject dataObj = LpJson.child(decoded, "data");
            if (dataObj != null) decodedStreams = dataObj;
        }
        JsonObject flvMap = LpJson.child(rawStreamUrl, "flv_pull_url");
        if (flvMap == null) flvMap = new JsonObject();
        JsonObject hlsMap = LpJson.child(rawStreamUrl, "hls_pull_url_map");
        if (hlsMap == null) hlsMap = new JsonObject();
        JsonObject resolutionNames = LpJson.child(rawStreamUrl, "resolution_name");
        if (resolutionNames == null) resolutionNames = new JsonObject();

        Map<String, JsonObject> descriptors = new LinkedHashMap<>();
        if (optionQualities != null) {
            for (JsonElement optionEl : optionQualities) {
                JsonObject option = LpJson.obj(optionEl);
                if (option == null) continue;
                String key = LpJson.str(option, "sdk_key").trim();
                if (!key.isEmpty()) descriptors.putIfAbsent(key.toLowerCase(), option);
            }
        }
        Set<String> allKeys = new LinkedHashSet<>();
        for (String key : decodedStreams.keySet()) allKeys.add(key);
        for (String key : flvMap.keySet()) allKeys.add(key);
        for (String key : hlsMap.keySet()) allKeys.add(key);
        for (String rawKey : allKeys) {
            String text = rawKey.trim();
            if (text.isEmpty()) continue;
            if (!descriptors.containsKey(text.toLowerCase())) {
                JsonObject synthetic = new JsonObject();
                synthetic.addProperty("sdk_key", text);
                descriptors.put(text.toLowerCase(), synthetic);
            }
        }

        List<LpQuality> qualities = new ArrayList<>();
        for (Map.Entry<String, JsonObject> entry : descriptors.entrySet()) {
            String key = entry.getKey();
            JsonObject descriptor = entry.getValue();
            List<String> urls = new ArrayList<>();
            JsonObject stream = objCI(decodedStreams, key);
            JsonObject main = LpJson.child(stream, "main");
            if (main != null) {
                addPlayableUrl(urls, LpJson.str(main, "flv"));
                addPlayableUrl(urls, LpJson.str(main, "hls"));
            }
            addPlayableUrl(urls, strCI(flvMap, key));
            addPlayableUrl(urls, strCI(hlsMap, key));
            if (urls.isEmpty()) continue;
            if (isAudioOnlyVariant(key, urls)) continue;

            String configuredName = LpJson.str(descriptor, "name").trim();
            String resolutionName = strCI(resolutionNames, key).trim();
            JsonObject sdkParams = decodeSdkParams(main == null ? null : LpJson.get(main, "sdk_params"));
            Integer bitRate = tryParseInt(LpJson.str(descriptor, "v_bit_rate"));
            if (bitRate == null) bitRate = tryParseInt(LpJson.str(sdkParams, "vbitrate"));
            String descriptorResolution = LpJson.str(descriptor, "resolution").trim();
            String resolution = !descriptorResolution.isEmpty() ? descriptorResolution : LpJson.str(sdkParams, "resolution");
            int level = LpJson.intVal(descriptor, "level", 0);
            int knownRank = qualityRank(key);
            int sort = knownRank > 0 ? knownRank : level > 0 ? level * 1000000 : (bitRate == null ? 0 : bitRate);
            String rawLabel = !configuredName.isEmpty() ? configuredName : !resolutionName.isEmpty() ? resolutionName : key;
            qualities.add(new LpQuality(
                    LpQualityLabel.normalize(ID, rawLabel, key, bitRate == null ? null : bitRate.longValue(), resolution),
                    key,
                    sort,
                    new ArrayList<>(urls)));
        }
        qualities.sort((a, b) -> {
            int rank = Integer.compare(b.sort, a.sort);
            return rank != 0 ? rank : a.selectionId().toString().compareTo(b.selectionId().toString());
        });
        Set<String> seenStreams = new LinkedHashSet<>();
        for (LpQuality quality : qualities) {
            List<String> sorted = new ArrayList<>((List<String>) quality.data);
            java.util.Collections.sort(sorted);
            if (seenStreams.add(String.join("\u0000", sorted))) result.add(quality);
        }
        return result;
    }

    private static JsonObject objCI(JsonObject map, String key) {
        JsonElement direct = LpJson.get(map, key);
        if (direct != null) return LpJson.obj(direct);
        String normalized = key.toLowerCase();
        for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
            if (entry.getKey().toLowerCase().equals(normalized)) return LpJson.obj(entry.getValue());
        }
        return null;
    }

    private static String strCI(JsonObject map, String key) {
        JsonElement direct = LpJson.get(map, key);
        if (direct != null) return LpJson.str(direct);
        String normalized = key.toLowerCase();
        for (Map.Entry<String, JsonElement> entry : map.entrySet()) {
            if (entry.getKey().toLowerCase().equals(normalized)) return LpJson.str(entry.getValue());
        }
        return "";
    }

    private static JsonObject decodeSdkParams(JsonElement raw) {
        JsonObject direct = LpJson.obj(raw);
        if (direct != null) return direct;
        String value = LpJson.str(raw).trim();
        if (value.isEmpty()) return new JsonObject();
        JsonObject decoded = LpJson.obj(LpJson.parseSafe(value));
        return decoded != null ? decoded : new JsonObject();
    }

    private static void addPlayableUrl(List<String> urls, String value) {
        String url = value == null ? "" : value.trim();
        if (url.isEmpty()) return;
        if (!url.startsWith("http://") && !url.startsWith("https://")) return;
        if (!urls.contains(url)) urls.add(url);
    }

    private static boolean isAudioOnlyVariant(String key, List<String> urls) {
        String token = key.toLowerCase().replaceAll("[^a-z0-9]+", "");
        if ("ao".equals(token) || "audio".equals(token) || "audioonly".equals(token)) return true;
        if (urls.isEmpty()) return false;
        for (String url : urls) {
            String value = queryParam(url, "only_audio");
            if (value == null || !("1".equals(value.toLowerCase()) || "true".equals(value.toLowerCase()))) return false;
        }
        return true;
    }

    private static String queryParam(String url, String name) {
        int q = url.indexOf('?');
        if (q < 0) return null;
        for (String pair : url.substring(q + 1).split("&")) {
            int eq = pair.indexOf('=');
            String key = eq < 0 ? pair : pair.substring(0, eq);
            if (key.equals(name)) return eq < 0 ? "" : pair.substring(eq + 1);
        }
        return null;
    }

    private static int qualityRank(String key) {
        switch (key.toUpperCase()) {
            case "ORIGION":
            case "ORIGIN":
                return 6000000;
            case "FULL_HD1":
            case "UHD":
                return 5000000;
            case "HD1":
            case "HD":
                return 4000000;
            case "SD2":
            case "SD":
                return 3000000;
            case "SD1":
            case "LD":
                return 2000000;
            case "MD":
                return 1000000;
            default:
                return 0;
        }
    }

    private static Integer tryParseInt(String text) {
        if (text == null) return null;
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------------ search

    @Override
    public List<LpRoom> searchRooms(String keyword, int page, int pageSize) {
        return DouyinSearch.search(keyword, page, pageSize);
    }

    @Override
    public LpDanmaku createDanmaku() {
        return new DouyinDanmaku();
    }
}
