package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpWsClient;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Port of pure_live's DouyuDanmaku (douyu_danmaku.dart): STT protocol over
 * wss://danmuproxy.douyu.com:8506, 45s mrkl heartbeat.
 *
 * Two deliberate deviations from the Dart file, both supersets/safer:
 *  - the Dart gate `if == '1'` on chatmsg is a mis-filter per pure_live's own
 *    audit (docs/ISSUE_871_DOUYU_CHAT_COMPLETENESS_AUDIT_2026_09_19.md), so
 *    all non-empty room-matching chatmsg are delivered;
 *  - concatenated STT packets in one websocket frame are all decoded, where
 *    the Dart deserialize reads only the first packet per frame.
 */
public class DouyuDanmaku implements LpDanmaku {

    private String roomId = "";
    private Callback callback;
    private LpWsClient ws;
    private volatile boolean stopped;

    @Override
    public void start(Object args, Callback callback) {
        stop();
        stopped = false;
        this.roomId = args == null ? "" : args.toString();
        this.callback = callback;
        ws = new LpWsClient(Collections.singletonList("wss://danmuproxy.douyu.com:8506"), null, 45_000, new LpWsClient.Listener() {
            @Override
            public void onOpen() {
                if (callback != null) callback.onReady();
                sendStt("type@=loginreq/roomid@=" + roomId + "/");
                sendStt("type@=joingroup/rid@=" + roomId + "/gid@=-9999/");
            }

            @Override
            public void onMessage(byte[] bytes) {
                decodeFrames(bytes);
            }

            @Override
            public void onMessage(String text) {
            }

            @Override
            public void onHeartbeatTick() {
                sendStt("type@=mrkl/");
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

    private void sendStt(String body) {
        if (ws == null) return;
        ws.send(serialize(body));
    }

    static byte[] serialize(String body) {
        byte[] bodyBytes = body.getBytes(StandardCharsets.UTF_8);
        int length = 4 + 4 + bodyBytes.length + 1;
        ByteBuffer buffer = ByteBuffer.allocate(length + 4).order(ByteOrder.LITTLE_ENDIAN);
        buffer.putInt(length);
        buffer.putInt(length);
        buffer.putShort((short) 689);
        buffer.put((byte) 0);
        buffer.put((byte) 0);
        buffer.put(bodyBytes);
        buffer.put((byte) 0);
        return buffer.array();
    }

    private void decodeFrames(byte[] data) {
        int offset = 0;
        while (offset + 12 <= data.length) {
            int fullLength = ByteBuffer.wrap(data, offset, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
            if (fullLength < 9 || offset + 4 + fullLength > data.length) break;
            int bodyLength = fullLength - 9;
            byte[] body = new byte[bodyLength];
            System.arraycopy(data, offset + 12, body, 0, bodyLength);
            handleBody(new String(body, StandardCharsets.UTF_8));
            offset += 4 + fullLength;
        }
    }

    private boolean isThisRoomPacket(String packetRoomId) {
        String packet = packetRoomId == null ? "" : packetRoomId.trim();
        String current = roomId.trim();
        return packet.isEmpty() || current.isEmpty() || packet.equals(current);
    }

    private void handleBody(String body) {
        try {
            Object parsed = sttToObject(body);
            if (!(parsed instanceof Map)) return;
            @SuppressWarnings("unchecked")
            Map<String, Object> json = (Map<String, Object>) parsed;
            String type = str(json.get("type"));
            if ("rss".equals(type) && "0".equals(str(json.get("ss"))) && isThisRoomPacket(str(json.get("rid")))) {
                Callback cb = callback;
                stop();
                if (cb != null) cb.onClose("直播已结束");
                return;
            }
            if (callback == null) return;
            if ("chatmsg".equals(type)) {
                String text = str(json.get("txt"));
                if (text.isEmpty() || !isThisRoomPacket(str(json.get("rid")))) return;
                int col = parseIntOr(str(json.get("col")), 0);
                callback.onMessage(LpDanmakuMessage.chat(str(json.get("nn")), text, getColor(col)));
            } else if ("comm_chatmsg".equals(type)) {
                Object chatmsg = json.get("chatmsg");
                if (chatmsg instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> sc = (Map<String, Object>) chatmsg;
                    String text = str(sc.get("txt"));
                    if (!text.isEmpty()) callback.onMessage(LpDanmakuMessage.superChat(str(sc.get("nn")), text, 0xFFFFFFFF));
                }
            } else if ("voice_trlt".equals(type)) {
                Object list = json.get("list");
                if (list instanceof List && !((List<?>) list).isEmpty() && ((List<?>) list).get(0) instanceof Map) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> sc = (Map<String, Object>) ((List<?>) list).get(0);
                    String text = str(sc.get("content"));
                    if (!text.isEmpty()) callback.onMessage(LpDanmakuMessage.superChat(str(sc.get("un")), text, 0xFFFFFFFF));
                }
            }
        } catch (Exception ignored) {
        }
    }

    /** Port of sttToJObject: recursive STT -> Map/List/String conversion. */
    static Object sttToObject(String str) {
        if (str.contains("//")) {
            List<Object> result = new ArrayList<>();
            for (String field : str.split("//")) {
                if (field.isEmpty()) continue;
                result.add(sttToObject(field));
            }
            return result;
        }
        if (str.contains("@=")) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (String field : str.split("/")) {
                if (field.isEmpty()) continue;
                int sep = field.indexOf("@=");
                if (sep < 0) continue;
                String key = field.substring(0, sep);
                String value = unescape(field.substring(sep + 2));
                result.put(key, sttToObject(value));
            }
            return result;
        }
        if (str.contains("@A=")) {
            return sttToObject(unescape(str));
        }
        return unescape(str);
    }

    static String unescape(String str) {
        return str.replace("@S", "/").replace("@A", "@");
    }

    private static String str(Object value) {
        return value == null ? "" : value.toString();
    }

    private static int parseIntOr(String text, int fallback) {
        try {
            return Integer.parseInt(text.trim());
        } catch (Exception e) {
            return fallback;
        }
    }

    static int getColor(int type) {
        switch (type) {
            case 1: return 0xFFFF0000;
            case 2: return 0xFF1E87F0;
            case 3: return 0xFF7AC84B;
            case 4: return 0xFFFF7F00;
            case 5: return 0xFF9B39F4;
            case 6: return 0xFFFF69B4;
            default: return 0xFFFFFFFF;
        }
    }

    @Override
    public void stop() {
        stopped = true;
        if (ws != null) {
            ws.stop();
            ws = null;
        }
        callback = null;
    }
}
