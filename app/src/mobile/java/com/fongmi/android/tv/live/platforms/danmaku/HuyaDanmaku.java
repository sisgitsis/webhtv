package com.fongmi.android.tv.live.platforms.danmaku;

import com.fongmi.android.tv.live.platforms.LpDanmaku;
import com.fongmi.android.tv.live.platforms.LpDanmakuMessage;
import com.fongmi.android.tv.live.platforms.LpWsClient;
import com.fongmi.android.tv.live.platforms.sites.HuyaDanmakuArgs;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Port of pure_live's HuyaDanmaku (huya_danmaku.dart): TARS/JCE over
 * wss://wsapi.huya.com, group register with the TOP sid, 60s heartbeat.
 * Handles chat (uri 1400), online count (8006) and room-ended (8001).
 * NOT ported: super chat (uri 2001314 panel + message-board WUP fetch) —
 * see the step-2 report.
 */
public class HuyaDanmaku implements LpDanmaku {

    private HuyaDanmakuArgs args;
    private Callback callback;
    private LpWsClient ws;
    private volatile boolean ended;

    @Override
    public void start(Object danmakuArgs, Callback callback) {
        stop();
        ended = false;
        if (!(danmakuArgs instanceof HuyaDanmakuArgs)) {
            if (callback != null) callback.onClose("虎牙弹幕参数缺失");
            return;
        }
        this.args = (HuyaDanmakuArgs) danmakuArgs;
        this.callback = callback;
        ws = new LpWsClient(Collections.singletonList("wss://wsapi.huya.com"), null, 60_000, new LpWsClient.Listener() {
            @Override
            public void onOpen() {
                if (callback != null) callback.onReady();
                sendJoin();
                sendHeartbeat();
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
                sendHeartbeat();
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

    private void sendJoin() {
        if (ws == null || args == null) return;
        TarsCodec.Writer group = new TarsCodec.Writer();
        group.writeStringList(Arrays.asList("live:" + args.topSid, "chat:" + args.topSid), 0);
        group.writeString("", 1);
        TarsCodec.Writer command = new TarsCodec.Writer();
        command.writeInt(16, 0); // EWSCmdC2S_RegisterGroupReq
        command.writeBytes(group.toBytes(), 1);
        ws.send(command.toBytes());
    }

    private void sendHeartbeat() {
        if (ws == null) return;
        TarsCodec.Writer command = new TarsCodec.Writer();
        command.writeInt(20, 0); // EWSCmdC2S_HeartBeatReq
        command.writeBytes(new byte[0], 1);
        ws.send(command.toBytes());
    }

    private void decode(byte[] data) {
        try {
            TarsCodec.Reader stream = new TarsCodec.Reader(data);
            long type = stream.readInt(0, -1);
            if (type == 7) {
                TarsCodec.Reader push = new TarsCodec.Reader(stream.readBytes(1));
                int uri = (int) push.readInt(1, 0);
                byte[] msg = push.readBytes(2);
                decodePush(uri, msg);
            } else if (type == 22) {
                TarsCodec.Reader v2 = new TarsCodec.Reader(stream.readBytes(1));
                List<TarsCodec.Reader> items = v2.readStructList(1);
                for (TarsCodec.Reader item : items) {
                    int uri = (int) item.readInt(0, 0);
                    byte[] msg = item.readBytes(1);
                    decodePush(uri, msg);
                }
            }
        } catch (Exception ignored) {
        }
    }

    private void decodePush(int uri, byte[] payload) {
        if (callback == null) return;
        try {
            if (uri == 1400) {
                TarsCodec.Reader reader = new TarsCodec.Reader(payload);
                TarsCodec.Reader sender = reader.readStruct(0);
                String nickName = "";
                if (sender != null) nickName = sender.readString(2, "");
                String content = reader.readString(3, "");
                TarsCodec.Reader bullet = reader.readStruct(6);
                long fontColor = bullet != null ? bullet.readInt(0, 0) : 0;
                if (content.isEmpty()) return;
                int color = fontColor <= 0 ? 0xFFFFFFFF : (0xFF000000 | (int) (fontColor & 0xFFFFFF));
                callback.onMessage(LpDanmakuMessage.chat(nickName, content, color));
            } else if (uri == 8006) {
                long count = new TarsCodec.Reader(payload).readInt(0, 0);
                callback.onMessage(LpDanmakuMessage.online(count));
            } else if (uri == 8001) {
                long presenterUid = new TarsCodec.Reader(payload).readInt(0, 0);
                if ((presenterUid == 0 || presenterUid == args.uid) && !ended) {
                    ended = true;
                    Callback cb = callback;
                    stop();
                    if (cb != null) cb.onClose("直播已结束");
                }
            }
        } catch (Exception ignored) {
        }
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
