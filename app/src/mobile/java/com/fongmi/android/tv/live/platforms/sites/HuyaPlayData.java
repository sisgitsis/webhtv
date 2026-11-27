package com.fongmi.android.tv.live.platforms.sites;

import java.util.List;

/** Port of the playback half of pure_live's HuyaUrlDataModel, plus a quality's bitrate. */
public class HuyaPlayData {

    public final List<HuyaLine> lines;
    public final int bitRate;

    public HuyaPlayData(List<HuyaLine> lines, int bitRate) {
        this.lines = lines;
        this.bitRate = bitRate;
    }
}
