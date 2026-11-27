package com.fongmi.android.tv.live.platforms.sites;

import java.util.List;

/** Port of pure_live's DouyuPlayData: a rate code plus the CDN codes to resolve it against. */
public class DouyuPlayData {

    public final int rate;
    public final List<String> cdns;

    public DouyuPlayData(int rate, List<String> cdns) {
        this.rate = rate;
        this.cdns = cdns;
    }
}
