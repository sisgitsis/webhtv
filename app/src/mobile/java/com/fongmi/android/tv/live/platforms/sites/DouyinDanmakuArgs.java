package com.fongmi.android.tv.live.platforms.sites;

/** Port of pure_live's DouyinDanmakuArgs. */
public class DouyinDanmakuArgs {

    public final String webRid;
    public final String roomId;
    public final String userUniqueId;
    public final String cookie;

    public DouyinDanmakuArgs(String webRid, String roomId, String userUniqueId, String cookie) {
        this.webRid = webRid;
        this.roomId = roomId;
        this.userUniqueId = userUniqueId;
        this.cookie = cookie;
    }
}
