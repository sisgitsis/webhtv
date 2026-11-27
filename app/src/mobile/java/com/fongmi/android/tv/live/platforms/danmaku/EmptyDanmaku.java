package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;

/** Port of pure_live's EmptyDanmaku (used by cc and IPTV): never emits messages. */
public class EmptyDanmaku implements LpDanmaku {

    @Override
    public void start(Object args, Callback callback) {
        // Intentionally no connection and no messages, matching pure_live.
    }

    @Override
    public void stop() {
    }
}
