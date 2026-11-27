package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpStatus;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Port of pure_live's DouyinSearch (douyin_search.dart): three-stage
 * fallback — live search API, general search API, then partition search.
 */
public final class DouyinSearch {

    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";
    private static String cachedCookie = "";

    private DouyinSearch() {
    }

    public static List<LpRoom> search(String keyword, int page, int pageSize) {
        String kw = keyword == null ? "" : keyword.trim();
        int normalizedPage = Math.max(page, 1);
        int normalizedPageSize = Math.max(1, Math.min(pageSize, 50));
        if (kw.isEmpty()) return new ArrayList<>();
        try {
            List<LpRoom> result = searchByLiveApi(kw, normalizedPage, normalizedPageSize);
            if (!result.isEmpty()) return result;
        } catch (Exception ignored) {
        }
        try {
            List<LpRoom> result = searchByGeneralApi(kw, normalizedPage, normalizedPageSize);
            if (!result.isEmpty()) return result;
        } catch (Exception ignored) {
        }
        try {
            return searchByPartition(kw, normalizedPage, normalizedPageSize);
        } catch (Exception e) {
            return new ArrayList<>();
        }
    }

    private static synchronized String cookie() {
        if (!cachedCookie.isEmpty()) return cachedCookie;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("User-Agent", USER_AGENT);
            headers.put("Accept", "application/json, text/plain, */*");
            headers.put("Accept-Language", "zh-CN,zh;q=0.9");
            try (okhttp3.Response response = LpHttp.execute("https://live.douyin.com?from_nav=1", headers, false)) {
                List<String> cookies = new ArrayList<>();
                for (String value : response.headers("Set-Cookie")) {
                    int semi = value.indexOf(';');
                    String pair = (semi >= 0 ? value.substring(0, semi) : value).trim();
                    if (pair.startsWith("ttwid=") || pair.startsWith("UIFID_TEMP=")) cookies.add(pair);
                }
                cachedCookie = String.join("; ", cookies);
            }
        } catch (Exception ignored) {
        }
        return cachedCookie;
    }

    private static Map<String, String> headers(String keyword) throws Exception {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", USER_AGENT);
        headers.put("Accept", "application/json, text/plain, */*");
        headers.put("Accept-Language", "zh-CN,zh;q=0.9");
        headers.put("Referer", "https://www.douyin.com/search/" + LpHttp.encodeQueryComponent(keyword) + "?source=switch_tab&type=live");
        headers.put("Origin", "https://www.douyin.com");
        headers.put("Sec-Fetch-Dest", "empty");
        headers.put("Sec-Fetch-Mode", "cors");
        headers.put("Sec-Fetch-Site", "same-origin");
        String cookie = cookie();
        if (!cookie.isEmpty()) headers.put("Cookie", cookie);
        return headers;
    }

    // ------------------------------------------------------------------ stages

    private static List<LpRoom> searchByLiveApi(String keyword, int page, int pageSize) throws Exception {
        int count = Math.max(1, Math.min(pageSize, 50));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("device_platform", "webapp");
        params.put("aid", "6383");
        params.put("channel", "channel_pc_web");
        params.put("search_channel", "aweme_live");
        params.put("search_source", "switch_tab");
        params.put("query_correct_type", "1");
        params.put("need_filter_settings", "1");
        params.put("list_type", "single");
        params.put("keyword", keyword);
        params.put("offset", String.valueOf(count * (page - 1)));
        params.put("count", String.valueOf(count));
        params.put("os_version", "10");
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.douyin.com/aweme/v1/web/live/search/", params), headers(keyword));
        JsonObject root = LpJson.obj(result);
        if (LpJson.intVal(root, "status_code", 0) != 0) return new ArrayList<>();
        return extractSearchVideos(LpJson.get(root, "data"));
    }

    private static List<LpRoom> searchByGeneralApi(String keyword, int page, int pageSize) throws Exception {
        int count = Math.max(1, Math.min(pageSize, 50));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("device_platform", "webapp");
        params.put("aid", "6383");
        params.put("channel", "channel_pc_web");
        params.put("search_channel", "aweme_live");
        params.put("keyword", keyword);
        params.put("offset", String.valueOf(count * (page - 1)));
        params.put("count", String.valueOf(count));
        params.put("os_version", "10");
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.douyin.com/aweme/v1/web/general/search/stream/", params), headers(keyword));
        JsonObject root = LpJson.obj(result);
        if (LpJson.intVal(root, "status_code", 0) != 0) return new ArrayList<>();
        return extractSearchVideos(LpJson.get(root, "data"));
    }

    private static List<LpRoom> searchByPartition(String keyword, int page, int pageSize) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("keyword", keyword);
        params.put("aid", "6383");
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://live.douyin.com/webcast/web/partition/search/", params), headers(keyword));
        JsonArray partitions = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "SearchResult");
        List<LpRoom> merged = new ArrayList<>();
        if (partitions == null || partitions.size() == 0) return merged;
        Set<String> seen = new LinkedHashSet<>();
        for (int i = 0; i < partitions.size() && i < 3; i++) {
            JsonObject partitionItem = LpJson.obj(partitions.get(i));
            JsonObject partition = LpJson.child(partitionItem, "partition");
            if (partition == null) continue;
            String partitionId = LpJson.str(partition, "id_str");
            JsonElement typeEl = LpJson.get(partition, "type");
            if (partitionId.isEmpty() || typeEl == null) continue;
            try {
                List<LpRoom> rooms = getPartitionRooms(partitionId, LpJson.str(typeEl), page, pageSize);
                for (LpRoom room : rooms) {
                    if (!seen.add(room.roomId)) continue;
                    if (room.area == null || room.area.isEmpty()) {
                        String title = LpJson.str(partition, "title");
                        room.area = title.isEmpty() ? keyword : title;
                    }
                    merged.add(room);
                    if (merged.size() >= pageSize) return merged;
                }
            } catch (Exception ignored) {
            }
        }
        return merged;
    }

    private static List<LpRoom> getPartitionRooms(String partition, String partitionType, int page, int pageSize) throws Exception {
        int count = Math.max(1, Math.min(pageSize, 50));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("aid", "6383");
        params.put("app_name", "douyin_web");
        params.put("live_id", "1");
        params.put("device_platform", "web");
        params.put("language", "zh-CN");
        params.put("browser_language", "zh-CN");
        params.put("browser_platform", "Win32");
        params.put("browser_name", "Chrome");
        params.put("browser_version", "120.0.0.0");
        params.put("partition", partition);
        params.put("partition_type", partitionType);
        params.put("count", String.valueOf(count));
        params.put("offset", String.valueOf((page - 1) * count));
        params.put("cookie_enabled", "true");
        params.put("screen_width", "1920");
        params.put("screen_height", "1080");
        String[] urls = {
                "https://live.douyin.com/webcast/web/partition/detail/room/v2/",
                "https://webcast.amemv.com/webcast/web/partition/detail/room/v2/"
        };
        for (String url : urls) {
            try {
                JsonElement result = LpHttp.getJson(LpHttp.buildUrl(url, params), headers(""));
                JsonObject root = LpJson.obj(result);
                if (LpJson.intVal(root, "status_code", 0) != 0) continue;
                JsonArray list = LpJson.childArr(LpJson.child(root, "data"), "data");
                if (list == null || list.size() == 0) continue;
                List<LpRoom> rooms = new ArrayList<>();
                for (JsonElement itemEl : list) {
                    JsonObject item = LpJson.obj(itemEl);
                    if (item == null) continue;
                    JsonObject room = LpJson.child(item, "room");
                    if (room == null) continue;
                    JsonObject owner = LpJson.child(room, "owner");
                    String roomId = LpJson.str(room, "id_str");
                    if (roomId.isEmpty()) continue;
                    String webRid = firstNonEmpty(LpJson.str(item, "web_rid"), LpJson.str(owner, "web_rid"));
                    String rid = webRid.isEmpty() ? roomId : webRid;
                    LpRoom liveRoom = new LpRoom(rid, DouyinSite.ID);
                    liveRoom.title = LpJson.str(room, "title");
                    liveRoom.cover = firstUrl(LpJson.child(room, "cover"));
                    liveRoom.nick = LpJson.str(owner, "nickname");
                    liveRoom.avatar = firstUrl(LpJson.child(owner, "avatar_thumb"));
                    liveRoom.area = LpJson.str(item, "tag_name");
                    liveRoom.status = true;
                    liveRoom.liveStatus = LpStatus.LIVE;
                    String total = DouyinUtils.totalViewers(room);
                    String online = DouyinUtils.onlineViewers(room);
                    liveRoom.totalViewers = total;
                    liveRoom.onlineViewers = online;
                    liveRoom.watching = !total.isEmpty() ? total : online;
                    liveRoom.link = "https://live.douyin.com/" + rid;
                    rooms.add(liveRoom);
                }
                return rooms;
            } catch (Exception ignored) {
            }
        }
        return new ArrayList<>();
    }

    // ------------------------------------------------------------------ item normalization

    private static List<LpRoom> extractSearchVideos(JsonElement payload) {
        List<LpRoom> result = new ArrayList<>();
        if (payload == null || !payload.isJsonArray()) return result;
        Set<String> seen = new LinkedHashSet<>();
        for (JsonElement itemEl : payload.getAsJsonArray()) {
            JsonObject raw = parseRawLiveData(itemEl);
            JsonObject itemMap = LpJson.obj(itemEl);
            JsonObject fallback = new JsonObject();
            if (itemMap != null) {
                fallback.add("nickname", LpJson.get(itemMap, "nickname"));
                JsonElement title = LpJson.get(itemMap, "title");
                fallback.add("title", title != null ? title : LpJson.get(itemMap, "desc"));
                fallback.add("tag", LpJson.get(itemMap, "search_keyword"));
            }
            LpRoom room = normalizeSearchItem(raw, fallback);
            if (room == null || !seen.add(room.roomId)) continue;
            result.add(room);
        }
        return result;
    }

    private static JsonObject childOf(JsonObject parent, String... path) {
        JsonObject current = parent;
        for (String key : path) {
            if (current == null) return null;
            current = LpJson.child(current, key);
        }
        return current;
    }

    private static JsonObject parseRawLiveData(JsonElement item) {
        JsonObject itemMap = LpJson.obj(item);
        if (itemMap == null) return null;
        JsonElement[] candidates = {
                LpJson.get(childOf(itemMap, "lives"), "rawdata"),
                LpJson.get(childOf(itemMap, "lives"), "raw_data"),
                LpJson.get(childOf(itemMap, "live"), "rawdata"),
                LpJson.get(childOf(itemMap, "live_info"), "rawdata"),
                LpJson.get(childOf(itemMap, "aweme_info", "live_info"), "rawdata"),
                LpJson.get(childOf(itemMap, "data"), "rawdata"),
                LpJson.get(itemMap, "rawdata"),
                LpJson.get(itemMap, "lives"),
                LpJson.get(itemMap, "live"),
                LpJson.get(itemMap, "live_info"),
                LpJson.get(childOf(itemMap, "aweme_info"), "live_info"),
                LpJson.get(itemMap, "aweme_info"),
                LpJson.get(itemMap, "data"),
                itemMap
        };
        for (JsonElement candidate : candidates) {
            if (candidate == null || candidate.isJsonNull()) continue;
            if (candidate.isJsonPrimitive() && candidate.getAsJsonPrimitive().isString()) {
                JsonObject decoded = LpJson.obj(LpJson.parseSafe(candidate.getAsString()));
                if (decoded != null) return decoded;
            } else {
                JsonObject map = LpJson.obj(candidate);
                if (map != null) return map;
            }
        }
        return null;
    }

    private static LpRoom normalizeSearchItem(JsonObject raw, JsonObject fallback) {
        if (raw == null) return null;
        JsonObject room = LpJson.child(raw, "room");
        JsonObject owner = LpJson.child(raw, "owner");
        JsonObject roomOwner = room == null ? null : LpJson.child(room, "owner");
        String roomId = firstNonEmpty(
                LpJson.str(raw, "id_str"),
                LpJson.str(raw, "room_id_str"),
                LpJson.str(room, "id_str"),
                LpJson.str(room, "id"),
                LpJson.str(raw, "room_id"),
                LpJson.str(raw, "roomId"));
        if (roomId.isEmpty()) return null;
        String webRid = firstNonEmpty(LpJson.str(owner, "web_rid"), LpJson.str(raw, "web_rid"), LpJson.str(roomOwner, "web_rid"));
        String nickname = firstNonEmpty(
                LpJson.str(owner, "nickname"),
                LpJson.str(raw, "nickname"),
                LpJson.str(roomOwner, "nickname"),
                LpJson.str(fallback, "nickname"));
        String title = firstNonEmpty(
                LpJson.str(raw, "title"),
                LpJson.str(room, "title"),
                LpJson.str(fallback, "title"),
                nickname);
        String pic = firstNonEmpty(
                firstUrl(LpJson.child(owner, "avatar_large")),
                firstUrl(LpJson.child(raw, "cover")),
                firstUrl(LpJson.child(room, "cover")),
                LpJson.str(raw, "cover_url"));
        String roomOnline = DouyinUtils.onlineViewers(room);
        String onlineViewers = !roomOnline.isEmpty() ? roomOnline : DouyinUtils.onlineViewers(raw);
        String roomTotal = DouyinUtils.totalViewers(room);
        String totalViewers = !roomTotal.isEmpty() ? roomTotal : DouyinUtils.totalViewers(raw);
        String tagText = null;
        JsonArray roadMap = LpJson.childArr(room, "partition_road_map");
        if (roadMap != null && roadMap.size() > 0) {
            tagText = LpJson.str(LpJson.obj(roadMap.get(0)), "title");
        }
        tagText = firstNonEmpty(
                LpJson.str(raw, "video_feed_tag"),
                tagText,
                LpJson.str(LpJson.child(raw, "partition"), "title"),
                LpJson.str(fallback, "tag"));
        boolean status = LpJson.intVal(raw, "status", 0) == 2;
        String realWebRid = webRid.isEmpty() ? roomId : webRid;
        LpRoom liveRoom = new LpRoom(realWebRid, DouyinSite.ID);
        liveRoom.title = title;
        liveRoom.cover = pic;
        liveRoom.nick = nickname.isEmpty() ? "抖音直播" : nickname;
        liveRoom.avatar = firstNonEmpty(
                firstUrl(LpJson.child(owner, "avatar_thumb")),
                firstUrl(LpJson.child(owner, "avatar_large")));
        liveRoom.area = tagText;
        liveRoom.status = status;
        liveRoom.liveStatus = status ? LpStatus.LIVE : LpStatus.OFFLINE;
        liveRoom.totalViewers = totalViewers;
        liveRoom.onlineViewers = onlineViewers;
        liveRoom.watching = !totalViewers.isEmpty() ? totalViewers : onlineViewers;
        liveRoom.link = "https://live.douyin.com/" + realWebRid;
        return liveRoom;
    }

    private static String firstUrl(JsonObject imageObject) {
        JsonArray urlList = LpJson.childArr(imageObject, "url_list");
        if (urlList == null || urlList.size() == 0) return "";
        return LpJson.str(urlList.get(0));
    }

    private static String firstNonEmpty(String... values) {
        for (String value : values) {
            if (value != null && !value.isEmpty()) return value;
        }
        return "";
    }
}
