package com.fongmi.android.tv.live.platforms.danmaku;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimal protobuf wire reader/writer covering the field shapes in
 * douyin's proto/douyin.proto (varint, length-delimited, fixed32/64 skip).
 */
public final class ProtoWire {

    private ProtoWire() {
    }

    public static class Field {
        public final int number;
        public final int wireType;
        public long varint;
        public byte[] bytes;

        Field(int number, int wireType) {
            this.number = number;
            this.wireType = wireType;
        }

        public String asString() {
            return bytes == null ? "" : new String(bytes, StandardCharsets.UTF_8);
        }
    }

    public static List<Field> parse(byte[] data) {
        List<Field> fields = new ArrayList<>();
        if (data == null) return fields;
        int[] pos = {0};
        while (pos[0] < data.length) {
            long tag = readVarint(data, pos);
            if (tag < 0) break;
            int number = (int) (tag >> 3);
            int wireType = (int) (tag & 7);
            Field field = new Field(number, wireType);
            switch (wireType) {
                case 0:
                    field.varint = readVarint(data, pos);
                    if (field.varint < 0) return fields;
                    break;
                case 1:
                    field.bytes = readBytes(data, pos, 8);
                    break;
                case 2: {
                    long len = readVarint(data, pos);
                    if (len < 0 || len > data.length) return fields;
                    field.bytes = readBytes(data, pos, (int) len);
                    break;
                }
                case 5:
                    field.bytes = readBytes(data, pos, 4);
                    break;
                default:
                    return fields;
            }
            if (field.bytes == null && wireType != 0) return fields;
            fields.add(field);
        }
        return fields;
    }

    private static byte[] readBytes(byte[] data, int[] pos, int length) {
        if (length < 0 || pos[0] + length > data.length) return null;
        byte[] out = new byte[length];
        System.arraycopy(data, pos[0], out, 0, length);
        pos[0] += length;
        return out;
    }

    private static long readVarint(byte[] data, int[] pos) {
        long result = 0;
        int shift = 0;
        while (pos[0] < data.length && shift < 70) {
            int b = data[pos[0]++] & 0xFF;
            result |= (long) (b & 0x7F) << shift;
            if ((b & 0x80) == 0) return result;
            shift += 7;
        }
        return -1;
    }

    public static Field first(List<Field> fields, int number) {
        for (Field field : fields) if (field.number == number) return field;
        return null;
    }

    public static class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        public Writer writeVarintField(int number, long value) {
            writeTag(number, 0);
            writeVarint(value);
            return this;
        }

        public Writer writeBytesField(int number, byte[] value) {
            writeTag(number, 2);
            writeVarint(value == null ? 0 : value.length);
            if (value != null) out.write(value, 0, value.length);
            return this;
        }

        public Writer writeStringField(int number, String value) {
            return writeBytesField(number, value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8));
        }

        private void writeTag(int number, int wireType) {
            writeVarint(((long) number << 3) | wireType);
        }

        private void writeVarint(long value) {
            long v = value;
            while (true) {
                if ((v & ~0x7FL) == 0) {
                    out.write((int) v);
                    return;
                }
                out.write((int) ((v & 0x7F) | 0x80));
                v >>>= 7;
            }
        }

        public byte[] toBytes() {
            return out.toByteArray();
        }
    }
}
