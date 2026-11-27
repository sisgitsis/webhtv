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
import com.fongmi.android.tv.live.platforms.danmaku.KuaishouDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's KuaishouSite (kuaishou_site.dart), guest mode.
 * Deviations (see step-2 report): registerDid telemetry is skipped (it is
 * best-effort in the Dart code too); the room page uses the site's fixed
 * headers instead of the FakeUserAgent random pool; the offline-replay card
 * preservation needs the caller's card payload, which the LpSite
 * refetch-by-id flow does not carry, so an offline room page yields an
 * offline room.
 */
public class KuaishouSite implements LpSite {

    public static final String ID = "kuaishou";
    private static final Pattern INITIAL_STATE = Pattern.compile("window\\.__INITIAL_STATE__=(.*?);");
    private static final List<String> IMAGE_EXTENSIONS = java.util.Arrays.asList(
            "svgz", "pjp", "png", "ico", "avif", "tiff", "tif", "jfif", "svg", "xbm", "pjpeg", "webp", "jpg", "jpeg", "bmp", "gif");

    private String cookie = "";
    private long sessionUpdatedAtMs;

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "快手直播";
    }

    static Map<String, String> headers() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/107.0.0.0 Safari/537.36");
        headers.put("accept", "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8,application/signed-exchange;v=b3");
        headers.put("connection", "keep-alive");
        headers.put("sec-ch-ua", "Google Chrome;v=107, Chromium;v=107, Not=A?Brand;v=24");
        headers.put("sec-ch-ua-platform", "macOS");
        headers.put("Sec-Fetch-Dest", "document");
        headers.put("Sec-Fetch-Mode", "navigate");
        headers.put("Sec-Fetch-Site", "same-origin");
        headers.put("Sec-Fetch-User", "?1");
        return headers;
    }

    private static boolean isImage(String url) {
        if (url == null || url.isEmpty()) return false;
        int dot = url.lastIndexOf('.');
        if (dot < 0) return false;
        return IMAGE_EXTENSIONS.contains(url.substring(dot + 1).toLowerCase());
    }

    // ------------------------------------------------------------------ categories

    @Override
    public List<LpCategory> getCategories() throws Exception {
        String[][] fixed = {{"1", "热门"}, {"2", "网游"}, {"3", "单机"}, {"4", "手游"}, {"5", "棋牌"}, {"6", "娱乐"}, {"7", "综合"}, {"8", "文化"}};
        List<LpCategory> categories = new ArrayList<>();
        for (String[] item : fixed) {
            LpCategory category = new LpCategory(item[0], item[1]);
            category.children.addAll(getAllSubCategories(category));
            categories.add(category);
        }
        return categories;
    }

    private List<LpArea> getAllSubCategories(LpCategory category) {
        List<LpArea> all = new ArrayList<>();
        int page = 1;
        while (true) {
            List<LpArea> subs;
            try {
                subs = getSubCategories(category, page, 30);
            } catch (Exception e) {
                break;
            }
            all.addAll(subs);
            if (subs.size() < 30) break;
            page++;
        }
        return all;
    }

    private List<LpArea> getSubCategories(LpCategory category, int page, int pageSize) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("type", category.id);
        params.put("page", String.valueOf(page));
        params.put("size", String.valueOf(pageSize));
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://live.kuaishou.com/live_api/category/data", params), headers());
        JsonArray list = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "list");
        List<LpArea> subs = new ArrayList<>();
        if (list == null) return subs;
        for (JsonElement itemEl : list) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            subs.add(new LpArea(
                    LpJson.str(item, "id"),
                    LpJson.str(item, "name"),
                    category.id,
                    LpJson.str(item, "poster"),
                    ID,
                    category.name));
        }
        return subs;
    }

    // ------------------------------------------------------------------ rooms

    @Override
    public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
        String api = category.areaId.length() < 7
                ? "https://live.kuaishou.com/live_api/gameboard/list"
                : "https://live.kuaishou.com/live_api/non-gameboard/list";
        Map<String, String> params = new LinkedHashMap<>();
        params.put("filterType", "0");
        params.put("pageSize", "20");
        params.put("gameId", category.areaId);
        params.put("page", String.valueOf(page));
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl(api, params), headers());
        JsonArray list = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "list");
        List<LpRoom> items = new ArrayList<>();
        if (list == null) return items;
        for (JsonElement itemEl : list) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            JsonObject author = LpJson.child(item, "author");
            JsonObject gameInfo = LpJson.child(item, "gameInfo");
            String liveStreamId = LpJson.str(item, "id");
            LpRoom room = new LpRoom(LpJson.str(author, "id"), ID);
            room.title = LpJson.str(item, "caption");
            String poster = LpJson.str(item, "poster");
            room.cover = isImage(poster) ? poster : poster + ".jpg";
            room.nick = LpJson.str(author, "name");
            room.watching = LpJson.str(item, "watchingCount");
            room.onlineViewers = room.watching;
            room.avatar = LpJson.str(author, "avatar");
            room.area = LpJson.str(gameInfo, "name");
            room.liveStatus = LpStatus.LIVE;
            room.status = true;
            room.link = liveStreamId;
            room.danmakuData = liveStreamId.isEmpty() ? null : new KuaishouDanmakuArgs(liveStreamId, cookie);
            room.data = LpJson.get(item, "playUrls");
            items.add(room);
        }
        return items;
    }

    @Override
    public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
        JsonElement result = LpHttp.getJson("https://live.kuaishou.com/live_api/home/list", headers());
        JsonArray list = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "list");
        List<LpRoom> items = new ArrayList<>();
        if (list == null) return items;
        for (JsonElement itemEl : list) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            JsonArray gameLiveInfo = LpJson.childArr(item, "gameLiveInfo");
            if (gameLiveInfo == null) continue;
            for (JsonElement sEl : gameLiveInfo) {
                JsonObject sItem = LpJson.obj(sEl);
                JsonArray liveInfo = LpJson.childArr(sItem, "liveInfo");
                if (liveInfo == null) continue;
                for (JsonElement tEl : liveInfo) {
                    JsonObject tItem = LpJson.obj(tEl);
                    if (tItem == null) continue;
                    JsonObject author = LpJson.child(tItem, "author");
                    JsonObject gameInfo = LpJson.child(tItem, "gameInfo");
                    String liveStreamId = LpJson.str(tItem, "id");
                    String description = LpJson.str(author, "description");
                    LpRoom room = new LpRoom(LpJson.str(author, "id"), ID);
                    room.cover = LpJson.str(gameInfo, "poster");
                    room.watching = LpJson.str(tItem, "watchingCount");
                    room.onlineViewers = room.watching;
                    room.area = LpJson.str(gameInfo, "name");
                    room.title = description.replace("\n", " ");
                    room.nick = LpJson.str(author, "name");
                    room.avatar = LpJson.str(author, "avatar");
                    room.introduction = description.replace("\n", " ");
                    room.status = true;
                    room.liveStatus = LpStatus.LIVE;
                    room.link = liveStreamId;
                    room.danmakuData = liveStreamId.isEmpty() ? null : new KuaishouDanmakuArgs(liveStreamId, cookie);
                    room.data = LpJson.get(tItem, "playUrls");
                    items.add(room);
                }
            }
        }
        return items;
    }

    // ------------------------------------------------------------------ detail

    @Override
    public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
        LpRoom fresh = loadRoom(liveroom.roomId == null ? "" : liveroom.roomId);
        if (fresh.cover == null || fresh.cover.isEmpty()) fresh.cover = liveroom.cover;
        if (fresh.nick == null || fresh.nick.isEmpty()) fresh.nick = liveroom.nick;
        if (fresh.avatar == null || fresh.avatar.isEmpty()) fresh.avatar = liveroom.avatar;
        if (fresh.area == null || fresh.area.isEmpty()) fresh.area = liveroom.area;
        return fresh;
    }

    private LpRoom loadRoom(String roomId) throws Exception {
        String url = "https://live.kuaishou.com/u/" + roomId;
        ensureSession(url);
        String resultText = LpHttp.getText(url, headers());
        Matcher matcher = INITIAL_STATE.matcher(resultText);
        if (!matcher.find()) throw new Exception("Kuaishou initial state is missing");
        String text = matcher.group(1);
        JsonObject state = LpJson.obj(LpJson.parseSafe(text.replace("undefined", "null")));
        JsonArray playList = LpJson.childArr(LpJson.child(state, "liveroom"), "playList");
        if (playList == null || playList.size() == 0) throw new Exception("Kuaishou room metadata is missing");
        JsonObject roomObj = LpJson.obj(playList.get(0));
        if (roomObj == null) throw new Exception("Kuaishou room metadata has an invalid shape");
        JsonObject liveStream = LpJson.child(roomObj, "liveStream");
        if (liveStream == null) liveStream = new JsonObject();
        JsonObject author = LpJson.child(roomObj, "author");
        if (author == null) author = new JsonObject();
        JsonObject gameInfo = LpJson.child(roomObj, "gameInfo");
        if (gameInfo == null) gameInfo = new JsonObject();
        JsonElement livingEl = LpJson.get(roomObj, "isLiving");
        boolean live = livingEl != null && (LpJson.boolVal(livingEl, false) || "1".equals(LpJson.str(livingEl)) || "true".equalsIgnoreCase(LpJson.str(livingEl)));
        String description = LpJson.str(author, "description");
        String liveStreamId = LpJson.str(liveStream, "id");
        String poster = LpJson.str(liveStream, "poster");
        LpRoom room = new LpRoom(LpJson.str(author, "id").isEmpty() ? roomId : LpJson.str(author, "id"), ID);
        room.cover = poster.isEmpty() ? "" : (isImage(poster) ? poster : poster + ".jpg");
        room.watching = live ? LpJson.str(gameInfo, "watchingCount") : "0";
        room.onlineViewers = room.watching;
        room.area = LpJson.str(gameInfo, "name");
        room.title = description.replace("\n", " ");
        room.nick = LpJson.str(author, "name");
        room.avatar = LpJson.str(author, "avatar");
        room.introduction = description;
        room.status = live;
        room.liveStatus = live ? LpStatus.LIVE : LpStatus.OFFLINE;
        room.link = liveStreamId;
        room.danmakuData = liveStreamId.isEmpty() ? null : new KuaishouDanmakuArgs(liveStreamId, cookie);
        room.data = LpJson.get(liveStream, "playUrls");
        return room;
    }

    private synchronized void ensureSession(String url) {
        if (!cookie.isEmpty() && System.currentTimeMillis() - sessionUpdatedAtMs < 30 * 60 * 1000) return;
        try {
            try (okhttp3.Response response = LpHttp.execute(url, headers(), false)) {
                List<String> pairs = new ArrayList<>();
                for (String setCookie : response.headers("Set-Cookie")) {
                    int semi = setCookie.indexOf(';');
                    String pair = (semi >= 0 ? setCookie.substring(0, semi) : setCookie).trim();
                    if (!pair.isEmpty()) pairs.add(pair);
                }
                if (!pairs.isEmpty()) cookie = String.join("; ", pairs);
            }
            sessionUpdatedAtMs = System.currentTimeMillis();
        } catch (Exception ignored) {
        }
    }

    // ------------------------------------------------------------------ qualities

    @Override
    public List<LpQuality> getPlayQualities(LpRoom liveroom) throws Exception {
        List<LpQuality> qualities = parsePlayQualities(liveroom.data);
        if (qualities.isEmpty()) throw new Exception("Kuaishou room has no playable live or replay stream");
        return qualities;
    }

    @Override
    public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) {
        List<String> urls = new ArrayList<>();
        if (quality.data instanceof String) {
            if (!((String) quality.data).isEmpty()) urls.add((String) quality.data);
        } else if (quality.data instanceof List) {
            for (Object item : (List<?>) quality.data) {
                if (item == null) continue;
                String url = item.toString();
                if (!url.isEmpty()) urls.add(url);
            }
        }
        return LpPlayResolution.of(urls);
    }

    private static class MergedQuality {
        String name;
        int sort;
        int codecRank;
        List<String> urls = new ArrayList<>();
    }

    /** Port of parsePlayQualities: h264/avc and hevc/h265 sets merged by (name, sort). */
    static List<LpQuality> parsePlayQualities(Object raw) {
        List<LpQuality> result = new ArrayList<>();
        List<JsonElement> descriptors = new ArrayList<>();
        if (raw instanceof JsonArray) {
            for (JsonElement item : (JsonArray) raw) descriptors.add(item);
        } else if (raw instanceof JsonElement) {
            descriptors.add((JsonElement) raw);
        } else {
            return result;
        }
        Map<String, MergedQuality> merged = new LinkedHashMap<>();
        for (JsonElement rawDescriptor : descriptors) {
            JsonObject descriptor = LpJson.obj(rawDescriptor);
            if (descriptor == null) continue;
            List<Object[]> sets = new ArrayList<>(); // {suffix, codecRank, descriptorElement}
            for (String codec : new String[]{"h264", "avc"}) {
                JsonElement candidate = LpJson.get(descriptor, codec);
                if (!representationsOf(candidate).isEmpty()) {
                    sets.add(new Object[]{"", 0, candidate});
                    break;
                }
            }
            for (String codec : new String[]{"hevc", "h265"}) {
                JsonElement candidate = LpJson.get(descriptor, codec);
                if (!representationsOf(candidate).isEmpty()) {
                    sets.add(new Object[]{" · H.265", 1, candidate});
                    break;
                }
            }
            if (sets.isEmpty()) sets.add(new Object[]{"", 0, descriptor});
            for (Object[] set : sets) {
                String suffix = (String) set[0];
                int codecRank = (Integer) set[1];
                JsonElement setDescriptor = (JsonElement) set[2];
                for (JsonElement itemEl : representationsOf(setDescriptor)) {
                    JsonObject item = LpJson.obj(itemEl);
                    if (item == null) continue;
                    String url = LpJson.str(item, "url").trim();
                    if (!url.startsWith("http://") && !url.startsWith("https://")) continue;
                    Integer level = asInt(LpJson.get(item, "level"));
                    Integer bitrate = asInt(LpJson.get(item, "bitrate"));
                    int sort = level != null ? level : bitrate != null ? bitrate : 0;
                    String rawName = LpJson.str(item, "name").trim();
                    if (rawName.isEmpty()) rawName = LpJson.str(item, "shortName").trim();
                    if (rawName.isEmpty()) rawName = LpJson.str(item, "qualityType").trim();
                    if (rawName.isEmpty()) rawName = "清晰度 " + sort;
                    String entryName = suffix.isEmpty() ? rawName : rawName + suffix;
                    String key = entryName + "\u0000" + sort;
                    MergedQuality existing = merged.get(key);
                    if (existing == null) {
                        existing = new MergedQuality();
                        existing.name = entryName;
                        existing.sort = sort;
                        existing.codecRank = codecRank;
                        existing.urls.add(url);
                        merged.put(key, existing);
                    } else if (!existing.urls.contains(url)) {
                        existing.urls.add(url);
                    }
                }
            }
        }
        List<MergedQuality> entries = new ArrayList<>(merged.values());
        entries.sort((a, b) -> {
            if (a.codecRank != b.codecRank) return Integer.compare(a.codecRank, b.codecRank);
            return Integer.compare(b.sort, a.sort);
        });
        for (MergedQuality entry : entries) {
            String qualityId = entry.name + "\u0000" + entry.sort;
            result.add(new LpQuality(
                    LpQualityLabel.normalize(ID, entry.name, qualityId),
                    qualityId,
                    entry.sort,
                    new ArrayList<>(entry.urls)));
        }
        return result;
    }

    private static JsonArray representationsOf(JsonElement descriptor) {
        JsonObject obj = LpJson.obj(descriptor);
        if (obj == null) return new JsonArray();
        JsonObject adaptationSet = LpJson.child(obj, "adaptationSet");
        JsonArray representations = adaptationSet != null
                ? LpJson.childArr(adaptationSet, "representation")
                : LpJson.childArr(obj, "representation");
        return representations != null ? representations : new JsonArray();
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

    // ------------------------------------------------------------------ search

    @Override
    public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
        Map<String, String> params = new LinkedHashMap<>();
        params.put("keyword", keyword);
        params.put("page", String.valueOf(page));
        params.put("lssid", "");
        Map<String, String> searchHeaders = headers();
        searchHeaders.put("Referer", "https://live.kuaishou.com/search?keyword=" + LpHttp.encodeQueryComponent(keyword));
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://live.kuaishou.com/live_api/search/author", params), searchHeaders);
        List<LpRoom> rooms = parseAuthorSearch(result);
        return rooms.size() > pageSize ? new ArrayList<>(rooms.subList(0, pageSize)) : rooms;
    }

    /** Port of parseAuthorSearch. */
    static List<LpRoom> parseAuthorSearch(JsonElement json) {
        List<LpRoom> rooms = new ArrayList<>();
        JsonArray list = LpJson.childArr(LpJson.child(LpJson.obj(json), "data"), "list");
        if (list == null) return rooms;
        for (JsonElement authorEl : list) {
            JsonObject author = LpJson.obj(authorEl);
            if (author == null) continue;
            String authorId = LpJson.str(author, "id").trim();
            if (authorId.isEmpty()) continue;
            LpRoom room = new LpRoom(authorId, ID);
            room.userId = authorId;
            room.nick = LpJson.str(author, "name");
            room.title = room.nick;
            room.avatar = LpJson.str(author, "avatar");
            room.cover = room.avatar;
            room.watching = "";
            JsonObject counts = LpJson.child(author, "counts");
            JsonElement fan = counts == null ? null : LpJson.get(counts, "fan");
            room.followers = fan == null ? "0" : LpJson.str(fan);
            room.introduction = LpJson.str(author, "description");
            room.link = "https://live.kuaishou.com/u/" + authorId;
            JsonObject banned = LpJson.child(author, "bannedStatus");
            if (banned != null && LpJson.boolVal(banned, "banned", false)) {
                room.liveStatus = LpStatus.BANNED;
            } else if (LpJson.boolVal(author, "living", false)) {
                room.liveStatus = LpStatus.LIVE;
            } else {
                room.liveStatus = LpStatus.OFFLINE;
            }
            room.status = room.liveStatus == LpStatus.LIVE;
            rooms.add(room);
        }
        return rooms;
    }

    @Override
    public LpDanmaku createDanmaku() {
        return new KuaishouDanmaku();
    }
}
