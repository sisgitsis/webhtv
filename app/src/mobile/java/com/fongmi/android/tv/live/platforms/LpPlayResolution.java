package com.fongmi.android.tv.live.platforms;

import java.util.ArrayList;
import java.util.List;

/**
 * Mirrors pure_live's LivePlayUrlResolution: the resolved URLs plus the
 * quality payload the server actually acknowledged (guests can be silently
 * downgraded, e.g. bilibili/douyu), so the UI can keep its selection honest.
 */
public class LpPlayResolution {

    public final List<String> urls;
    public final Object appliedQualityData;

    public LpPlayResolution(List<String> urls, Object appliedQualityData) {
        this.urls = urls == null ? new ArrayList<>() : urls;
        this.appliedQualityData = appliedQualityData;
    }

    public static LpPlayResolution of(List<String> urls) {
        return new LpPlayResolution(urls, null);
    }
}
