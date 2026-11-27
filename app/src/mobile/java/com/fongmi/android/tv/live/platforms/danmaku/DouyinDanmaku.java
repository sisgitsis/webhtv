package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpCrypto;
import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpHttp;
import com.fongmi.android.tv.live.platforms.LpRoom;
import com.fongmi.android.tv.live.platforms.LpWsClient;
import com.fongmi.android.tv.live.platforms.sites.DouyinDanmakuArgs;
import com.fongmi.android.tv.live.platforms.sites.DouyinUtils;
import com.fongmi.android.tv.live.platforms.sites.DouyinXBogus;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

/**
 * Port of pure_live's DouyinDanmaku (douyin_danmaku.dart): protobuf
 * PushFrame protocol over the webcast IM websocket, XBogus-signed URL,
 * 10s heartbeat frames, ack replies for needAck responses.
 * Handles WebcastChatMessage and WebcastRoomUserSeqMessage.
 */
public class DouyinDanmaku implements LpDanmaku {

    private static final String[] HOSTS = {
            "webcast100-ws-web-lq.douyin.com",
            "webcast100-ws-web-hl.douyin.com"
    };

    private DouyinDanmakuArgs args;
    private Callback callback;
    private LpWsClient ws;

    @Override
    public void start(Object danmakuArgs, Callback callback) {
        stop();
        if (!(danmakuArgs instanceof DouyinDanmakuArgs)) {
            if (callback != null) callback.onClose("抖音弹幕参数缺失");
            return;
        }
        this.args = (DouyinDanmakuArgs) danmakuArgs;
        this.callback = callback;
        List<String> urls = new ArrayList<>();
        for (String host : HOSTS) urls.add(buildUrl(host));
        Map<String, String> headers = new LinkedHashMap<>();
        headers.put("User-Agent", DouyinUtils.USER_AGENT);
        if (args.cookie != null && !args.cookie.isEmpty()) headers.put("Cookie", args.cookie);
        headers.put("Origin", "https://live.douyin.com");
        headers.put("Referer", "https://live.douyin.com/" + args.webRid);
        ws = new LpWsClient(urls, headers, 10_000, new LpWsClient.Listener() {
            @Override
            public void onOpen() {
                if (callback != null) callback.onReady();
                sendHeartbeatFrame();
            }

            @Override
            public void onMessage(byte[] bytes) {
                decode(bytes);
            }

            @Override
            public void onMessage(String text) {
            }

            @Override
            public void onHeartbeatTick() {
                sendHeartbeatFrame();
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

    private String buildUrl(String host) {
        Map<String, String> signatureParams = new LinkedHashMap<>();
        signatureParams.put("live_id", "1");
        signatureParams.put("aid", DouyinUtils.AID);
        signatureParams.put("version_code", DouyinUtils.VERSION_CODE);
        signatureParams.put("webcast_sdk_version", DouyinUtils.SDK_VERSION);
        signatureParams.put("room_id", args.roomId);
        signatureParams.put("sub_room_id", "");
        signatureParams.put("sub_channel_id", "");
        signatureParams.put("did_rule", "3");
        signatureParams.put("user_unique_id", args.userUniqueId);
        signatureParams.put("device_platform", "web");
        signatureParams.put("device_type", "");
        signatureParams.put("ac", "");
        signatureParams.put("identity", "audience");
        StringBuilder stub = new StringBuilder();
        for (Map.Entry<String, String> entry : signatureParams.entrySet()) {
            if (stub.length() > 0) stub.append(',');
            stub.append(entry.getKey()).append('=').append(entry.getValue());
        }
        String signature = DouyinXBogus.generateXBogus(LpCrypto.md5Hex(stub.toString()), 1);

        Map<String, String> params = new LinkedHashMap<>();
        params.put("app_name", "douyin_web");
        params.put("version_code", DouyinUtils.VERSION_CODE);
        params.put("webcast_sdk_version", DouyinUtils.SDK_VERSION);
        params.put("update_version_code", DouyinUtils.SDK_VERSION);
        params.put("compress", "gzip");
        params.put("cursor", "h-1_t-" + System.currentTimeMillis() + "_r-1_d-1_u-1");
        params.put("host", "https://live.douyin.com");
        params.put("aid", DouyinUtils.AID);
        params.put("live_id", "1");
        params.put("did_rule", "3");
        params.put("debug", "false");
        params.put("maxCacheMessageNumber", "20");
        params.put("endpoint", "live_pc");
        params.put("support_wrds", "1");
        params.put("im_path", "/webcast/im/fetch/");
        params.put("user_unique_id", args.userUniqueId);
        params.put("device_platform", "web");
        params.put("cookie_enabled", "true");
        params.put("screen_width", "1920");
        params.put("screen_height", "1080");
        params.put("browser_language", "zh-CN");
        params.put("browser_platform", "Win32");
        params.put("browser_name", "Mozilla");
        params.put("browser_version", DouyinUtils.BROWSER_VERSION);
        params.put("browser_online", "true");
        params.put("tz_name", "Asia/Shanghai");
        params.put("identity", "audience");
        params.put("room_id", args.roomId);
        params.put("need_persist_msg_count", "15");
        params.put("heartbeatDuration", "0");
        params.put("signature", signature);
        return LpHttp.buildUrl("wss://" + host + "/webcast/im/push/v2/", params);
    }

    private void sendHeartbeatFrame() {
        if (ws == null) return;
        ws.send(new ProtoWire.Writer().writeStringField(7, "hb").toBytes());
    }

    private void decode(byte[] data) {
        try {
            List<ProtoWire.Field> frame = ProtoWire.parse(data);
            ProtoWire.Field payloadField = ProtoWire.first(frame, 8);
            if (payloadField == null || payloadField.bytes == null) return;
            byte[] payload = payloadField.bytes;
            ProtoWire.Field encoding = ProtoWire.first(frame, 6);
            String encodingText = encoding == null ? "" : encoding.asString();
            if ("gzip".equals(encodingText) || (payload.length > 2 && (payload[0] & 0xFF) == 0x1F && (payload[1] & 0xFF) == 0x8B)) {
                payload = gunzip(payload);
            }
            List<ProtoWire.Field> response = ProtoWire.parse(payload);
            ProtoWire.Field needAck = ProtoWire.first(response, 9);
            if (needAck != null && needAck.varint != 0) {
                ProtoWire.Field logId = ProtoWire.first(frame, 2);
                ProtoWire.Field internalExt = ProtoWire.first(response, 5);
                ProtoWire.Writer ack = new ProtoWire.Writer();
                if (logId != null) ack.writeVarintField(2, logId.varint);
                ack.writeStringField(7, "ack");
                ack.writeBytesField(8, internalExt == null ? new byte[0] : internalExt.asString().getBytes(StandardCharsets.UTF_8));
                if (ws != null) ws.send(ack.toBytes());
            }
            for (ProtoWire.Field field : response) {
                if (field.number != 1 || field.bytes == null) continue;
                handleMessage(field.bytes);
            }
        } catch (Exception ignored) {
        }
    }

    private void handleMessage(byte[] messageBytes) {
        List<ProtoWire.Field> message = ProtoWire.parse(messageBytes);
        ProtoWire.Field methodField = ProtoWire.first(message, 1);
        ProtoWire.Field payloadField = ProtoWire.first(message, 2);
        if (methodField == null || payloadField == null || payloadField.bytes == null) return;
        String method = methodField.asString();
        if (callback == null) return;
        if ("WebcastChatMessage".equals(method)) {
            List<ProtoWire.Field> chat = ProtoWire.parse(payloadField.bytes);
            ProtoWire.Field commonField = ProtoWire.first(chat, 1);
            if (commonField != null && commonField.bytes != null) {
                ProtoWire.Field roomIdField = ProtoWire.first(ProtoWire.parse(commonField.bytes), 3);
                String roomId = roomIdField == null ? "" : String.valueOf(roomIdField.varint);
                if (!roomId.isEmpty() && !"0".equals(roomId) && !roomId.equals(args.roomId)) return;
            }
            ProtoWire.Field userField = ProtoWire.first(chat, 2);
            String nickName = "";
            if (userField != null && userField.bytes != null) {
                ProtoWire.Field nick = ProtoWire.first(ProtoWire.parse(userField.bytes), 3);
                if (nick != null) nickName = nick.asString();
            }
            ProtoWire.Field contentField = ProtoWire.first(chat, 3);
            String content = contentField == null ? "" : contentField.asString();
            if (!content.isEmpty()) callback.onMessage(LpDanmakuMessage.chat(nickName, content, 0xFFFFFFFF));
        } else if ("WebcastRoomUserSeqMessage".equals(method)) {
            List<ProtoWire.Field> seq = ProtoWire.parse(payloadField.bytes);
            ProtoWire.Field totalField = ProtoWire.first(seq, 3);
            long total = totalField == null ? 0 : totalField.varint;
            long value;
            if (total > 0) {
                value = total;
            } else {
                ProtoWire.Field anchorField = ProtoWire.first(seq, 10);
                String anchorText = anchorField == null ? "" : anchorField.asString();
                if (!anchorText.matches(".*[0-9].*")) return;
                value = LpRoom.parseAudienceNumber(anchorText);
            }
            callback.onMessage(LpDanmakuMessage.online(value));
        }
    }

    private static byte[] gunzip(byte[] data) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPInputStream gzip = new GZIPInputStream(new ByteArrayInputStream(data))) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = gzip.read(buffer)) > 0) out.write(buffer, 0, read);
        }
        return out.toByteArray();
    }

    @Override
    public void stop() {
        if (ws != null) {
            ws.stop();
            ws = null;
        }
        callback = null;
    }
}
