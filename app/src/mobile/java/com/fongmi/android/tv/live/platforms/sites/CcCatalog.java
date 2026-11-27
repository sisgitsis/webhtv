package com.fongmi.android.tv.live.platforms.sites;

import com.fongmi.android.tv.live.platforms.LpArea;
import com.fongmi.android.tv.live.platforms.LpCategory;
import com.fongmi.android.tv.live.platforms.LpJson;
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
 * Port of pure_live's CCCatalog (cc_catalog.dart): joins the game-center
 * base-info list with the app page configuration into up to two category
 * groups (直播分类 / 官方房间/专题）. The Dart code validates strictly and
 * throws on malformed payloads; this port keeps the same checks.
 */
public final class CcCatalog {

    static final String CONFIGURATION_ID = "67b32cdd1801fc391a6c2657";
    private static final Pattern CATEGORY_PATH = Pattern.compile("^/n/ds_category/([1-9][0-9]{0,15})/$");
    private static final Pattern OFFICIAL_PATH = Pattern.compile("^/([1-9][0-9]{0,15})/$");

    private CcCatalog() {
    }

    private static class GameMeta {
        String name = "";
        String icon = "";
    }

    public static List<LpCategory> parse(JsonElement gamesPayload, JsonElement configPayload) throws Exception {
        JsonObject gamesEnvelope = envelope(gamesPayload);
        JsonArray gamesList = LpJson.childArr(gamesEnvelope, "result");
        Map<String, GameMeta> metadata = new LinkedHashMap<>();
        if (gamesList != null) {
            if (gamesList.size() > 2000) throw new Exception("CC game list is too large");
            for (JsonElement gameEl : gamesList) {
                JsonObject game = LpJson.obj(gameEl);
                if (game == null) continue;
                String appKey = LpJson.str(game, "appKey");
                if (appKey.isEmpty() || appKey.length() > 64) continue;
                if (metadata.containsKey(appKey)) throw new Exception("CC game list has a duplicate appKey");
                GameMeta meta = new GameMeta();
                meta.name = LpJson.str(game, "name");
                meta.icon = LpJson.str(game, "icon");
                metadata.put(appKey, meta);
            }
        }
        JsonObject configEnvelope = envelope(configPayload);
        JsonElement resultEl = LpJson.get(configEnvelope, "result");
        JsonObject config = LpJson.obj(resultEl);
        if (config == null) return new ArrayList<>();
        if (!CONFIGURATION_ID.equals(LpJson.str(config, "id"))) throw new Exception("CC configuration id mismatch");
        if (LpJson.boolVal(config, "hidden", false)) return new ArrayList<>();
        JsonArray itemList = LpJson.childArr(config, "itemList");
        List<JsonObject> groups = new ArrayList<>();
        if (itemList != null) {
            for (JsonElement itemEl : itemList) {
                JsonObject item = LpJson.obj(itemEl);
                if (item != null && "直播入口列表".equals(LpJson.str(item, "name"))) groups.add(item);
            }
        }
        if (groups.size() != 1) throw new Exception("CC configuration must contain exactly one 直播入口列表");
        JsonObject group = groups.get(0);
        if (LpJson.boolVal(group, "hidden", false)) return new ArrayList<>();
        JsonArray entries = LpJson.childArr(group, "itemList");
        LpCategory liveCategory = new LpCategory("1", "直播分类");
        LpCategory officialCategory = new LpCategory("official", "官方房间/专题");
        java.util.Set<String> identities = new java.util.HashSet<>();
        if (entries != null) {
            if (entries.size() > 256) throw new Exception("CC category list is too large");
            for (JsonElement entryEl : entries) {
                JsonObject entry = LpJson.obj(entryEl);
                if (entry == null) continue;
                if (LpJson.boolVal(entry, "hidden", false)) continue;
                String key = LpJson.str(entry, "name");
                GameMeta game = metadata.get(key);
                if (game == null) throw new Exception("CC category references an unknown game: " + key);
                String url = LpJson.str(entry, "content");
                if (url.length() > 2048 || !url.startsWith("https://")) throw new Exception("CC category url is invalid");
                java.net.URI uri;
                try {
                    uri = java.net.URI.create(url);
                } catch (Exception e) {
                    throw new Exception("CC category url is invalid");
                }
                if (!"cc.163.com".equals(uri.getHost()) || uri.getUserInfo() != null || uri.getPort() != -1 || uri.getFragment() != null) {
                    throw new Exception("CC category url host is invalid");
                }
                String path = uri.getPath() == null ? "" : uri.getPath();
                Matcher categoryMatcher = CATEGORY_PATH.matcher(path);
                Matcher officialMatcher = OFFICIAL_PATH.matcher(path);
                LpArea area;
                if (categoryMatcher.matches()) {
                    String gameId = categoryMatcher.group(1);
                    if (!identities.add("1:" + gameId)) throw new Exception("CC category identity is duplicated");
                    area = new LpArea(gameId, game.name, "1", validIcon(game.icon), CcSite.ID, "直播分类");
                    liveCategory.children.add(area);
                } else if (officialMatcher.matches()) {
                    String officialId = "official:" + officialMatcher.group(1);
                    if (!identities.add(officialId)) throw new Exception("CC category identity is duplicated");
                    area = new LpArea(officialId, game.name, "official", validIcon(game.icon), CcSite.ID, "官方房间/专题");
                    officialCategory.children.add(area);
                } else {
                    throw new Exception("CC category url path is not recognized");
                }
            }
        }
        List<LpCategory> categories = new ArrayList<>();
        if (!liveCategory.children.isEmpty()) categories.add(liveCategory);
        if (!officialCategory.children.isEmpty()) categories.add(officialCategory);
        return categories;
    }

    private static JsonObject envelope(JsonElement payload) throws Exception {
        JsonObject obj = LpJson.obj(payload);
        if (obj == null || LpJson.intVal(obj, "code", -1) != 200) {
            throw new Exception("CC catalog request was rejected");
        }
        return obj;
    }

    private static String validIcon(String icon) {
        if (icon == null || icon.length() > 2048 || !icon.startsWith("https://")) return "";
        try {
            java.net.URI uri = java.net.URI.create(icon);
            if (uri.getHost() == null || uri.getHost().isEmpty() || uri.getUserInfo() != null) return "";
        } catch (Exception e) {
            return "";
        }
        return icon;
    }
}
