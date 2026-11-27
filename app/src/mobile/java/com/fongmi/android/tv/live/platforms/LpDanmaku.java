package com.fongmi.android.tv.live.platforms;

/**
 * Mirrors pure_live's LiveDanmaku (lib/shared/platforms/live_danmaku.dart):
 * start(args) with the site's danmakuData object, stop(), and the
 * onMessage/onReady/onReconnect/onClose callbacks.
 */
public interface LpDanmaku {

    interface Callback {
        void onMessage(LpDanmakuMessage message);

        default void onReady() {
        }

        default void onReconnect(String message) {
        }

        default void onClose(String message) {
        }
    }

    void start(Object args, Callback callback);

    void stop();
}
