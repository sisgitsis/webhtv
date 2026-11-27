package com.fongmi.android.tv.live.platforms;

import java.util.HashMap;
import java.util.Map;

/**
 * Mirrors the fields of pure_live's LiveRoom (lib/core/models/live_room.dart)
 * that the batch-1 adapters actually populate. {@link #data} and
 * {@link #danmakuData} are the adapters' opaque payload slots, exactly like
 * the Dart model.
 */
public class LpRoom {

    public String roomId;
    public String userId;
    public String link;
    public String title;
    public String nick;
    public String avatar;
    public String cover;
    public String area;
    /** Display audience text as reported by the platform (popularity or viewers, per adapter). */
    public String watching;
    public String popularity;
    public String onlineViewers;
    public String totalViewers;
    public String followers;
    public String introduction;
    public String platform;
    public boolean status;
    public LpStatus liveStatus = LpStatus.UNKNOWN;
    public boolean isRecord;
    /** Adapter playback payload (e.g. huya lines/bitrates, douyin stream_url, cc quickplay). */
    public Object data;
    /** Adapter danmaku argument object, consumed by the site's danmaku implementation. */
    public Object danmakuData;
    public Map<String, String> httpHeaders;

    public LpRoom() {
    }

    public LpRoom(String roomId, String platform) {
        this.roomId = roomId;
        this.platform = platform;
    }

    public boolean isLiveNow() {
        return liveStatus == LpStatus.LIVE;
    }

    public Map<String, String> headersOrEmpty() {
        return httpHeaders == null ? new HashMap<>() : httpHeaders;
    }

    /** pure_live: LiveRoom.parseAudienceNumber — parses "1.2万" / "3.4k" style counts. */
    public static long parseAudienceNumber(String value) {
        if (value == null) return 0;
        String text = value.trim().toLowerCase().replace(",", "").replace("，", "");
        if (text.isEmpty()) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("([0-9]+(?:\\.[0-9]+)?)\\s*(亿|万|千|[kwm])?").matcher(text);
        if (!m.find()) return 0;
        double number;
        try {
            number = Double.parseDouble(m.group(1));
        } catch (Exception e) {
            return 0;
        }
        String unit = m.group(2);
        long multiplier = 1;
        if ("亿".equals(unit)) multiplier = 100000000L;
        else if ("万".equals(unit) || "w".equals(unit)) multiplier = 10000L;
        else if ("千".equals(unit) || "k".equals(unit)) multiplier = 1000L;
        else if ("m".equals(unit)) multiplier = 1000000L;
        return Math.round(number * multiplier);
    }
}
