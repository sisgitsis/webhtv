package com.fongmi.android.tv.live.platforms;

import com.fongmi.android.tv.live.platforms.sites.BilibiliSite;
import com.fongmi.android.tv.live.platforms.sites.CcSite;
import com.fongmi.android.tv.live.platforms.sites.DouyinSite;
import com.fongmi.android.tv.live.platforms.sites.DouyuSite;
import com.fongmi.android.tv.live.platforms.sites.HuyaSite;
import com.fongmi.android.tv.live.platforms.sites.KuaishouSite;
import com.fongmi.android.tv.live.platforms.sites.YySite;

import java.util.Arrays;
import java.util.List;

/** Registry of the batch-1 live platforms (pure_live Sites equivalent). */
public final class LpSites {

    private static final List<LpSite> SITES = Arrays.asList(
            new BilibiliSite(),
            new DouyuSite(),
            new HuyaSite(),
            new DouyinSite(),
            new KuaishouSite(),
            new YySite(),
            new CcSite());

    private LpSites() {
    }

    public static List<LpSite> all() {
        return SITES;
    }

    public static LpSite get(String id) {
        if (id == null) return null;
        for (LpSite site : SITES) if (site.id().equals(id)) return site;
        return null;
    }
}
