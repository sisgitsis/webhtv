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
import com.fongmi.android.tv.live.platforms.danmaku.DouyuDanmaku;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
* Port of pure_live's DouyuSite (douyu_site.dart), guest mode (see DouyuSign).
*/
public class DouyuSite implements LpSite {

public static final String ID = "douyu";

@Override
public String id() {
return ID;
}

@Override
public String name() {
return "斗鱼直播";
}

@Override
public List<LpCategory> getCategories() throws Exception {
JsonElement result = LpHttp.getJson("https://m.douyu.com/api/cate/list", null);
JsonObject data = LpJson.child(LpJson.obj(result), "data");
List<LpCategory> categories = new ArrayList<>();
JsonArray cate2 = LpJson.childArr(data, "cate2Info");
JsonArray cate1 = LpJson.childArr(data, "cate1Info");
if (cate1 == null) return categories;
for (JsonElement itemEl: cate1) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
String cate1Id = LpJson.str(item, "cate1Id");
LpCategory category = new LpCategory(cate1Id, LpJson.str(item, "cate1Name"));
if (cate2!= null) {
for (JsonElement subEl: cate2) {
JsonObject sub = LpJson.obj(subEl);
if (sub == null) continue;
if (!LpJson.str(sub, "cate1Id").equals(cate1Id)) continue;
category.children.add(new LpArea(
LpJson.str(sub, "cate2Id"),
LpJson.str(sub, "cate2Name"),
cate1Id,
areaPicture(sub),
ID,
category.name));
}
}
categories.add(category);
}
categories.sort((a, b) -> Integer.compare(parseIntOr(a.id, 0), parseIntOr(b.id, 0)));
return categories;
}

private static int parseIntOr(String text, int fallback) {
try {
return Integer.parseInt(text.trim());
} catch (Exception e) {
return fallback;
}
}

private static String areaPicture(JsonObject area) {
for (String key: new String[]{"icon", "smallIcon", "pic"}) {
String url = LpJson.normalizeImageUrl(LpJson.str(area, key));
if (!url.isEmpty()) return url;
}
return "";
}

@Override
public List<LpRoom> getCategoryRooms(LpArea category, int page, int pageSize) throws Exception {
JsonElement result = LpHttp.getJson("https://www.douyu.com/gapi/rkc/directory/mixList/2_" + category.areaId + "/" + page, null);
return parseRoomList(result, true);
}

@Override
public List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception {
JsonElement result = LpHttp.getJson("https://www.douyu.com/japi/weblist/apinc/allpage/6/" + page, null);
return parseRoomList(result, false);
}

private List<LpRoom> parseRoomList(JsonElement result, boolean expandAvatar) {
List<LpRoom> items = new ArrayList<>();
JsonArray rl = LpJson.childArr(LpJson.child(LpJson.obj(result), "data"), "rl");
if (rl == null) return items;
for (JsonElement itemEl: rl) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
if (LpJson.intVal(item, "type", 0)!= 1) continue;
LpRoom room = new LpRoom(LpJson.str(item, "rid"), ID);
room.cover = LpJson.str(item, "rs16");
room.watching = LpJson.str(item, "ol");
room.popularity = room.watching;
room.title = LpJson.str(item, "rn");
room.nick = LpJson.str(item, "nn");
room.area = LpJson.str(item, "c2name");
room.liveStatus = LpStatus.LIVE;
room.status = true;
String av = LpJson.str(item, "av");
room.avatar = expandAvatar
? (av.isEmpty()? "": "https://apic.douyucdn.cn/upload/" + av + "_middle.jpg")
: av;
items.add(room);
}
return items;
}

// ------------------------------------------------------------------ detail

@Override
public LpRoom getRoomDetail(LpRoom liveroom) throws Exception {
String roomId = liveroom.roomId == null? "": liveroom.roomId;
Map<String, String> header = new LinkedHashMap<>();
header.put("referer", "https://www.douyu.com/" + roomId);
header.put("user-agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/114.0.0.0 Safari/537.36 Edg/114.0.1823.43");
JsonElement result = LpHttp.getJson("https://www.douyu.com/betard/" + roomId, header);
JsonElement decoded = LpJson.decodePossiblyString(result);
JsonObject roomInfo = LpJson.child(LpJson.obj(decoded), "room");
if (roomInfo == null) throw new Exception("Douyu room detail is missing the room object");
return buildRoom(roomInfo, roomId);
}

private LpRoom buildRoom(JsonObject roomInfo, String roomId) {
boolean live = isLiveRoomPayload(roomInfo);
boolean replay = LpJson.intVal(roomInfo, "videoLoop", 0) == 1;
LpRoom room = new LpRoom(LpJson.str(roomInfo, "room_id"), ID);
room.cover = LpJson.str(roomInfo, "room_pic");
JsonObject bizAll = LpJson.child(roomInfo, "room_biz_all");
room.watching = LpJson.str(bizAll, "hot");
room.popularity = room.watching;
room.title = LpJson.str(roomInfo, "room_name");
room.nick = LpJson.str(roomInfo, "owner_name");
room.avatar = LpJson.str(roomInfo, "owner_avatar");
room.introduction = LpJson.str(roomInfo, "show_details");
room.area = LpJson.str(roomInfo, "second_lvl_name");
room.liveStatus = live? LpStatus.LIVE: LpStatus.OFFLINE;
room.status = live;
room.isRecord = replay;
room.danmakuData = LpJson.str(roomInfo, "room_id");
room.link = "https://www.douyu.com/" + roomId;
return room;
}

private static boolean isLiveRoomPayload(JsonObject roomInfo) {
return LpJson.intVal(roomInfo, "show_status", 0) == 1
&& LpJson.intVal(roomInfo, "videoLoop", 0)!= 1
&&!LpJson.str(roomInfo, "room_name").startsWith("\u3010\u56de\u653e\u3011");
}

// ------------------------------------------------------------------ playback

private JsonObject requestPlayData(String roomId, int rate, String cdn) throws Exception {
if (roomId == null || roomId.trim().isEmpty()) throw new Exception("room id is empty");
Exception lastError = null;
for (int attempt = 0; attempt < 2; attempt++) {
try {
Map<String, String> sign = DouyuSign.sign(roomId, rate, cdn, attempt > 0);
JsonElement result = LpHttp.postForm("https://www.douyu.com/lapi/live/getH5PlayV1/" + roomId, DouyuSign.requestHeaders(roomId), sign);
return parsePlayResponse(result);
} catch (Exception e) {
lastError = e;
}
}
throw new Exception("H5 play request failed after retry", lastError);
}

private static JsonObject parsePlayResponse(JsonElement response) throws Exception {
JsonObject root = LpJson.obj(response);
if (root == null) throw new Exception("H5 play response is not an object");
int errorCode = LpJson.intVal(root, "error", LpJson.intVal(root, "code", -1));
if (errorCode!= 0) {
String message = LpJson.str(root, "msg").trim();
throw new Exception("H5 play API error " + errorCode + (message.isEmpty()? "": ": " + message));
}
JsonObject data = LpJson.child(root, "data");
if (data == null) throw new Exception("H5 play response is missing data");
return data;
}

private static List<String> parseCdnCodes(JsonObject data) {
List<String> result = new ArrayList<>();
JsonArray rawCdns = LpJson.childArr(data, "cdnsWithName");
if (rawCdns!= null) {
for (JsonElement itemEl: rawCdns) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
String code = LpJson.str(item, "cdn").trim();
if (!code.isEmpty() &&!result.contains(code)) result.add(code);
}
}
String current = LpJson.str(data, "rtmp_cdn").trim();
if (!current.isEmpty() &&!result.contains(current)) result.add(0, current);
if (result.isEmpty()) result.add("");
return result;
}

@Override
public List<LpQuality> getPlayQualities(LpRoom liveroom) throws Exception {
JsonObject playData = requestPlayData(liveroom.roomId, -1, "");
List<String> cdns = parseCdnCodes(playData);
cdns.sort((a, b) -> {
boolean aScdn = a.startsWith("scdn");
boolean bScdn = b.startsWith("scdn");
if (aScdn &&!bScdn) return 1;
if (!aScdn && bScdn) return -1;
return 0;
});
List<LpQuality> qualities = new ArrayList<>();
JsonArray rates = LpJson.childArr(playData, "multirates");
List<JsonObject> rateItems = new ArrayList<>();
if (rates!= null) {
for (JsonElement itemEl: rates) {
JsonObject item = LpJson.obj(itemEl);
if (item!= null) rateItems.add(item);
}
}
for (int index = 0; index < rateItems.size(); index++) {
JsonObject item = rateItems.get(index);
JsonElement rateEl = LpJson.get(item, "rate");
if (rateEl == null) continue;
int rate = LpJson.intVal(rateEl, 0);
String name = LpJson.str(item, "name").trim();
boolean duplicate = false;
for (LpQuality q: qualities) if (q.selectionId() instanceof Number && ((Number) q.selectionId()).intValue() == rate) duplicate = true;
if (duplicate) continue;
qualities.add(new LpQuality(
LpQualityLabel.normalize(ID, name.isEmpty()? "": name, rate),
rate,
rateItems.size() - index,
new DouyuPlayData(rate, new ArrayList<>(cdns))));
}
if (qualities.isEmpty()) {
int rate = LpJson.intVal(playData, "rate", -1);
qualities.add(new LpQuality(
LpQualityLabel.normalize(ID, "default", rate),
rate,
1,
new DouyuPlayData(rate, new ArrayList<>(cdns))));
}
return qualities;
}

@Override
public LpPlayResolution getPlayUrls(LpRoom liveroom, LpQuality quality) throws Exception {
Object rawData = quality.data;
String roomId = liveroom.roomId == null? "": liveroom.roomId.trim();
if (!(rawData instanceof DouyuPlayData) || roomId.isEmpty()) return new LpPlayResolution(new ArrayList<>(), null);
DouyuPlayData data = (DouyuPlayData) rawData;
Map<Object, List<String>> urlsByRate = new LinkedHashMap<>();
Exception lastError = null;
for (String cdn: data.cdns) {
try {
LpPlayResolution resolution = resolvePlayUrl(roomId, data.rate, cdn);
if (resolution.urls.isEmpty()) continue;
List<String> urls = urlsByRate.computeIfAbsent(resolution.appliedQualityData, k -> new ArrayList<>());
for (String url: resolution.urls) if (!urls.contains(url)) urls.add(url);
} catch (Exception e) {
lastError = e;
}
}
if (urlsByRate.isEmpty()) {
if (lastError!= null) throw lastError;
return new LpPlayResolution(new ArrayList<>(), null);
}
Object appliedRate = urlsByRate.containsKey(data.rate)? data.rate: null;
if (appliedRate == null) {
for (Object key: urlsByRate.keySet()) {
if (key instanceof Integer) {
appliedRate = key;
break;
}
}
}
List<String> urls = urlsByRate.get(appliedRate);
return new LpPlayResolution(urls == null? new ArrayList<>(): urls, appliedRate);
}

private LpPlayResolution resolvePlayUrl(String roomId, int rate, String cdn) throws Exception {
JsonObject playData = requestPlayData(roomId, rate, cdn);
Integer appliedRate = null;
JsonElement rawRate = LpJson.get(playData, "rate");
if (rawRate!= null && rawRate.isJsonPrimitive() && rawRate.getAsJsonPrimitive().isNumber()) {
double value = rawRate.getAsNumber().doubleValue();
if (Double.isFinite(value) && value == Math.floor(value)) appliedRate = (int) value;
} else if (rawRate!= null) {
try {
appliedRate = Integer.parseInt(LpJson.str(rawRate).trim());
} catch (Exception ignored) {
}
}
String url = parsePlayUrl(playData);
if (url.contains("expire=300") && url.contains("fcdn=ws")) url = url + "&expire=0";
return new LpPlayResolution(new ArrayList<>(java.util.Collections.singletonList(url)), appliedRate!= null && appliedRate >= 0? appliedRate: null);
}

private static String parsePlayUrl(JsonObject data) throws Exception {
String live = LpJson.htmlUnescape(LpJson.str(data, "rtmp_live").trim());
if (isPlayableUrl(live)) return live;
for (String baseKey: new String[]{"rtmp_url", "flv_url"}) {
String base = LpJson.htmlUnescape(LpJson.str(data, baseKey).trim());
if (base.isEmpty() || live.isEmpty()) continue;
String combined = base.replaceAll("/+$", "") + "/" + live.replaceAll("^/+", "");
if (isPlayableUrl(combined)) return combined;
}
for (String key: new String[]{"player_1", "stream_url", "url"}) {
String value = LpJson.htmlUnescape(LpJson.str(data, key).trim());
if (isPlayableUrl(value)) return value;
}
String flvUrl = LpJson.htmlUnescape(LpJson.str(data, "flv_url").trim());
if (isDirectMediaUrl(flvUrl)) return flvUrl;
throw new Exception("H5 play response has no playable URL");
}

private static boolean isPlayableUrl(String value) {
if (value == null || value.isEmpty()) return false;
int schemeEnd = value.indexOf("://");
if (schemeEnd < 0) return false;
String scheme = value.substring(0, schemeEnd).toLowerCase();
if (!("http".equals(scheme) || "https".equals(scheme) || "rtmp".equals(scheme))) return false;
String rest = value.substring(schemeEnd + 3);
return!rest.isEmpty() &&!rest.startsWith("/");
}

private static boolean isDirectMediaUrl(String value) {
if (!isPlayableUrl(value)) return false;
String path = value;
int q = path.indexOf('?');
if (q >= 0) path = path.substring(0, q);
path = path.toLowerCase();
return path.endsWith(".flv") || path.endsWith(".m3u8") || path.endsWith(".mp4");
}

// ------------------------------------------------------------------ search

@Override
public List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception {
int effectivePageSize = Math.max(1, Math.min(pageSize, 50));
Map<String, String> headers = DouyuSign.requestHeaders("");
headers.put("referer", "https://www.douyu.com/search/");
Map<String, String> params = new LinkedHashMap<>();
params.put("kw", keyword);
params.put("page", String.valueOf(page));
params.put("pageSize", String.valueOf(effectivePageSize));
JsonElement result = LpHttp.getJson(LpHttp.buildUrl("https://www.douyu.com/japi/search/api/searchShow", params), headers);
JsonObject root = LpJson.obj(result);
if (LpJson.intVal(root, "error", 0)!= 0) throw new Exception(LpJson.str(root, "msg"));
List<LpRoom> items = new ArrayList<>();
JsonArray queryList = LpJson.childArr(LpJson.child(root, "data"), "relateShow");
if (queryList == null) return items;
for (JsonElement itemEl: queryList) {
JsonObject item = LpJson.obj(itemEl);
if (item == null) continue;
boolean liveStatus = LpJson.intVal(item, "isLive", 0) == 1;
int roomType = LpJson.intVal(item, "roomType", 0);
boolean isLive = liveStatus && roomType == 0;
LpRoom room = new LpRoom(LpJson.str(item, "rid"), ID);
room.title = LpJson.str(item, "roomName");
room.cover = LpJson.str(item, "roomSrc");
room.area = LpJson.str(item, "cateName");
room.avatar = LpJson.str(item, "avatar");
room.liveStatus = isLive? LpStatus.LIVE: LpStatus.OFFLINE;
room.status = isLive;
room.nick = LpJson.str(item, "nickName");
room.watching = LpJson.str(item, "hot");
room.popularity = room.watching;
items.add(room);
}
return items;
}

@Override
public LpDanmaku createDanmaku() {
return new DouyuDanmaku();
}
}
