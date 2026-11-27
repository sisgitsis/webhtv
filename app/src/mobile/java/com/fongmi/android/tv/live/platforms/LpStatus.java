package com.fongmi.android.tv.live.platforms;

/**
 * Mirrors pure_live's LiveStatus enum (lib/core/models/live_room.dart).
 */
public enum LpStatus {
    LIVE,
    OFFLINE,
    REPLAY,
    UNKNOWN,
    BANNED,
    CAROUSEL
}
