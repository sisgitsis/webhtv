package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpWsClient;
import com.fongmi.android.tv.live.platforms.sites.YyDanmakuArgs;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Port of pure_live's YyDanmaku (yy_danmaku.dart): drives YyProtocol.Session
 * over wss://h5-sinchl.yy.com/websocket, 5s AP ping, 15s handshake timeout
 * with reconnect. (LpWsClient's inactivity watchdog is 90s where pure_live
 * uses 45s — see the step-2 report.)
 */
public class YyDanmaku implements LpDanmaku {

    private YyDanmakuArgs args;
    private Callback callback;
    private String uuid;
    private YyProtocol.Session session;
    private LpWsClient ws;
    private ScheduledExecutorService scheduler;
    private ScheduledFuture<?> handshakeTimer;
    private volatile boolean stopped;

    @Override
    public void start(Object danmakuArgs, Callback callback) {
        stop();
        stopped = false;
        if (!(danmakuArgs instanceof YyDanmakuArgs)) {
            if (callback != null) callback.onClose("YY弹幕参数缺失");
            return;
        }
        this.args = (YyDanmakuArgs) danmakuArgs;
        this.callback = callback;
        this.uuid = UUID.randomUUID().toString();
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "lp-yy-danmaku");
            thread.setDaemon(true);
            return thread;
        });
        connect();
    }

    private void connect() {
        if (stopped) return;
        session = new YyProtocol.Session(args.topSid, args.subSid, uuid);
        String url = "wss://h5-sinchl.yy.com/websocket?appid=yymwebh5&version=3.2.10&uuid=" + uuid;
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/151.0.0.0 Safari/537.36");
        headers.put("Origin", "https://www.yy.com");
        ws = new LpWsClient(Collections.singletonList(url), headers, 5_000, new LpWsClient.Listener() {
            @Override
            public void onOpen() {
                // A fresh session per socket, like the Dart generation guard.
                session = new YyProtocol.Session(args.topSid, args.subSid, uuid);
                send(session.beginHandshake());
                startHandshakeTimer();
            }

            @Override
            public void onMessage(byte[] bytes) {
                handleBatch(session.consume(bytes));
            }

            @Override
            public void onMessage(String text) {
            }

            @Override
            public void onHeartbeatTick() {
                byte[] heartbeat = session.buildHeartbeat();
                if (heartbeat != null) send(heartbeat);
            }

            @Override
            public void onReconnecting(String reason) {
                cancelHandshakeTimer();
                if (callback != null) callback.onReconnect(reason);
            }

            @Override
            public void onClosed(String reason) {
                cancelHandshakeTimer();
                if (callback != null) callback.onClose(reason);
            }
        });
        ws.start();
    }

    private void handleBatch(YyProtocol.Batch batch) {
        for (byte[] outbound : batch.outbound) send(outbound);
        if (batch.failure != null) {
            cancelHandshakeTimer();
            if (callback != null) callback.onReconnect(batch.failure + "，正在尝试重连");
            reconnectSocket();
            return;
        }
        if (batch.becameReady) {
            cancelHandshakeTimer();
            if (callback != null) callback.onReady();
        }
        if (callback == null) return;
        for (YyProtocol.Chat chat : batch.chats) {
            callback.onMessage(LpDanmakuMessage.chat(chat.userName, chat.message, 0xFFFFFFFF));
        }
        if (batch.popularity != null) {
            callback.onMessage(LpDanmakuMessage.online(batch.popularity));
        }
    }

    private void reconnectSocket() {
        if (stopped) return;
        if (ws != null) {
            ws.stop();
            ws = null;
        }
        connect();
    }

    private void startHandshakeTimer() {
        cancelHandshakeTimer();
        if (scheduler == null || stopped) return;
        handshakeTimer = scheduler.schedule(() -> {
            if (stopped) return;
            if (callback != null) callback.onReconnect("YY 弹幕协议握手超时，正在尝试重连");
            reconnectSocket();
        }, 15, TimeUnit.SECONDS);
    }

    private void cancelHandshakeTimer() {
        if (handshakeTimer != null) {
            handshakeTimer.cancel(false);
            handshakeTimer = null;
        }
    }

    private void send(byte[] bytes) {
        if (ws != null && bytes != null) ws.send(bytes);
    }

    @Override
    public void stop() {
        stopped = true;
        cancelHandshakeTimer();
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
        if (ws != null) {
            ws.stop();
            ws = null;
        }
        callback = null;
    }
}
