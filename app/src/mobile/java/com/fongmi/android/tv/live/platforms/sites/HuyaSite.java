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
import com.fongmi.android.tv.live.platforms.danmaku.HuyaDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Port of pure_live's HuyaSite (huya_site.dart), guest mode.
 * NOT ported (see step-2 report): the native WUP getCdnTokenInfoEx token
 * path — FLV lines use the web AntiCode fallback exactly as pure_live does
 * when WUP is unavailable; playback-token lease bookkeeping is also skipped.
 */
public class HuyaSite implements LpSite {

    public static final String ID = "huya";
    private static final String BASE_URL = "https://www.huya.com";
    static final String K_USER_AGENT = "Mozilla/5.0 (Linux; Android 11; Pixel 5) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/90.0.4430.91 Mobile Safari/537.36 Edg/117.0.0.0";
    private static final String HYSDK_UA = "HYSDK(Windows,30000002)_APP(pc_exe&7100004&official)_SDK(trans&2.40.0.6448)";
    private static final Pattern ROOM_DATA_REGEX = Pattern.compile("var\\s+TT_ROOM_DATA\\s*=\\s*(\\{[\\s\\S]*?\\})");
    private static final Pattern STREAM_REGEX = Pattern.compile("stream:\\s*(\\{[\\s\\S]*?\\n\\s*\\})");
    private static final Pattern FM_PATTERN = Pattern.compile("(^|&)fm=");

    private static final long FALLBACK_UID = createFallbackUid();
    private final String guid = createGuid();
    private Long anonymousUid;

    private static long createFallbackUid() {
        SecureRandom random = new SecureRandom();
        return 1400000000000L + (random.nextInt(1000000) * 100000L + random.nextInt(100000));
    }

    private static String createGuid() {
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) sb.append(Character.forDigit(random.nextInt(16), 16));
        return sb.toString();
    }

    @Override
    public String id() {
        return ID;
    }

    @Override
    public String name() {
        return "虎牙直播";
    }

    private static Map<String, String> userAgentHeader() {
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("user-agent", K_USER_AGENT);
        return headers;
    }

    // ------------------------------------------------------------------ categories / rooms

    @Override
    public List<LpCategory> getCategories() throws Exception {
        String[][] bussTypes = {{"网游", "1"}, {"单机", "2"}, {"娱乐", "8"}, {"手游", "3"}};
        List<LpCategory> categories = new ArrayList<>();
        for (String[] buss : bussTypes) {
            LpCategory category = new LpCategory(buss[1], buss[0]);
            JsonElement result = LpHttp.getJson("https://live.cdn.huya.com/liveconfig/game/bussLive?bussType=" + buss[1], userAgentHeader());
            JsonArray games = LpJson.childArr(LpJson.obj(result), "data");
            if (games != null) {
                for (JsonElement itemEl : games) {
                    JsonObject item = LpJson.obj(itemEl);
                    if (item == null) continue;
                    String gid = parseGid(LpJson.get(item, "gid"));
                    if (gid.isEmpty()) continue;
                    category.children.add(new LpArea(
                            gid,
                            LpJson.str(item, "gameFullName"),
                            buss[1],
                            "https://huyaimg.msstatic.com/cdnimage/game/" + gid + "-MS.jpg",
                            ID,
                            buss[0]));
                }
            }
            categories.add(category);
        }
        return categories;
    }

    private static String parseGid(JsonElement gid) {
        if (gid == null || gid.isJsonNull()) return "";
        if (gid.isJsonObject()) {
            String value = LpJson.str(LpJson.obj(gid), "value");
            int comma = value.indexOf(',');
            return comma >= 0 ? value.substring(0, comma) : value;
        }
        if (gid.isJsonPrimitive() && gid.getAsJsonPrimitive().isNumber()) {
            return String.valueOf(gid.getAsNumber().longValue());
        }
        return LpJson.str(gid);
    }

    @Override
    public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
        return getLiveList(category.areaId, page, false);
    }

    @Override
    public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
        return getLiveList(null, page, true);
    }

    private List<LpRoom> getLiveList(String gameId, int page, boolean recommend) throws Exception {
        String url = "https://www.huya.com/cache.php?m=LiveList&do=getLiveListByPage&tagAll=0"
                + (gameId != null ? "&gameId=" + gameId : "") + "&page=" + page;
        Map<String, String> headers = userAgentHeader();
        headers.put("Cookie", "");
        if (recommend) {
            headers.put("Origin", BASE_URL);
            headers.put("Referer", BASE_URL);
        }
        String text = LpHttp.getText(url, headers);
        JsonElement decoded = LpJson.decodePossiblyString(LpJson.parseSafe(text));
        JsonArray datas = LpJson.childArr(LpJson.child(LpJson.obj(decoded), "data"), "datas");
        List<LpRoom> items = new ArrayList<>();
        if (datas == null) return items;
        for (JsonElement itemEl : datas) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "profileRoom"), ID);
            String introduction = LpJson.str(item, "introduction");
            room.title = introduction.isEmpty() ? LpJson.str(item, "roomName") : introduction;
            String screenshot = LpJson.str(item, "screenshot");
            room.cover = !screenshot.isEmpty() && !screenshot.contains("?")
                    ? screenshot + "?x-oss-process=style/w338_h190&" : screenshot;
            room.nick = LpJson.str(item, "nick");
            room.avatar = LpJson.str(item, "avatar180");
            room.area = LpJson.str(item, "gameFullName");
            room.watching = LpJson.str(item, "totalCount");
            room.popularity = room.watching;
            room.liveStatus = LpStatus.LIVE;
            room.status = true;
            items.add(room);
        }
        return items;
    }

    // ------------------------------------------------------------------ search

    @Override
    public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
        int rows = Math.max(1, Math.min(pageSize, 50));
        Map<String, String> params = new LinkedHashMap<>();
        params.put("m", "Search");
        params.put("do", "getSearchContent");
        params.put("q", keyword);
        params.put("uid", "0");
        params.put("v", "4");
        params.put("typ", "-5");
        params.put("livestate", "0");
        params.put("rows", String.valueOf(rows));
        params.put("start", String.valueOf((page - 1) * rows));
        JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://search.cdn.huya.com/", params), userAgentHeader());
        JsonObject response = LpJson.child(LpJson.obj(result), "response");
        JsonArray docs = LpJson.childArr(LpJson.child(response, "3"), "docs");
        List<LpRoom> items = new ArrayList<>();
        if (docs == null) return items;
        for (JsonElement itemEl : docs) {
            JsonObject item = LpJson.obj(itemEl);
            if (item == null) continue;
            LpRoom room = new LpRoom(LpJson.str(item, "room_id"), ID);
            String introduction = LpJson.str(item, "game_introduction");
            room.title = introduction.isEmpty() ? LpJson.str(item, "game_roomName") : introduction;
            room.cover = LpJson.str(item, "game_screenshot");
            room.userId = LpJson.str(item, "yyid");
            room.nick = LpJson.str(item, "game_nick");
            room.area = LpJson.str(item, "gameName");
            room.avatar = LpJson.str(item, "game_imgUrl");
            room.watching = LpJson.str(item, "game_total_count");
            room.popularity = room.watching;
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
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("Origin", BASE_URL);
        headers.put("Referer", BASE_URL);
        headers.put("User-Agent", HYSDK_UA);
        String resultText = LpHttp.getText(BASE_URL + "/" + roomId, headers);

        Matcher roomMatcher = ROOM_DATA_REGEX.matcher(resultText);
        if (!roomMatcher.find()) throw new Exception("Huya room page has no TT_ROOM_DATA");
        JsonObject roomDataJson = LpJson.obj(LpJson.parseSafe(roomMatcher.group(1)));
        if (roomDataJson == null) throw new Exception("Huya TT_ROOM_DATA is not valid JSON");

        Matcher streamMatcher = STREAM_REGEX.matcher(resultText);
        String streamData = "\"\"";
        if (streamMatcher.find()) {
            String group = streamMatcher.group(1);
            int newline = group.indexOf('\n');
            streamData = newline >= 0 ? group.substring(0, newline) : group;
        }
        JsonObject streamJson = LpJson.obj(LpJson.parseSafe(streamData));
        if (streamJson == null) throw new Exception("Huya stream data is not valid JSON");
        JsonArray dataArr = LpJson.childArr(streamJson, "data");
        JsonObject streamDataJson = dataArr != null && dataArr.size() > 0 ? LpJson.obj(dataArr.get(0)) : null;
        if (streamDataJson == null) throw new Exception("Huya stream data is empty");
        JsonObject gameLiveInfo = LpJson.child(streamDataJson, "gameLiveInfo");
        if (gameLiveInfo == null) gameLiveInfo = new JsonObject();

        String state = LpJson.str(roomDataJson, "state");
        boolean isReplay = LpJson.boolVal(roomDataJson, "isReplay", false);
        boolean isLiving = "ON".equals(state) && !isReplay;

        long topSid = 0;
        long subSid = 0;
        List<HuyaLine> lines = new ArrayList<>();
        List<HuyaRoomData.BitRate> bitRates = new ArrayList<>();
        if (isLiving) {
            JsonArray streamInfoList = LpJson.childArr(streamDataJson, "gameStreamInfoList");
            if (streamInfoList != null && streamInfoList.size() > 0) {
                JsonObject first = LpJson.obj(streamInfoList.get(0));
                topSid = LpJson.longVal(first, "lChannelId", 0);
                subSid = LpJson.longVal(first, "lSubChannelId", 0);
                for (JsonElement itemEl : streamInfoList) {
                    JsonObject item = LpJson.obj(itemEl);
                    if (item == null) continue;
                    String flvUrl = LpJson.str(item, "sFlvUrl");
                    if (!flvUrl.isEmpty()) {
                        lines.add(new HuyaLine(flvUrl, HuyaLine.TYPE_FLV,
                                LpJson.str(item, "sFlvAntiCode"), LpJson.str(item, "sHlsAntiCode"),
                                LpJson.str(item, "sStreamName"), LpJson.str(item, "sCdnType"), topSid));
                    }
                    String hlsUrl = LpJson.str(item, "sHlsUrl");
                    if (!hlsUrl.isEmpty()) {
                        lines.add(new HuyaLine(hlsUrl, HuyaLine.TYPE_HLS,
                                LpJson.str(item, "sFlvAntiCode"), LpJson.str(item, "sHlsAntiCode"),
                                LpJson.str(item, "sStreamName"), LpJson.str(item, "sCdnType"), topSid));
                    }
                }
            }
            JsonArray multi = LpJson.childArr(streamJson, "vMultiStreamInfo");
            if (multi != null) {
                for (JsonElement itemEl : multi) {
                    JsonObject item = LpJson.obj(itemEl);
                    if (item == null) continue;
                    String displayName = LpJson.str(item, "sDisplayName");
                    if (displayName.contains("HDR")) continue;
                    bitRates.add(new HuyaRoomData.BitRate(displayName, LpJson.intVal(item, "iBitRate", 0)));
                }
            }
        }

        LpRoom room = new LpRoom(roomId, ID);
        room.cover = LpJson.str(gameLiveInfo, "screenshot");
        String totalCount = LpJson.str(gameLiveInfo, "totalCount");
        room.watching = !totalCount.isEmpty() ? totalCount : LpJson.str(gameLiveInfo, "userCount");
        room.popularity = room.watching;
        room.area = LpJson.str(gameLiveInfo, "gameFullName");
        room.title = LpJson.str(gameLiveInfo, "introduction");
        room.introduction = room.title;
        room.nick = LpJson.str(gameLiveInfo, "nick");
        room.avatar = LpJson.str(gameLiveInfo, "avatar180");
        room.isRecord = isReplay;
        room.status = isLiving;
        room.liveStatus = isReplay ? LpStatus.REPLAY : parseLiveStatus(state);
        room.data = new HuyaRoomData(lines, bitRates);
        room.danmakuData = new HuyaDanmakuArgs(LpJson.longVal(gameLiveInfo, "uid", 0), topSid, subSid);
        room.link = BASE_URL + "/" + roomId;
        return room;
    }

    static LpStatus parseLiveStatus(String value) {
        String state = value == null ? "" : value.trim().toUpperCase();
        switch (state) {
            case "ON":
                return LpStatus.LIVE;
            case "REPLAY":
                return LpStatus.REPLAY;
            case "OFF":
            case "OFFLINE":
            case "CLOSED":
                return LpStatus.OFFLINE;
            default:
                return LpStatus.UNKNOWN;
        }
    }

    // ------------------------------------------------------------------ playback

    @Override
    public List<LpQuality> getPlayQualities(LpRoom liveroom) {
        List<LpQuality> qualities = new ArrayList<>();
        if (!(liveroom.data instanceof HuyaRoomData)) return qualities;
        HuyaRoomData data = (HuyaRoomData) liveroom.data;
        List<HuyaRoomData.BitRate> rates = data.bitRates.isEmpty()
                ? java.util.Collections.singletonList(new HuyaRoomData.BitRate("原画", 0))
                : data.bitRates;
        Map<Integer, HuyaRoomData.BitRate> unique = new LinkedHashMap<>();
        for (HuyaRoomData.BitRate rate : rates) {
            if (rate.bitRate < 0 || rate.name.trim().isEmpty()) continue;
            if ("4K".equals(rate.name)) continue;
            unique.putIfAbsent(rate.bitRate, rate);
        }
        for (HuyaRoomData.BitRate rate : unique.values()) {
            qualities.add(new LpQuality(
                    LpQualityLabel.normalize(ID, rate.name, rate.bitRate, rate.bitRate > 0 ? (long) rate.bitRate * 1000 : null),
                    rate.bitRate,
                    rate.bitRate == 0 ? (1 << 30) : rate.bitRate,
                    new HuyaPlayData(data.lines, rate.bitRate)));
        }
        return qualities;
    }

    @Override
    public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) throws Exception {
        List<String> urls = new ArrayList<>();
        if (!(quality.data instanceof HuyaPlayData)) return LpPlayResolution.of(urls);
        HuyaPlayData data = (HuyaPlayData) quality.data;
        for (HuyaLine line : data.lines) {
            try {
                String url = getPlayUrl(line, data.bitRate);
                if (!url.isEmpty() && !urls.contains(url)) urls.add(url);
            } catch (Exception ignored) {
                // One malformed line must not discard the healthy alternatives.
            }
        }
        return LpPlayResolution.of(urls);
    }

    String getPlayUrl(HuyaLine line, int bitRate) throws Exception {
        boolean isFlv = line.lineType == HuyaLine.TYPE_FLV;
        String antiCode = (isFlv ? line.flvAntiCode : line.hlsAntiCode).trim();
        boolean signatureAlreadyBuilt = false;
        if (isFlv) {
            String roomFlvAntiCode = line.flvAntiCode.trim();
            boolean isLegacyStaticToken = !FM_PATTERN.matcher(roomFlvAntiCode).find();
            if (isLegacyStaticToken) {
                antiCode = roomFlvAntiCode;
            } else {
                try {
                    antiCode = HuyaAntiCode.buildAntiCode(line.streamName, resolveViewerUid(), roomFlvAntiCode, FALLBACK_UID);
                    signatureAlreadyBuilt = true;
                } catch (Exception e) {
                    // Native WUP refresh is not ported; keep the raw material and
                    // let the shared fm= step below make the final attempt.
                    antiCode = roomFlvAntiCode;
                }
            }
            if (antiCode.isEmpty()) antiCode = roomFlvAntiCode;
        }
        if (antiCode.isEmpty()) {
            throw new Exception("Huya " + (isFlv ? "FLV" : "HLS") + " token is unavailable");
        }
        if (!signatureAlreadyBuilt && FM_PATTERN.matcher(antiCode).find()) {
            antiCode = HuyaAntiCode.buildAntiCode(line.streamName, resolveViewerUid(), antiCode, FALLBACK_UID);
        }
        String extension = isFlv ? "flv" : "m3u8";
        String cdnBase = HuyaAntiCode.secureHuyaCdnBase(line.line);
        if (!Pattern.compile("(^|&)codec=").matcher(antiCode).find()) antiCode = antiCode + "&codec=264";
        antiCode = HuyaAntiCode.replaceQueryParameter(antiCode, "ratio", bitRate > 0 ? String.valueOf(bitRate) : null);
        return cdnBase + "/" + line.streamName + "." + extension + "?" + antiCode;
    }

    // ------------------------------------------------------------------ viewer identity

    synchronized long resolveViewerUid() {
        if (anonymousUid != null) return anonymousUid;
        try {
            Map<String, String> headers = new LinkedHashMap<>();
            headers.put("user-agent", K_USER_AGENT);
            headers.put("Accept", "*/*");
            headers.put("Origin", BASE_URL);
            headers.put("Referer", BASE_URL + "/");
            headers.put("Sec-Fetch-Dest", "empty");
            headers.put("Sec-Fetch-Mode", "cors");
            headers.put("Sec-Fetch-Site", "same-site");
            JsonObject body = new JsonObject();
            body.addProperty("appId", 5002);
            body.addProperty("byPass", 3);
            body.addProperty("context", "");
            body.addProperty("version", "2.4");
            body.add("data", new JsonObject());
            JsonElement result = LpHttp.postJson("https://udblgn.huya.com/web/anonymousLogin", headers, body.toString(), "application/json");
            long uid = LpJson.longVal(LpJson.child(LpJson.obj(result), "data"), "uid", 0);
            if (uid > 0) {
                anonymousUid = uid;
                return uid;
            }
        } catch (Exception ignored) {
        }
        return FALLBACK_UID;
    }

    public String viewerGuid() {
        return guid;
    }

    @Override
    public LpDanmaku createDanmaku() {
        return new HuyaDanmaku();
    }
}
