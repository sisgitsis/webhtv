package com.fongmi.android.tv.live.platforms;

/**
 * Mirrors pure_live's LivePlayQuality (lib/core/models/live_play_quality.dart).
 * {@link #data} is the adapter's opaque payload used to resolve play URLs.
 */
public class LpQuality {

    public String quality;
    public Object id;
    public int sort;
    public Object data;

    public LpQuality(String quality, Object id, int sort, Object data) {
        this.quality = quality;
        this.id = id;
        this.sort = sort;
        this.data = data;
    }

    /** pure_live: selectionId = id ?? quality. */
    public Object selectionId() {
        return id != null ? id : quality;
    }
}
