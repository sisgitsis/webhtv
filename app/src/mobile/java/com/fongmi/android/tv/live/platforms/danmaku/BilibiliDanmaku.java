package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpJson;
import com.fongmi.android.tv.live.platforms.LpWsClient;
import com.fongmi.android.tv.live.platforms.sites.BilibiliDanmakuArgs;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import org.brotli.dec.BrotliInputStream;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.EOFException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Locale;
import java.util.Random;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.zip.InflaterInputStream;

/**
 * Port of pure_live's BiliBiliDanmaku (bilibili_danmaku.dart): 16-byte
 * big-endian packet header, op7 auth / op2 heartbeat / op3 online count /
 * op5 notifications (plain, zlib or brotli bodies, nested packet streams),
 * op8 auth ack with credential refresh via the site's getDanmuInfo discovery.
 */
public class BilibiliDanmaku implements LpDanmaku {

    private static final int OP_HEARTBEAT = 2;
    private static final int OP_HEARTBEAT_REPLY = 3;
    private static final int OP_NOTIFY = 5;
    private static final int OP_AUTH = 7;
    private static final int OP_AUTH_REPLY = 8;
    private static final int OP_ACK = 24;

    private BilibiliDanmakuArgs args;
    private Callback callback;
    private LpWsClient ws;
    private ExecutorService refreshExecutor;
    private int authRefreshAttempts;
    private volatile boolean stopped;
    private int sequence = 1;

    @Override
    public void start(Object argsObject, Callback callback) {
        stop();
        stopped = false;
        this.args = (BilibiliDanmakuArgs) argsObject;
        this.callback = callback;
        this.authRefreshAttempts = 0;
        this.refreshExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, "lp-bili-dm");
            thread.setDaemon(true);
            return thread;
        });
        connect();
    }

    private void connect() {
        if (stopped || args == null) return;
        ws = new LpWsClient(args.serverUrls, args.headers, 30_000, new LpWsClient.Listener() {
            @Override
            public void onOpen() {
                sendAuth();
            }

            @Override
            public void onMessage(byte[] bytes) {
                decode(bytes, 0);
            }

            @Override
            public void onMessage(String text) {
            }

            @Override
            public void onHeartbeatTick() {
                sendPacket(OP_HEARTBEAT, new byte[0]);
            }

            @Override
            public void onReconnecting(String reason) {
                if (callback != null) callback.onReconnect(reason);
            }

            @Override
            public void onClosed(String reason) {
                if (callback != null) callback.onClose(reason);
            }
        });
        ws.start();
    }

    private void sendAuth() {
        JsonObject body = new JsonObject();
        body.addProperty("uid", args.uid);
        body.addProperty("roomid", args.roomId);
        body.addProperty("protover", 3);
        body.addProperty("buvid", args.buvid == null ? "" : args.buvid);
        body.addProperty("support_ack", true);
        body.addProperty("queue_uuid", randomQueueUuid());
        body.addProperty("scene", "room");
        body.addProperty("platform", "web");
        body.addProperty("type", 2);
        body.addProperty("key", args.token == null ? "" : args.token);
        sendPacket(OP_AUTH, body.toString().getBytes(StandardCharsets.UTF_8));
    }

    private static String randomQueueUuid() {
        Random random = new Random();
        StringBuilder sb = new StringBuilder(8);
        for (int i = 0; i < 8; i++) sb.append(Character.forDigit(random.nextInt(16), 16));
        return sb.toString();
    }

    private synchronized void sendPacket(int op, byte[] body) {
        if (ws == null) return;
        ByteBuffer buffer = ByteBuffer.allocate(16 + body.length).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(16 + body.length);
        buffer.putShort((short) 16);
        buffer.putShort((short) 0);
        buffer.putInt(op);
        buffer.putInt(sequence++);
        buffer.put(body);
        ws.send(buffer.array());
    }

    private void decode(byte[] data, int depth) {
        int offset = 0;
        while (offset + 16 <= data.length) {
            ByteBuffer header = ByteBuffer.wrap(data, offset, 16).order(ByteOrder.BIG_ENDIAN);
            int totalLen = header.getInt();
            short headerLen = header.getShort();
            short protoVer = header.getShort();
            int op = header.getInt();
            if (totalLen < 16 || offset + totalLen > data.length) break;
            byte[] body = new byte[totalLen - headerLen];
            System.arraycopy(data, offset + headerLen, body, 0, body.length);
            handlePacket(op, protoVer, body, depth);
            offset += totalLen;
        }
    }

    private void handlePacket(int op, int protoVer, byte[] body, int depth) {
        try {
            switch (op) {
                case OP_HEARTBEAT_REPLY:
                    if (body.length >= 4 && callback != null) {
                        long online = ByteBuffer.wrap(body, 0, 4).order(ByteOrder.BIG_ENDIAN).getInt() & 0xFFFFFFFFL;
                        callback.onMessage(LpDanmakuMessage.online(online));
                    }
                    break;
                case OP_AUTH_REPLY:
                    handleAuthReply(body);
                    break;
                case OP_NOTIFY:
                    if (protoVer == 2) {
                        byte[] inflated = inflate(body);
                        if (inflated != null && depth < 3) decode(inflated, depth + 1);
                    } else if (protoVer == 3) {
                        byte[] inflated = brotli(body);
                        if (inflated != null && depth < 3) decode(inflated, depth + 1);
                    } else {
                        handleNotifyJson(new String(body, StandardCharsets.UTF_8));
                    }
                    break;
                default:
                    break;
            }
        } catch (Exception ignored) {
        }
    }

    private void handleAuthReply(byte[] body) {
        JsonObject json = LpJson.obj(LpJson.parseSafe(new String(body, StandardCharsets.UTF_8)));
        int code = LpJson.intVal(json, "code", -1);
        if (code == 0) {
            authRefreshAttempts = 0;
            if (callback != null) callback.onReady();
            return;
        }
        // Auth rejected: refresh credentials through the site discovery, like
        // the Dart implementation (max 3 refreshes), then reconnect.
        if (args == null || args.refresher == null || authRefreshAttempts >= 3) {
            if (callback != null) callback.onClose("弹幕认证失败");
            stop();
            return;
        }
        authRefreshAttempts++;
        if (ws != null) ws.stop();
        refreshExecutor.execute(() -> {
            if (stopped) return;
            try {
                BilibiliDanmakuArgs fresh = args.refresher.refresh();
                if (fresh != null && !stopped) {
                    args = fresh;
                    connect();
                }
            } catch (Exception e) {
                if (callback != null && !stopped) callback.onClose("弹幕认证刷新失败");
            }
        });
    }

    private void handleNotifyJson(String text) {
        JsonObject json = LpJson.obj(LpJson.parseSafe(text));
        if (json == null || callback == null) return;
        if (LpJson.boolVal(json, "p_is_ack", false)) {
            JsonObject ack = new JsonObject();
            ack.addProperty("msg_id", LpJson.str(json, "msg_id"));
            ack.addProperty("cmd", LpJson.str(json, "cmd"));
            ack.addProperty("p_msg_type", LpJson.str(json, "p_msg_type"));
            sendPacket(OP_ACK, ack.toString().getBytes(StandardCharsets.UTF_8));
        }
        String cmd = LpJson.str(json, "cmd");
        if (cmd.startsWith("DANMU_MSG")) {
            JsonArray info = LpJson.childArr(json, "info");
            if (info == null || info.size() < 3) return;
            String message = LpJson.str(info.get(1));
            if (message.isEmpty()) return;
            int color = 0;
            JsonArray style = LpJson.arr(info.get(0));
            if (style != null && style.size() > 3) color = LpJson.intVal(style.get(3), 0);
            String userName = "";
            JsonArray user = LpJson.arr(info.get(2));
            if (user != null && user.size() > 1) userName = LpJson.str(user.get(1));
            int argb = color == 0 ? 0xFFFFFFFF : (0xFF000000 | (color & 0xFFFFFF));
            callback.onMessage(LpDanmakuMessage.chat(userName, message, argb));
        } else if ("SUPER_CHAT_MESSAGE".equals(cmd) || "SUPER_CHAT_MESSAGE_JPN".equals(cmd)) {
            JsonObject data = LpJson.child(json, "data");
            if (data == null) return;
            String message = LpJson.str(data, "message");
            String userName = LpJson.str(LpJson.child(data, "user_info"), "uname");
            if (!message.isEmpty()) callback.onMessage(LpDanmakuMessage.superChat(userName, message, 0xFFFFC107));
        } else if ("SEND_GIFT".equals(cmd) || "COMBO_SEND".equals(cmd) || "GUARD_BUY".equals(cmd)) {
            JsonObject data = LpJson.child(json, "data");
            if (data == null) return;
            String userName = LpJson.str(data, "uname");
            String giftName = LpJson.str(data, "giftName");
            int num = LpJson.intVal(data, "num", 0);
            if (!giftName.isEmpty()) {
                callback.onMessage(LpDanmakuMessage.chat(userName, String.format(Locale.CHINA, "送出 %s ×%d", giftName, num)));
            }
        }
    }

    private static byte[] inflate(byte[] data) {
        try {
            InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(data));
            return readAll(in);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] brotli(byte[] data) {
        try {
            BrotliInputStream in = new BrotliInputStream(new ByteArrayInputStream(data));
            return readAll(in);
        } catch (Exception e) {
            return null;
        }
    }

    private static byte[] readAll(java.io.InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[8192];
        int read;
        DataInputStream din = new DataInputStream(in);
        try {
            while ((read = din.read(buffer)) != -1) out.write(buffer, 0, read);
        } catch (EOFException ignored) {
        }
        return out.toByteArray();
    }

    @Override
    public void stop() {
        stopped = true;
        if (ws != null) {
            ws.stop();
            ws = null;
        }
        if (refreshExecutor != null) {
            refreshExecutor.shutdownNow();
            refreshExecutor = null;
        }
        callback = null;
    }
}
