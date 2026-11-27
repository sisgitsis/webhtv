package com.fongmi.android.tv.live.platforms.sites;

import java.util.List;
import java.util.Map;

/**
 * Port of BiliBiliDanmakuArgs (pure_live bilibili_danmaku.dart). The refresher
 * re-runs the site's getDanmuInfo discovery when the websocket auth is
 * rejected, mirroring the Dart refresh callback.
 */
public class BilibiliDanmakuArgs {

    public interface Refresher {
        BilibiliDanmakuArgs refresh() throws Exception;
    }

    public final long roomId;
    public final long uid;
    public final String token;
    public final List<String> serverUrls;
    public final String buvid;
    public final String cookie;
    public final Map<String, String> headers;
    public final Refresher refresher;

    public BilibiliDanmakuArgs(long roomId, long uid, String token, List<String> serverUrls, String buvid, String cookie, Map<String, String> headers, Refresher refresher) {
        this.roomId = roomId;
        this.uid = uid;
        this.token = token;
        this.serverUrls = serverUrls;
        this.buvid = buvid;
        this.cookie = cookie;
        this.headers = headers;
        this.refresher = refresher;
    }
}
