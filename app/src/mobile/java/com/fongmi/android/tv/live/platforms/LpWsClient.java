package com.fongmi.android.tv.live.platforms;

import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import okhttp3.Request;
import okhttp3.Response;
import okhttp3.WebSocket;
import okhttp3.WebSocketListener;
import okio.ByteString;

/**
 * WebSocket transport for the danmaku implementations, mirroring the role of
 * pure_live's WebScoketUtils (lib/core/network/web_socket_util.dart):
 * heartbeat ticks are delegated to the owning danmaku (its heartbeat()
 * builds/sends the platform packet), failures reconnect with a callback, and
 * multiple candidate URLs fail over in order.
 */
public final class LpWsClient {

    public interface Listener {
        void onOpen();

        void onMessage(byte[] bytes);

        void onMessage(String text);

        /** Fired on the heartbeat schedule while connected; the danmaku sends its keep-alive here. */
        void onHeartbeatTick();

        void onReconnecting(String reason);

        void onClosed(String reason);
    }

    private static final int MAX_RECONNECT_ATTEMPTS = 8;
    private static final long INACTIVITY_TIMEOUT_MS = 90_000L;

    private final List<String> urls;
    private final Map<String, String> headers;
    private final long heartbeatMs;
    private final Listener listener;
    private final ScheduledExecutorService scheduler;
    private final AtomicInteger urlIndex = new AtomicInteger(0);

    private WebSocket socket;
    private ScheduledFuture<?> heartbeatFuture;
    private ScheduledFuture<?> reconnectFuture;
    private int reconnectAttempts;
    private long lastMessageAt;
    private boolean open;
    private volatile boolean stopped;

    public LpWsClient(List<String> urls, Map<String, String> headers, long heartbeatMs, Listener listener) {
        this.urls = urls;
        this.headers = headers;
        this.heartbeatMs = heartbeatMs;
        this.listener = listener;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "lp-ws");
            thread.setDaemon(true);
            return thread;
        });
    }

    public synchronized void start() {
        if (stopped) return;
        reconnectAttempts = 0;
        connect();
    }

    private void connect() {
        if (stopped || urls == null || urls.isEmpty()) return;
        String url = urls.get(Math.abs(urlIndex.get()) % urls.size());
        Request.Builder builder = new Request.Builder().url(url);
        if (headers != null) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    builder.header(entry.getKey(), entry.getValue());
                }
            }
        }
        lastMessageAt = System.currentTimeMillis();
        socket = LpHttp.client().newWebSocket(builder.build(), new WebSocketListener() {
            @Override
            public void onOpen(WebSocket webSocket, Response response) {
                synchronized (LpWsClient.this) {
                    if (stopped) {
                        webSocket.close(1000, "stopped");
                        return;
                    }
                    open = true;
                    reconnectAttempts = 0;
                    lastMessageAt = System.currentTimeMillis();
                    startHeartbeatLocked();
                }
                listener.onOpen();
            }

            @Override
            public void onMessage(WebSocket webSocket, ByteString bytes) {
                lastMessageAt = System.currentTimeMillis();
                listener.onMessage(bytes.toByteArray());
            }

            @Override
            public void onMessage(WebSocket webSocket, String text) {
                lastMessageAt = System.currentTimeMillis();
                listener.onMessage(text);
            }

            @Override
            public void onFailure(WebSocket webSocket, Throwable t, Response response) {
                handleDrop(t == null ? "failure" : String.valueOf(t.getMessage()));
            }

            @Override
            public void onClosed(WebSocket webSocket, int code, String reason) {
                handleDrop("closed " + code + " " + reason);
            }
        });
    }

    private void startHeartbeatLocked() {
        stopHeartbeatLocked();
        if (heartbeatMs <= 0) return;
        heartbeatFuture = scheduler.scheduleAtFixedRate(() -> {
            synchronized (LpWsClient.this) {
                if (stopped || !open) return;
                if (System.currentTimeMillis() - lastMessageAt > INACTIVITY_TIMEOUT_MS) {
                    // No traffic for too long: treat the connection as dead and reconnect.
                    WebSocket current = socket;
                    open = false;
                    stopHeartbeatLocked();
                    if (current != null) current.cancel();
                    scheduleReconnectLocked("inactive");
                    return;
                }
            }
            listener.onHeartbeatTick();
        }, heartbeatMs, heartbeatMs, TimeUnit.MILLISECONDS);
    }

    private void stopHeartbeatLocked() {
        if (heartbeatFuture != null) {
            heartbeatFuture.cancel(false);
            heartbeatFuture = null;
        }
    }

    private void handleDrop(String reason) {
        synchronized (this) {
            if (stopped) return;
            open = false;
            stopHeartbeatLocked();
            scheduleReconnectLocked(reason);
        }
    }

    private void scheduleReconnectLocked(String reason) {
        if (stopped) return;
        if (reconnectFuture != null && !reconnectFuture.isDone()) return;
        reconnectAttempts++;
        if (reconnectAttempts > MAX_RECONNECT_ATTEMPTS) {
            stopped = true;
            scheduler.shutdown();
            listener.onClosed("服务器连接失败：" + reason);
            return;
        }
        if (reconnectAttempts == 1) listener.onReconnecting("与服务器断开连接，正在尝试重连");
        urlIndex.incrementAndGet();
        long delaySeconds = Math.min(1L << Math.min(reconnectAttempts - 1, 3), 8L);
        reconnectFuture = scheduler.schedule(() -> {
            synchronized (LpWsClient.this) {
                if (stopped) return;
                connect();
            }
        }, delaySeconds, TimeUnit.SECONDS);
    }

    public boolean send(byte[] data) {
        WebSocket current;
        synchronized (this) {
            current = socket;
            if (stopped || !open || current == null) return false;
        }
        return current.send(ByteString.of(data));
    }

    public boolean send(String text) {
        WebSocket current;
        synchronized (this) {
            current = socket;
            if (stopped || !open || current == null) return false;
        }
        return current.send(text);
    }

    public synchronized void stop() {
        stopped = true;
        open = false;
        stopHeartbeatLocked();
        if (reconnectFuture != null) reconnectFuture.cancel(false);
        if (socket != null) {
            socket.close(1000, "stop");
            socket = null;
        }
        scheduler.shutdown();
    }

    public boolean isOpen() {
        synchronized (this) {
            return open;
        }
    }
}
