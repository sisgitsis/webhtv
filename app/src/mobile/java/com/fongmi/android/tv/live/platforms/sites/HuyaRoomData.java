package com.fongmi.android.tv.live.platforms.sites;

import java.util.List;

/** Port of pure_live's HuyaUrlDataModel (playback-relevant fields only). */
public class HuyaRoomData {

    public static class BitRate {
        public final String name;
        public final int bitRate;

        public BitRate(String name, int bitRate) {
            this.name = name;
            this.bitRate = bitRate;
        }
    }

    public final List<HuyaLine> lines;
    public final List<BitRate> bitRates;

    public HuyaRoomData(List<HuyaLine> lines, List<BitRate> bitRates) {
        this.lines = lines;
        this.bitRates = bitRates;
    }
}
