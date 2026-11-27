package com.fongmi.android.tv.live.platforms;

import android.os.SystemClock;

/**
 * Mirrors pure_live's LiveMessage (lib/core/models/live_message.dart),
 * reduced to what the danmaku renderer consumes.
 */
public class LpDanmakuMessage {

    public enum Type {
        CHAT,
        ONLINE,
        SUPER_CHAT
    }

    public final Type type;
    public final String text;
    public final String userName;
    public final int colorArgb;
    /** ONLINE messages only: the audience value (viewers or popularity, per platform). */
    public final long onlineValue;
    public final long receivedAtMs;

    private LpDanmakuMessage(Type type, String text, String userName, int colorArgb, long onlineValue) {
        this.type = type;
        this.text = text == null ? "" : text;
        this.userName = userName == null ? "" : userName;
        this.colorArgb = colorArgb;
        this.onlineValue = onlineValue;
        this.receivedAtMs = SystemClock.elapsedRealtime();
    }

    public static LpDanmakuMessage chat(String userName, String text, int colorArgb) {
        return new LpDanmakuMessage(Type.CHAT, text, userName, colorArgb, 0);
    }

    public static LpDanmakuMessage chat(String userName, String text) {
        return chat(userName, text, 0xFFFFFFFF);
    }

    public static LpDanmakuMessage superChat(String userName, String text, int colorArgb) {
        return new LpDanmakuMessage(Type.SUPER_CHAT, text, userName, colorArgb, 0);
    }

    public static LpDanmakuMessage online(long value) {
        return new LpDanmakuMessage(Type.ONLINE, "", "", 0xFFFFFFFF, value);
    }
}
