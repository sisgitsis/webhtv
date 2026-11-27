package com.fongmi.android.tv.live.platforms;

import java.util.List;

/**
 * Java mirror of pure_live's LiveSite contract
 * (lib/shared/platforms/live_site.dart). All methods are blocking and must be
 * called off the UI thread; adapters are stateless apart from small session
 * caches (cookies, signing keys) exactly like the Dart originals.
 */
public interface LpSite {

    String id();

    String name();

    /** pure_live: getCategores(page, pageSize) — the page arguments are unused by batch-1 sites. */
    List<LpCategory> getCategories() throws Exception;

    /** pure_live: getCategoryRooms(category, page, pageSize). */
    List<LpRoom> getCategoryRooms(LpArea area, int page, int pageSize) throws Exception;

    /** pure_live: getRecommendRooms(page, pageSize). */
    List<LpRoom> getRecommendRooms(int page, int pageSize) throws Exception;

    /** pure_live: searchRooms(keyword, page, pageSize). */
    List<LpRoom> searchRooms(String keyword, int page, int pageSize) throws Exception;

    /** pure_live: getRoomDetail(room) — returns a fresh room carrying data + danmakuData. */
    LpRoom getRoomDetail(LpRoom room) throws Exception;

    /** pure_live: getPlayQualites(liveroom). */
    List<LpQuality> getPlayQualities(LpRoom room) throws Exception;

    /** pure_live: getPlayUrls / resolvePlayUrlsRaw combined. */
    LpPlayResolution getPlayUrls(LpRoom room, LpQuality quality) throws Exception;

    /** pure_live: getDanmaku(). */
    LpDanmaku createDanmaku();
}
