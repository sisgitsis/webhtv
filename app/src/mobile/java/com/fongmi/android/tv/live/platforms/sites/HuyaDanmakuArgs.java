package com.fongmi.android.tv.live.platforms.sites;

/** Port of pure_live's HuyaDanmakuArgs. */
public class HuyaDanmakuArgs {

    public final long uid;
    public final long topSid;
    public final long subSid;

    public HuyaDanmakuArgs(long uid, long topSid, long subSid) {
        this.uid = uid;
        this.topSid = topSid;
        this.subSid = subSid;
    }
}
