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
import com.fongmi.android.tv.live.platforms.danmaku.EmptyDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
* Port of pure_live's CcSite (cc_site.dart). Danmaku is empty, exactly as in
* pure_live. Official catalog entries （官方房间/专题） have no room feed in
* the Dart code either — getCategoryRooms rejects their ids.
*/
public class CcSite implements LpSite {

public static final String ID = "cc";
static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/140.0.0.0 Safari/537.36";
private static final Pattern GAME_ID = Pattern.compile("^[1-9][0-9]{0,15}$");
private static final Pattern CUTE_ID = Pattern.compile("^[1-9][0-9]{0,31}$");
private static final Map<String, String> REFLECT = new LinkedHashMap<>();

static {
REFLECT.put("blueray", "原画");
REFLECT.put("original", "原画");
REFLECT.put("high", "高清");
REFLECT.put("medium", "标准");
REFLECT.put("standard", "标准");
REFLECT.put("low", "低清");
REFLECT.put("ultra", "蓝光");
}

@Override
public String id() {
return ID;
}

@Override
public String name() {
return "网易CC直播";
}

private static Map<String, String> catalogHeaders() {
Map<String, String> headers = new LinkedHashMap<>();
headers.put("user-agent", USER_AGENT);
headers.put("referer", "https://ds.163.com/glive/");
headers.put("origin", "https://ds.163.com");
return headers;
}

private static Map<String, String> userAgentHeader() {
Map<String, String> headers = new LinkedHashMap<>();
headers.put("user-agent", USER_AGENT);
return headers;
}

// ------------------------------------------------------------------ categories / rooms

@Override
public List<LpCategory> getCategories() throws Exception {
JsonElement games = LpHttp.getJson("https://inf.ds.163.com/v1/web/game-center/basic/base-info-list/by-type?gameType=NETEASE", catalogHeaders());
JsonObject body = new JsonObject();
body.addProperty("id", CcCatalog.CONFIGURATION_ID);
JsonElement config = LpHttp.postJson("https://inf-act.ds.163.com/v1/act-web/pageConf/commonAppConfig", catalogHeaders(), body.toString(), "application/json");
return CcCatalog.parse(games, config);
}

@Override
public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
String game = category.areaId;
if (!GAME_ID.matcher(game == null? "": game).matches()) {
throw new Exception("CC official entries have no room feed");
}
Map<String, String> params = new LinkedHashMap<>();
params.put("format", "json");
params.put("tag_id", "0");
params.put("start", String.valueOf((page - 1) * pageSize));
params.put("size", String.valueOf(pageSize));
JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://cc.163.com/api/category/" + game + "/", params), userAgentHeader());
return parseLives(result, game, true);
}

@Override
public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
Map<String, String> params = new LinkedHashMap<>();
params.put("format", "json");
params.put("start", String.valueOf((page - 1) * pageSize));
params.put("size", String.valueOf(pageSize));
JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://cc.163.com/api/category/live/", params), null);
return parseLives(result, null, false);
}

private List<LpRoom> parseLives(JsonElement result, String expectedGame, boolean fromCategory) throws Exception {
JsonObject root = LpJson.obj(result);
JsonObject resultObj = LpJson.child(root, "result");
if (expectedGame!= null) {
String gametype = LpJson.str(resultObj, "gametype");
if (!expectedGame.equals(gametype)) throw new Exception("CC category response gametype mismatch");
}
JsonArray lives = LpJson.childArr(resultObj!= null? resultObj: root, "lives");
List<LpRoom> items = new ArrayList<>();
if (lives == null) return items;
if (lives.size() > 1000) throw new Exception("CC lives list is too large");
for (JsonElement itemEl: lives) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
String cuteid = LpJson.str(item, "cuteid");
if (!CUTE_ID.matcher(cuteid).matches()) continue;
LpRoom room = new LpRoom(cuteid, ID);
room.title = LpJson.str(item, "title");
room.cover = LpJson.str(item, "cover");
room.nick = LpJson.str(item, "nickname");
room.avatar = LpJson.str(item, "purl");
String gameName = LpJson.str(item, "game_name");
room.area =!gameName.isEmpty()? gameName: LpJson.str(item, "gamename");
if (!fromCategory) {
String gamename = LpJson.str(item, "gamename");
room.area =!gamename.isEmpty()? gamename: LpJson.str(item, "game_name");
}
int status = LpJson.intVal(item, "status", -1);
room.liveStatus = status == 1? LpStatus.LIVE: status == 0? LpStatus.OFFLINE: LpStatus.UNKNOWN;
room.status = status == 1;
if (room.title.startsWith("\u3010\u56de\u653e\u3011") && status == 1) room.liveStatus = LpStatus.REPLAY;
items.add(room);
}
return items;
}

// ------------------------------------------------------------------ detail

@Override
public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
String roomId = liveroom.roomId == null? "": liveroom.roomId;
Map<String, String> params = new LinkedHashMap<>();
params.put("anchor_ccid", roomId);
JsonElement livesResult = LpHttp.getJson(LpHttp.buildUrl("https://api.cc.163.com/v1/activitylives/anchor/lives", params), userAgentHeader());
JsonObject entry = LpJson.child(LpJson.child(LpJson.obj(livesResult), "data"), roomId);
String channelId = LpJson.str(entry, "channel_id");
if (channelId.isEmpty()) throw new Exception("CC room has no channel id");
Map<String, String> channelParams = new LinkedHashMap<>();
channelParams.put("channelids", channelId);
channelParams.put("anchor_ccid", roomId);
JsonElement channelResult = LpHttp.getJson(LpHttp.buildUrl("https://cc.163.com/live/channel/", channelParams), userAgentHeader());
JsonArray dataArr = LpJson.childArr(LpJson.obj(channelResult), "data");
JsonObject channel = dataArr!= null && dataArr.size() > 0? LpJson.obj(dataArr.get(0)): null;
if (channel == null) throw new Exception("CC channel response is empty");
LpRoom room = new LpRoom(LpJson.str(channel, "ccid").isEmpty()? roomId: LpJson.str(channel, "ccid"), ID);
room.area = LpJson.str(channel, "gamename");
room.title = LpJson.str(channel, "title");
room.nick = LpJson.str(channel, "nickname");
room.avatar = LpJson.str(channel, "purl");
room.introduction = LpJson.str(channel, "personal_label");
boolean live = LpJson.intVal(channel, "status", 0) == 1;
room.liveStatus = live? LpStatus.LIVE: LpStatus.OFFLINE;
room.status = live;
room.link = LpJson.str(channel, "m3u8");
room.userId = LpJson.str(channel, "cid");
JsonElement quickplay = LpJson.get(channel, "quickplay");
JsonElement streamList = LpJson.get(channel, "stream_list");
room.data = quickplay!= null &&!quickplay.isJsonNull()? quickplay: streamList;
applyAudience(room, channel);
return room;
}

private static void applyAudience(LpRoom room, JsonObject payload) {
String popularity = firstNumericText(
LpJson.str(payload, "webcc_visitor"),
LpJson.str(payload, "hot_score"),
LpJson.str(payload, "visitor"),
LpJson.str(payload, "total_visitor"));
String online = firstNumericText(
LpJson.str(payload, "vision_visitor"),
LpJson.str(payload, "online_num"));
room.popularity = popularity;
room.onlineViewers = online;
room.watching =!popularity.isEmpty()? popularity: online;
if (room.watching.isEmpty()) {
String follower = LpJson.str(payload, "follower_num");
if (!follower.isEmpty()) room.watching = follower;
}
room.followers = LpJson.str(payload, "follower_num");
}

private static String firstNumericText(String... candidates) {
for (String text: candidates) {
if (text == null) continue;
String value = text.trim();
if (!value.isEmpty() && value.matches(".*[0-9].*")) return value;
}
return "";
}

// ------------------------------------------------------------------ qualities

@Override
public List<LpQuality> getPlayQualities(LpRoom liveroom) {
List<LpQuality> qualities = new ArrayList<>();
JsonObject dataMap = LpJson.obj(liveroom.data instanceof JsonElement? (JsonElement) liveroom.data: null);
if (dataMap == null) return qualities;
boolean isLiveStream = LpJson.get(dataMap, "resolution") == null || LpJson.get(dataMap, "resolution").isJsonNull();
JsonObject qualityData = isLiveStream? dataMap: LpJson.child(dataMap, "resolution");
if (qualityData == null) return qualities;
List<String> keys = new ArrayList<>(qualityData.keySet());
for (String key: keys) {
JsonObject value = LpJson.child(qualityData, key);
if (value == null) continue;
JsonObject cdnMap = isLiveStream? LpJson.child(value, "CDN_FMT"): LpJson.child(value, "cdn");
if (cdnMap == null) continue;
List<String> preferred = new ArrayList<>();
List<String> others = new ArrayList<>();
for (Map.Entry<String, JsonElement> lineEntry: cdnMap.entrySet()) {
String lineValue = LpJson.str(lineEntry.getValue());
String url = isLiveStream && liveroom.link!= null &&!liveroom.link.isEmpty()
? resolveLiveCdnUrl(liveroom.link, lineValue)
: normalizeDirectUrl(lineValue);
if (!hasScheme(url)) continue;
String lineName = lineEntry.getKey().toLowerCase();
if (lineName.equals("hs") || lineName.equals("ks") || lineName.equals("ali") || lineName.equals("fws") || lineName.equals("wy")) {
if (!preferred.contains(url)) preferred.add(url);
} else if (!others.contains(url)) {
others.add(url);
}
}
List<String> lines = new ArrayList<>(preferred);
for (String url: others) if (!lines.contains(url)) lines.add(url);
if (lines.isEmpty()) continue;
int vbr = LpJson.intVal(value, "vbr", 0);
String reflected = REFLECT.getOrDefault(key.toLowerCase(), key);
qualities.add(new LpQuality(
LpQualityLabel.normalize(ID, reflected, key, vbr > 0? (long) vbr * 1000: null),
key,
qualitySort(key, vbr),
lines));
}
qualities.sort((a, b) -> Integer.compare(b.sort, a.sort));
return qualities;
}

private static int qualitySort(String key, int bitrateKbps) {
String normalized = key.toLowerCase();
int rank;
switch (normalized) {
case "blueray":
case "original":
case "origin":
case "source":
rank = 6;
break;
case "ultra":
rank = 5;
break;
case "high":
case "hd":
rank = 4;
break;
case "medium":
case "standard":
case "sd":
rank = 3;
break;
case "low":
case "ld":
rank = 2;
break;
default:
rank = 0;
}
return rank == 0? bitrateKbps: rank * 1000000 + Math.max(0, Math.min(bitrateKbps, 999999));
}

private static boolean hasScheme(String url) {
return url!= null && (url.startsWith("http://") || url.startsWith("https://"));
}

static String resolveLiveCdnUrl(String baseUrl, String value) {
String v = value == null? "": value;
if (v.startsWith("//")) return "https:" + v;
if (v.startsWith("http://") || v.startsWith("https://")) return v;
if (v.isEmpty()) return baseUrl;
String stripped = v.replaceAll("^[?&]+", "");
return baseUrl + (baseUrl.contains("?")? "&": "?") + stripped;
}

static String normalizeDirectUrl(String value) {
String v = value == null? "": value;
return v.startsWith("//")? "https:" + v: v;
}

@Override
public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) {
List<String> urls = new ArrayList<>();
if (quality.data instanceof List) {
for (Object item: (List<?>) quality.data) {
if (item == null) continue;
String url = item.toString().trim();
if (!url.isEmpty()) urls.add(url);
}
}
return LpPlayResolution.of(urls);
}

// ------------------------------------------------------------------ search

@Override
public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
int size = Math.max(1, Math.min(pageSize, 50));
Map<String, String> params = new LinkedHashMap<>();
params.put("query", keyword);
params.put("size", String.valueOf(size));
params.put("page", String.valueOf(page));
JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://cc.163.com/search/anchor", params), userAgentHeader());
JsonArray anchors = LpJson.childArr(LpJson.child(LpJson.obj(result), "webcc_anchor"), "result");
List<LpRoom> items = new ArrayList<>();
if (anchors == null) return items;
for (JsonElement itemEl: anchors) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
String cuteid = LpJson.str(item, "cuteid");
if (cuteid.isEmpty()) continue;
LpRoom room = new LpRoom(cuteid, ID);
room.title = LpJson.str(item, "title");
room.cover = LpJson.str(item, "portrait");
room.avatar = room.cover;
room.nick = LpJson.str(item, "nickname");
String gamename = LpJson.str(item, "gamename");
room.area =!gamename.isEmpty()? gamename: LpJson.str(item, "game_name");
int status = LpJson.intVal(item, "status", -1);
room.liveStatus = status == 1? LpStatus.LIVE: status == 0? LpStatus.OFFLINE: LpStatus.UNKNOWN;
room.status = status == 1;
room.watching = LpJson.str(item, "follower_num");
room.followers = room.watching;
items.add(room);
}
return items;
}

@Override
public LpDanmaku createDanmaku() {
return new EmptyDanmaku();
}
}
