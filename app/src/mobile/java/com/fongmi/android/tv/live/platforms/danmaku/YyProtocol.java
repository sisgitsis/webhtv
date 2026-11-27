package com.fongmi.android.tv.live.platforms.danmaku;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Port of pure_live's yy_protocol.dart: the YY H5 service binary protocol
 * (little-endian writer/reader) and the anonymous-login session state
 * machine (UDB login -> AP login -> channel router join -> group
 * subscriptions -> chat/popularity service messages).
 */
public final class YyProtocol {

    private YyProtocol() {
    }

    public static class FormatException extends Exception {
        FormatException(String message) {
            super(message);
        }
    }

    // ------------------------------------------------------------------ writer

    public static class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();
        private final boolean hasUri;

        public Writer() {
            this.hasUri = false;
        }

        public Writer(int uri) {
            this.hasUri = true;
            writeUint32(10);
            writeUint32(uri);
            writeUint16(200);
        }

        public void writeUint8(int value) {
            out.write(value & 0xFF);
        }

        public void writeBool(boolean value) {
            writeUint8(value ? 1 : 0);
        }

        public void writeUint16(int value) {
            out.write(value & 0xFF);
            out.write((value >> 8) & 0xFF);
        }

        public void writeUint32(long value) {
            out.write((int) (value & 0xFF));
            out.write((int) ((value >> 8) & 0xFF));
            out.write((int) ((value >> 16) & 0xFF));
            out.write((int) ((value >> 24) & 0xFF));
        }

        public void writeUint64(long value) {
            writeUint32(value & 0xFFFFFFFFL);
            writeUint32((value >>> 32) & 0xFFFFFFFFL);
        }

        public void writeBytes(byte[] bytes) {
            out.write(bytes, 0, bytes.length);
        }

        public void writeByteArray(byte[] bytes) {
            writeUint16(bytes.length);
            writeBytes(bytes);
        }

        public void writeByteArray32(byte[] bytes) {
            writeUint32(bytes.length);
            writeBytes(bytes);
        }

        /** Dart writeString: char codes & 0xff, u16 length prefixed. */
        public void writeString(String value) {
            byte[] bytes = new byte[value.length()];
            for (int i = 0; i < value.length(); i++) bytes[i] = (byte) (value.charAt(i) & 0xFF);
            writeByteArray(bytes);
        }

        public void writeUtf8String(String value) {
            writeByteArray(value.getBytes(StandardCharsets.UTF_8));
        }

        public byte[] takeBytes() {
            byte[] bytes = out.toByteArray();
            if (hasUri && bytes.length >= 4) {
                bytes[0] = (byte) (bytes.length & 0xFF);
                bytes[1] = (byte) ((bytes.length >> 8) & 0xFF);
                bytes[2] = (byte) ((bytes.length >> 16) & 0xFF);
                bytes[3] = (byte) ((bytes.length >> 24) & 0xFF);
            }
            return bytes;
        }
    }

    // ------------------------------------------------------------------ reader

    public static class Reader {
        private final byte[] bytes;
        public int offset;
        public long packetLength = -1;
        public long uri = -1;
        public int responseCode = -1;

        public Reader(byte[] bytes) throws FormatException {
            this(bytes, false);
        }

        public Reader(byte[] bytes, boolean hasHeader) throws FormatException {
            this.bytes = bytes;
            if (hasHeader) {
                packetLength = readUint32();
                uri = readUint32();
                responseCode = readUint16();
                if (packetLength < 10 || packetLength > bytes.length) {
                    throw new FormatException("YY packet length " + packetLength + " exceeds " + bytes.length + " bytes");
                }
            }
        }

        public int bytesAvailable() {
            return bytes.length - offset;
        }

        private void require(int length) throws FormatException {
            if (length < 0 || offset + length > bytes.length) {
                throw new FormatException("YY packet is truncated at " + offset + ": need " + length + ", available " + bytesAvailable());
            }
        }

        public int readUint8() throws FormatException {
            require(1);
            return bytes[offset++] & 0xFF;
        }

        public int readUint16() throws FormatException {
            require(2);
            int value = (bytes[offset] & 0xFF) | ((bytes[offset + 1] & 0xFF) << 8);
            offset += 2;
            return value;
        }

        public long readUint32() throws FormatException {
            require(4);
            long value = (bytes[offset] & 0xFFL) | ((bytes[offset + 1] & 0xFFL) << 8)
                    | ((bytes[offset + 2] & 0xFFL) << 16) | ((bytes[offset + 3] & 0xFFL) << 24);
            offset += 4;
            return value;
        }

        public long readUint64() throws FormatException {
            long low = readUint32();
            long high = readUint32();
            return low | (high << 32);
        }

        public byte[] readBytes(int length) throws FormatException {
            require(length);
            byte[] value = new byte[length];
            System.arraycopy(bytes, offset, value, 0, length);
            offset += length;
            return value;
        }

        public byte[] readByteArray() throws FormatException {
            return readBytes(readUint16());
        }

        public byte[] readByteArray32() throws FormatException {
            long length = readUint32();
            if (length > Integer.MAX_VALUE) throw new FormatException("YY byte array too large");
            return readBytes((int) length);
        }

        public String readString() throws FormatException {
            byte[] data = readByteArray();
            StringBuilder sb = new StringBuilder(data.length);
            for (byte b : data) sb.append((char) (b & 0xFF));
            return sb.toString();
        }

        public String readUtf8String() throws FormatException {
            return new String(readByteArray(), StandardCharsets.UTF_8);
        }

        public String readUcs2String32() throws FormatException {
            byte[] data = readByteArray32();
            StringBuilder sb = new StringBuilder(data.length / 2);
            for (int i = 0; i + 1 < data.length; i += 2) {
                sb.append((char) ((data[i] & 0xFF) | ((data[i + 1] & 0xFF) << 8)));
            }
            return sb.toString();
        }
    }

    // ------------------------------------------------------------------ batch

    public static class Chat {
        public final String userName;
        public final String message;

        Chat(String userName, String message) {
            this.userName = userName;
            this.message = message;
        }
    }

    public static class Batch {
        public final List<byte[]> outbound = new ArrayList<>();
        public final List<Chat> chats = new ArrayList<>();
        public Long popularity;
        public boolean becameReady;
        public String failure;
    }

    // ------------------------------------------------------------------ session

    public static class Session {
        private static final int APPLICATION_ID = 259;
        private static final int ANON_LOGIN_REQ = 778244;
        private static final int ANON_LOGIN_RESP = 778500;
        private static final int AP_LOGIN_REQ = 775684;
        private static final int AP_LOGIN_RESP = 775940;
        private static final int AP_PING_REQ = 794116;
        private static final int AP_ROUTER_RESP = 512011;
        private static final int CHANNEL_ROUTER_REQ = 513035;
        private static final int JOIN_CHANNEL_REQ = 2048258;
        private static final int JOIN_CHANNEL_RESP = 2048514;
        private static final int JOIN_USER_GROUP = 537944;
        private static final int USER_GROUP_MSG = 533080;
        private static final int BY_SID_MSG = 28760;
        private static final int TEXT_CHAT = 3104600;
        private static final int POPULARITY = 3139586;
        private static final int SUBSCRIBE_APP_IDS = 538456;
        private static final int CHAT_APP_ID = 31;
        private static final int AUDIENCE_APP_ID = 103;

        enum Phase {IDLE, WAITING_UDB, WAITING_AP, WAITING_JOIN, JOINED, FAILED}

        private final long topSid;
        private final long subSid;
        private final String uuid;
        private Phase phase = Phase.IDLE;
        private long uid;
        private String username = "";
        private String password = "";
        private byte[] cookie = new byte[0];
        private int traceSequence;

        public Session(long topSid, long subSid, String uuid) {
            this.topSid = topSid;
            this.subSid = subSid;
            this.uuid = uuid;
        }

        public byte[] beginHandshake() {
            phase = Phase.WAITING_UDB;
            uid = 0;
            username = "";
            password = "";
            cookie = new byte[0];
            traceSequence = 0;
            return buildAnonymousLogin();
        }

        public byte[] buildHeartbeat() {
            if (phase.ordinal() < Phase.WAITING_AP.ordinal() || phase == Phase.FAILED) return null;
            Writer writer = new Writer(AP_PING_REQ);
            writer.writeUint32(0);
            return writer.takeBytes();
        }

        public Batch consume(byte[] websocketMessage) {
            Batch batch = new Batch();
            int offset = 0;
            while (offset < websocketMessage.length) {
                if (websocketMessage.length - offset < 10) break;
                long packetLength = (websocketMessage[offset] & 0xFFL)
                        | ((websocketMessage[offset + 1] & 0xFFL) << 8)
                        | ((websocketMessage[offset + 2] & 0xFFL) << 16)
                        | ((websocketMessage[offset + 3] & 0xFFL) << 24);
                if (packetLength < 10 || offset + packetLength > websocketMessage.length) break;
                byte[] packet = new byte[(int) packetLength];
                System.arraycopy(websocketMessage, offset, packet, 0, (int) packetLength);
                consumePacket(packet, batch);
                offset += (int) packetLength;
            }
            return batch;
        }

        private void consumePacket(byte[] packet, Batch batch) {
            try {
                Reader reader = new Reader(packet, true);
                long uri = reader.uri;
                if (uri == ANON_LOGIN_RESP) {
                    consumeAnonymousLogin(reader, batch);
                } else if (uri == AP_LOGIN_RESP) {
                    consumeApLogin(reader, batch);
                } else if (uri == AP_ROUTER_RESP) {
                    consumeRouter(reader, batch);
                } else if (uri == USER_GROUP_MSG) {
                    consumeUserGroup(reader, batch);
                } else if (uri == BY_SID_MSG) {
                    consumeBySid(reader, batch);
                }
                // AP pong and unknown URIs are ignored.
            } catch (FormatException e) {
                if (phase == Phase.WAITING_UDB || phase == Phase.WAITING_AP || phase == Phase.WAITING_JOIN) {
                    fail(batch, "YY 弹幕协议握手数据异常：" + e.getMessage());
                }
            } catch (Exception ignored) {
            }
        }

        private void consumeAnonymousLogin(Reader reader, Batch batch) throws FormatException {
            if (phase != Phase.WAITING_UDB) return;
            reader.readString();
            long envelopeCode = reader.readUint32();
            long realUri = reader.readUint32();
            byte[] payload = reader.readByteArray32();
            if (realUri != 20078) {
                fail(batch, "YY 匿名登录返回了未知协议：" + realUri);
                return;
            }
            Reader payloadReader = new Reader(payload);
            payloadReader.readString();
            long resultCode = payloadReader.readUint32();
            long uid32 = payloadReader.readUint32();
            payloadReader.readUint32(); // yyid
            username = payloadReader.readString();
            password = payloadReader.readString();
            cookie = payloadReader.readByteArray();
            payloadReader.readByteArray(); // ticket
            payloadReader.readString();
            payloadReader.readString();
            uid = payloadReader.bytesAvailable() >= 8 ? payloadReader.readUint64() : uid32;
            if (!isSuccess(envelopeCode) || !isSuccess(resultCode) || uid == 0) {
                fail(batch, "YY 匿名登录失败：" + envelopeCode + "/" + resultCode);
                return;
            }
            phase = Phase.WAITING_AP;
            batch.outbound.add(buildApLogin());
        }

        private void consumeApLogin(Reader reader, Batch batch) throws FormatException {
            if (phase != Phase.WAITING_AP) return;
            reader.readUint32(); // appid
            long resultCode = reader.readUint32();
            reader.readString(); // context
            if (resultCode != 200) {
                fail(batch, "YY AP 登录失败：" + resultCode);
                return;
            }
            phase = Phase.WAITING_JOIN;
            batch.outbound.add(buildJoinChannel());
            batch.outbound.add(buildAppIdSubscription());
        }

        private void consumeRouter(Reader reader, Batch batch) throws FormatException {
            reader.readString();
            long realUri = reader.readUint32();
            int responseCode = reader.readUint16();
            byte[] payload = reader.readByteArray32();
            if (responseCode != 0 && responseCode != 200) {
                if (realUri == JOIN_CHANNEL_RESP) {
                    fail(batch, "YY 加入频道路由失败：" + responseCode);
                }
                return;
            }
            if (realUri == JOIN_CHANNEL_RESP) {
                consumeJoinResponse(new Reader(payload), batch);
            } else if (realUri == USER_GROUP_MSG) {
                consumeUserGroup(new Reader(payload), batch);
            }
        }

        private void consumeJoinResponse(Reader reader, Batch batch) throws FormatException {
            if (phase != Phase.WAITING_JOIN) return;
            long joinedTopSid = reader.readUint32();
            reader.readUint32(); // uid32
            long joinedSubSid = reader.readUint32();
            reader.readUint32(); // asid
            reader.readUint32(); // login timestamp
            int loginStatus = reader.readUint8();
            String errorInfo = reader.readUtf8String();
            if (loginStatus != 4 || joinedTopSid != topSid || joinedSubSid != subSid) {
                fail(batch, "YY 加入频道失败：" + loginStatus + (errorInfo.isEmpty() ? "" : "，" + errorInfo));
                return;
            }
            phase = Phase.JOINED;
            batch.outbound.add(buildUserGroupSubscription(true));
            batch.outbound.add(buildUserGroupSubscription(false));
            batch.becameReady = true;
        }

        private void consumeUserGroup(Reader reader, Batch batch) throws FormatException {
            reader.readUint64(); // group type
            reader.readUint64(); // group id
            long appId = reader.readUint32();
            byte[] message = reader.readByteArray32();
            consumeServiceMessage((int) appId, message, batch);
        }

        private void consumeBySid(Reader reader, Batch batch) throws FormatException {
            int appId = reader.readUint16();
            reader.readUint32(); // topSid envelope field
            byte[] message = reader.readByteArray();
            consumeServiceMessage(appId, message, batch);
        }

        private void consumeServiceMessage(int appId, byte[] message, Batch batch) {
            if (phase != Phase.JOINED || (appId != CHAT_APP_ID && appId != AUDIENCE_APP_ID)) return;
            if (appId == AUDIENCE_APP_ID && message.length < 10) return;
            try {
                Reader reader = new Reader(message, true);
                if (appId == CHAT_APP_ID) {
                    if (reader.uri != TEXT_CHAT) return;
                    Chat chat = readChat(reader);
                    if (chat != null) batch.chats.add(chat);
                    return;
                }
                if (reader.uri != POPULARITY) return;
                Long heat = readPopularity(reader);
                if (heat != null) batch.popularity = heat;
            } catch (FormatException ignored) {
            }
        }

        private Long readPopularity(Reader reader) throws FormatException {
            long heat = reader.readUint32();
            reader.readUint32();
            if (reader.readUint32() != topSid) return null;
            return heat;
        }

        private Chat readChat(Reader reader) throws FormatException {
            reader.readUint32(); // sender uid32
            long messageTopSid = reader.readUint32();
            long messageSubSid = reader.readUint32();
            if (messageTopSid != topSid || messageSubSid != subSid) return null;
            int chatLength = reader.readUint16();
            int chatEnd = reader.offset + chatLength;
            reader.readUint32(); // font effects
            reader.readUcs2String32(); // font name
            reader.readUint32(); // color
            reader.readUint32(); // font height
            String message = reader.readUcs2String32().trim();
            reader.readUint32(); // screen mode
            if (reader.offset > chatEnd) {
                throw new FormatException("YY 聊天正文长度越界");
            }
            reader.offset = chatEnd;
            reader.readString();
            reader.readString();
            String userName = "";
            if (reader.bytesAvailable() > 0) {
                userName = reader.readUtf8String().trim();
                long extraCount = reader.readUint32();
                for (long i = 0; i < extraCount; i++) {
                    reader.readUint16();
                    reader.readUtf8String();
                }
            }
            if (message.isEmpty()) return null;
            return new Chat(userName.isEmpty() ? "YY用户" : userName, message);
        }

        private byte[] buildAnonymousLogin() {
            Writer payload = new Writer();
            payload.writeString("");
            payload.writeUint32(0);
            payload.writeString("B8-97-5A-17-AD-4D");
            payload.writeString("B8-97-5A-17-AD-4D");
            payload.writeUint32(0);
            payload.writeString("yymwebh5");
            Writer writer = new Writer(ANON_LOGIN_REQ);
            writer.writeString("");
            writer.writeUint32(19822);
            writer.writeByteArray32(payload.takeBytes());
            return writer.takeBytes();
        }

        private byte[] buildApLogin() {
            Writer auth = new Writer();
            auth.writeString(username);
            auth.writeString(password);
            auth.writeUint32(2);
            auth.writeUint32(0);
            auth.writeUint32(0);
            auth.writeString("yytianlaitv");
            auth.writeString("B8-97-5A-17-AD-4D");
            auth.writeString("yymwebn_yymwebh5");
            auth.writeUint32(0);
            auth.writeUint32(0);
            auth.writeUint32(0);
            auth.writeUint32(0);
            auth.writeString(uuid);
            Writer writer = new Writer(AP_LOGIN_REQ);
            writer.writeByteArray32(auth.takeBytes());
            writer.writeUint32(APPLICATION_ID);
            writer.writeUint64(uid);
            writer.writeBool(false);
            writer.writeByteArray(new byte[0]);
            writer.writeByteArray(cookie);
            writer.writeString("259:0");
            writer.writeString("");
            writer.writeString("");
            writer.writeString("");
            writer.writeUint8(0);
            writer.writeUint32(0);
            writer.writeUint32(0);
            writer.writeUint32(0xFFFFFFFFL);
            writer.writeString("");
            writer.writeUint32(1);
            writer.writeString("BCIFVer");
            writer.writeString("V2");
            return writer.takeBytes();
        }

        private byte[] buildAppIdSubscription() {
            int[] appIds = {31, 101, 102, 103, 17};
            Writer writer = new Writer(SUBSCRIBE_APP_IDS);
            writer.writeUint64(uid);
            writer.writeUint32(appIds.length);
            for (int appId : appIds) writer.writeUint32(appId);
            return writer.takeBytes();
        }

        private byte[] buildJoinChannel() {
            Writer payload = new Writer();
            payload.writeUint32(uid & 0xFFFFFFFFL);
            payload.writeUint32(topSid);
            payload.writeUint32(subSid);
            payload.writeUint32(2);
            payload.writeUint32(2);
            payload.writeString("0");
            payload.writeUint32(3);
            payload.writeString("1");
            payload.writeUint64(uid);
            return buildChannelRouter(JOIN_CHANNEL_REQ, "channelAuther", payload.takeBytes());
        }

        private byte[] buildChannelRouter(int realUri, String serviceName, byte[] payload) {
            Writer topSidWriter = new Writer();
            topSidWriter.writeUint32(topSid);
            String traceId = "F" + uid + "_yymwebh5_" + (Math.abs(uuid.hashCode()) % 100000) + "_" + (traceSequence++);
            List<Object[]> extensions = new ArrayList<>();
            extensions.add(new Object[]{1, topSidWriter.takeBytes()});
            extensions.add(new Object[]{103, traceId});
            byte[] headers = buildRouterHeaders(realUri, serviceName, extensions);
            Writer writer = new Writer(CHANNEL_ROUTER_REQ);
            writer.writeString("");
            writer.writeUint32(realUri);
            writer.writeUint16(0);
            writer.writeByteArray32(payload);
            writer.writeByteArray32(headers);
            return writer.takeBytes();
        }

        private byte[] buildRouterHeaders(int realUri, String serviceName, List<Object[]> extensions) {
            Writer writer = new Writer();
            writer.writeUint32(0x01000008);
            writer.writeUint32(realUri);
            writer.writeUint32(0x02000010);
            writer.writeUint32(APPLICATION_ID);
            writer.writeUint64(uid);
            writer.writeUint32(0x0400000C);
            writer.writeUint32(0);
            writer.writeUint32(0);
            writer.writeUint32(0x05000008);
            writer.writeUint32(0);
            int routeSectionLength = 22 + serviceName.length();
            writer.writeUint32(0x06000000 | routeSectionLength);
            writer.writeUint32(0);
            writer.writeUint16(0);
            writer.writeUint32(0);
            writer.writeString(serviceName);
            writer.writeUint32(0);
            writer.writeString("");
            int extensionSectionLength = 8;
            for (Object[] extension : extensions) {
                int valueLength = extension[1] instanceof byte[]
                        ? ((byte[]) extension[1]).length
                        : ((String) extension[1]).length();
                extensionSectionLength += 4 + 2 + valueLength;
            }
            writer.writeUint32(0x07000000 | extensionSectionLength);
            writer.writeUint32(extensions.size());
            for (Object[] extension : extensions) {
                writer.writeUint32((Integer) extension[0]);
                if (extension[1] instanceof byte[]) {
                    writer.writeByteArray((byte[]) extension[1]);
                } else {
                    writer.writeString((String) extension[1]);
                }
            }
            writer.writeUint32(0x08000006);
            writer.writeString("");
            writer.writeUint32(0xFF787878L);
            return writer.takeBytes();
        }

        private byte[] buildUserGroupSubscription(boolean includeChannelGroups) {
            long[][] groups = includeChannelGroups
                    ? new long[][]{
                    {1, 0, topSid, 0},
                    {2, 0, subSid, 0},
                    {1024, 259, subSid, topSid},
                    {768, 259, 0, topSid},
                    {256, 259, 0, topSid},
                    {256, 259, subSid, topSid}}
                    : new long[][]{
                    {1, 0, topSid, 0},
                    {2, 0, subSid, 0}};
            Writer writer = new Writer(JOIN_USER_GROUP);
            writer.writeUint64(uid);
            writer.writeUint32(groups.length);
            for (long[] group : groups) {
                for (long value : group) writer.writeUint32(value);
            }
            writer.writeString("");
            return writer.takeBytes();
        }

        private void fail(Batch batch, String message) {
            phase = Phase.FAILED;
            if (batch.failure == null) batch.failure = message;
        }

        private static boolean isSuccess(long code) {
            return code == 0 || code == 200;
        }
    }
}
