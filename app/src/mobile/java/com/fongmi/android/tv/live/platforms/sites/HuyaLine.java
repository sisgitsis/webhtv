package com.fongmi.android.tv.live.platforms.sites;

/** Port of pure_live's HuyaLineModel. */
public class HuyaLine {

    public static final int TYPE_FLV = 0;
    public static final int TYPE_HLS = 1;

    public final String line;
    public final int lineType;
    public final String flvAntiCode;
    public final String hlsAntiCode;
    public final String streamName;
    public final String cdnType;
    public final long presenterUid;

    public HuyaLine(String line, int lineType, String flvAntiCode, String hlsAntiCode, String streamName, String cdnType, long presenterUid) {
        this.line = line;
        this.lineType = lineType;
        this.flvAntiCode = flvAntiCode;
        this.hlsAntiCode = hlsAntiCode;
        this.streamName = streamName;
        this.cdnType = cdnType;
        this.presenterUid = presenterUid;
    }
}
