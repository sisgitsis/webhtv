package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.sites.KuaishouDanmakuArgs;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Port of pure_live's KuaishouDanmaku (kuaishou_danmaku.dart): HTTP polling
 * of the mobile live feed (the feed itself is the liveness probe, so there
 * is no separate heartbeat). One-shot polls are chained — the next poll is
 * scheduled only after the previous one finishes — with bounded reconnect
 * backoff (max 8 failures).
 */
public class KuaishouDanmaku implements LpDanmaku {

    private static final String[] FEED_URLS = {
            "https://livev.m.chenzhongtech.com/wap/live/feed",
            "https://m.gifshow.com/wap/live/feed"
    };
    private static final String FEED_UA = "Mozilla/5.0 (Linux; Android 16; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/139.0 Mobile Safari/537.36";

    private KuaishouDanmakuArgs args;
    private Callback callback;
    private ScheduledExecutorService executor;
    private volatile boolean stopped;
    private String cursor = "";
    private int attempts;
    private boolean readyFired;

    @Override
    public void start(Object danmakuArgs, Callback callback) {
        stop();
        stopped = false;
        cursor = "";
        attempts = 0;
        readyFired = false;
        if (danmakuArgs instanceof KuaishouDanmakuArgs) {
            this.args = (KuaishouDanmakuArgs) danmakuArgs;
        } else {
            this.args = new KuaishouDanmakuArgs(danmakuArgs == null ? "" : danmakuArgs.toString(), "");
        }
        this.callback = callback;
        if (args.liveStreamId == null || args.liveStreamId.trim().isEmpty()) {
            if (callback != null) callback.onClose("快手弹幕参数缺失");
            return;
        }
        executor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "lp-kuaishou-danmaku");
            thread.setDaemon(true);
            return thread;
        });
        initialPoll(0);
    }

    private void initialPoll(int attempt) {
        if (stopped || executor == null) return;
        executor.execute(() -> {
            try {
                long delaySeconds = pollOnce();
                attempts = 0;
                scheduleNext(delaySeconds);
            } catch (Exception e) {
                if (attempt < 2 && !stopped) {
                    long delayMs = attempt == 0 ? 600 : 1400;
                    executor.schedule(() -> initialPoll(attempt + 1), delayMs, TimeUnit.MILLISECONDS);
                } else {
                    handleFailure();
                }
            }
        });
    }

    private void scheduleNext(long delaySeconds) {
        if (stopped || executor == null) return;
        executor.schedule(() -> {
            try {
                long next = pollOnce();
                attempts = 0;
                scheduleNext(next);
            } catch (Exception e) {
                handleFailure();
            }
        }, Math.max(1, delaySeconds), TimeUnit.SECONDS);
    }

    private void handleFailure() {
        if (stopped) return;
        attempts++;
        if (attempts > 8) {
            Callback cb = callback;
            stop();
            if (cb != null) cb.onClose("服务器连接失败：快手弹幕重连超过最大次数");
            return;
        }
        if (attempts == 1 && callback != null) callback.onReconnect("与服务器断开连接，正在尝试重连");
        long delaySeconds = 1L << Math.min(attempts - 1, 3);
        scheduleNext(delaySeconds);
    }

    /** Returns the delay (seconds) until the next poll. */
    private long pollOnce() throws Exception {
        Exception lastError = null;
        for (String feedUrl : FEED_URLS) {
            try {
                Map<String, String> params = new LinkedHashMap<>();
                params.put("liveStreamId", args.liveStreamId);
                if (!cursor.isEmpty()) params.put("cursor", cursor);
                Map<String, String> headers = new LinkedHashMap<>();
                headers.put("User-Agent", FEED_UA);
                headers.put("Accept", "application/json, text/plain, */*");
                headers.put("Referer", "https://livev.m.chenzhongtech.com/");
                if (args.cookie != null && !args.cookie.isEmpty()) headers.put("Cookie", args.cookie);
                JsonElement raw = LpHttp.getJson(LpHttp.buildUrl(feedUrl, params), headers);
                return parseFeed(raw);
            } catch (Exception e) {
                lastError = e;
            }
        }
        throw lastError != null ? lastError : new Exception("Kuaishou feed request failed");
    }

    private long parseFeed(JsonElement raw) throws Exception {
        JsonElement current = raw;
        for (int depth = 0; depth < 3; depth++) {
            if (current != null && current.isJsonPrimitive() && current.getAsJsonPrimitive().isString()) {
                current = LpJson.parseSafe(current.getAsString());
            } else {
                break;
            }
        }
        JsonObject payload = LpJson.obj(current);
        if (payload == null) throw new Exception("Kuaishou feed payload is not an object");
        JsonObject data = LpJson.child(payload, "data");
        if (data != null) payload = data;
        if (LpJson.intVal(payload, "result", -1) != 1) {
            throw new Exception("Kuaishou feed rejected the request");
        }
        String newCursor = LpJson.str(payload, "cursor");
        if (!newCursor.isEmpty()) cursor = newCursor;
        int pullSeconds = LpJson.intVal(payload, "pullCycleSeconds", 3);
        pullSeconds = Math.max(1, Math.min(pullSeconds, 10));
        if (!readyFired) {
            readyFired = true;
            if (callback != null) callback.onReady();
        }
        String watchingText = LpJson.str(payload, "currentWatchingCount").trim();
        if (!watchingText.isEmpty() && callback != null) {
            callback.onMessage(LpDanmakuMessage.online(LpRoom.parseAudienceNumber(watchingText)));
        }
        JsonArray feeds = LpJson.childArr(payload, "liveStreamFeeds");
        if (feeds != null && callback != null) {
            for (JsonElement feedEl : feeds) {
                JsonObject feed = LpJson.obj(feedEl);
                if (feed == null) continue;
                if (!"comment".equalsIgnoreCase(LpJson.str(feed, "type"))) continue;
                String content = LpJson.str(feed, "content").trim();
                if (content.isEmpty()) continue;
                JsonObject author = LpJson.child(feed, "author");
                String userName = LpJson.str(author, "userName").trim();
                callback.onMessage(LpDanmakuMessage.chat(userName.isEmpty() ? "快手用户" : userName, content, 0xFFFFFFFF));
            }
        }
        return pullSeconds;
    }

    @Override
    public void stop() {
        stopped = true;
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
        callback = null;
    }
}
