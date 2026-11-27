package com.fongmi.android.tv.live.platforms.sites;

/** Port of pure_live's KuaishouDanmakuArgs (emote table dropped: no emote rendering in LpDanmakuMessage). */
public class KuaishouDanmakuArgs {

    public final String liveStreamId;
    public final String cookie;

    public KuaishouDanmakuArgs(String liveStreamId, String cookie) {
        this.liveStreamId = liveStreamId;
        this.cookie = cookie;
    }
}
