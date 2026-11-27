package com.fongmi.android.tv.live.platforms.danmaku;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;

/**
 * Minimal TARS/JCE codec covering exactly what the huya danmaku protocol
 * needs, ported from pure_live's lib/core/tars/codec streams:
 * head byte = (tag &lt;&lt; 4) | type, tag &gt;= 15 uses 0xF0|type + tag byte;
 * integers pick the smallest wire type (0 -&gt; ZERO_TAG); strings are
 * STRING1 (&lt;=255 bytes) or STRING4; byte arrays are SIMPLE_LIST of BYTE.
 */
public final class TarsCodec {

    public static final int BYTE = 0;
    public static final int SHORT = 1;
    public static final int INT = 2;
    public static final int LONG = 3;
    public static final int FLOAT = 4;
    public static final int DOUBLE = 5;
    public static final int STRING1 = 6;
    public static final int STRING4 = 7;
    public static final int MAP = 8;
    public static final int LIST = 9;
    public static final int STRUCT_BEGIN = 10;
    public static final int STRUCT_END = 11;
    public static final int ZERO_TAG = 12;
    public static final int SIMPLE_LIST = 13;

    private TarsCodec() {
    }

    public static class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        public Writer writeHead(int type, int tag) {
            if (tag < 15) {
                out.write((tag << 4) | type);
            } else {
                out.write(0xF0 | type);
                out.write(tag);
            }
            return this;
        }

        public Writer writeInt(long value, int tag) {
            if (value == 0) {
                writeHead(ZERO_TAG, tag);
            } else if (value >= -128 && value <= 127) {
                writeHead(BYTE, tag);
                out.write((byte) value);
            } else if (value >= -32768 && value <= 32767) {
                writeHead(SHORT, tag);
                out.write((byte) (value >> 8));
                out.write((byte) value);
            } else if (value >= Integer.MIN_VALUE && value <= Integer.MAX_VALUE) {
                writeHead(INT, tag);
                writeInt32((int) value);
            } else {
                writeHead(LONG, tag);
                writeInt64(value);
            }
            return this;
        }

        private void writeInt32(int value) {
            out.write((byte) (value >> 24));
            out.write((byte) (value >> 16));
            out.write((byte) (value >> 8));
            out.write((byte) value);
        }

        private void writeInt64(long value) {
            for (int shift = 56; shift >= 0; shift -= 8) out.write((byte) (value >> shift));
        }

        public Writer writeString(String value, int tag) {
            byte[] bytes = (value == null ? "" : value).getBytes(StandardCharsets.UTF_8);
            if (bytes.length <= 255) {
                writeHead(STRING1, tag);
                out.write(bytes.length);
            } else {
                writeHead(STRING4, tag);
                writeInt32(bytes.length);
            }
            out.write(bytes, 0, bytes.length);
            return this;
        }

        public Writer writeBytes(byte[] bytes, int tag) {
            writeHead(SIMPLE_LIST, tag);
            writeHead(BYTE, 0);
            writeInt(bytes == null ? 0 : bytes.length, 0);
            if (bytes != null) out.write(bytes, 0, bytes.length);
            return this;
        }

        public Writer writeStringList(java.util.List<String> values, int tag) {
            writeHead(LIST, tag);
            writeInt(values == null ? 0 : values.size(), 0);
            if (values != null) for (String value : values) writeString(value, 0);
            return this;
        }

        public byte[] toBytes() {
            return out.toByteArray();
        }
    }

    public static class Reader {
        private final byte[] data;
        private int pos;

        public Reader(byte[] data) {
            this.data = data == null ? new byte[0] : data;
        }

        private int[] peekHead() {
            if (pos >= data.length) return null;
            int b = data[pos] & 0xFF;
            int type = b & 0x0F;
            int tag = (b >> 4) & 0x0F;
            if (tag == 15) {
                if (pos + 1 >= data.length) return null;
                tag = data[pos + 1] & 0xFF;
            }
            return new int[]{type, tag};
        }

        private int headSize() {
            int b = data[pos] & 0xFF;
            return ((b >> 4) & 0x0F) == 15 ? 2 : 1;
        }

        private int[] readHead() {
            int[] head = peekHead();
            if (head == null) throw new IllegalStateException("TARS: unexpected end of data");
            pos += headSize();
            return head;
        }

        /** Positions the reader at the head of field [tag]; false when absent. */
        public boolean skipToTag(int tag) {
            while (pos < data.length) {
                int[] head = peekHead();
                if (head == null) return false;
                if (head[1] == tag) return true;
                if (head[1] > tag || head[0] == STRUCT_END) return false;
                pos += headSize();
                skipField(head[0]);
            }
            return false;
        }

        private void skipField(int type) {
            switch (type) {
                case BYTE:
                    pos += 1;
                    break;
                case SHORT:
                    pos += 2;
                    break;
                case INT:
                case FLOAT:
                    pos += 4;
                    break;
                case LONG:
                case DOUBLE:
                    pos += 8;
                    break;
                case STRING1: {
                    int len = data[pos] & 0xFF;
                    pos += 1 + len;
                    break;
                }
                case STRING4: {
                    int len = readInt32Raw();
                    pos += len;
                    break;
                }
                case MAP: {
                    int size = (int) readIntValue(readHead()[0]);
                    for (int i = 0; i < size * 2; i++) skipNextField();
                    break;
                }
                case LIST: {
                    int size = (int) readIntValue(readHead()[0]);
                    for (int i = 0; i < size; i++) skipNextField();
                    break;
                }
                case STRUCT_BEGIN:
                    skipStructBody();
                    break;
                case SIMPLE_LIST: {
                    readHead(); // inner BYTE head
                    int size = (int) readIntValue(readHead()[0]);
                    pos += size;
                    break;
                }
                case STRUCT_END:
                case ZERO_TAG:
                default:
                    break;
            }
            if (pos > data.length) pos = data.length;
        }

        private void skipNextField() {
            int[] head = readHead();
            skipField(head[0]);
        }

        private void skipStructBody() {
            while (pos < data.length) {
                int[] head = readHead();
                if (head[0] == STRUCT_END) return;
                skipField(head[0]);
            }
        }

        private int readInt32Raw() {
            int value = ((data[pos] & 0xFF) << 24) | ((data[pos + 1] & 0xFF) << 16) | ((data[pos + 2] & 0xFF) << 8) | (data[pos + 3] & 0xFF);
            pos += 4;
            return value;
        }

        /** Reads an integer value whose head has already been consumed. */
        private long readIntValue(int type) {
            switch (type) {
                case ZERO_TAG:
                    return 0;
                case BYTE:
                    return data[pos++];
                case SHORT: {
                    int value = (short) (((data[pos] & 0xFF) << 8) | (data[pos + 1] & 0xFF));
                    pos += 2;
                    return value;
                }
                case INT:
                case FLOAT:
                    return readInt32Raw();
                case LONG:
                case DOUBLE: {
                    long value = 0;
                    for (int i = 0; i < 8; i++) value = (value << 8) | (data[pos++] & 0xFF);
                    return value;
                }
                default:
                    return 0;
            }
        }

        public long readInt(int tag, long defaultValue) {
            if (!skipToTag(tag)) return defaultValue;
            int[] head = readHead();
            return readIntValue(head[0]);
        }

        public String readString(int tag, String defaultValue) {
            if (!skipToTag(tag)) return defaultValue;
            int[] head = readHead();
            int len;
            if (head[0] == STRING1) {
                len = data[pos++] & 0xFF;
            } else if (head[0] == STRING4) {
                len = readInt32Raw();
            } else {
                return defaultValue;
            }
            String value = new String(data, pos, Math.min(len, data.length - pos), StandardCharsets.UTF_8);
            pos += len;
            return value;
        }

        public byte[] readBytes(int tag) {
            if (!skipToTag(tag)) return new byte[0];
            int[] head = readHead();
            if (head[0] == SIMPLE_LIST) {
                readHead(); // inner BYTE head
                int size = (int) readIntValue(readHead()[0]);
                return copy(size);
            }
            if (head[0] == LIST) {
                int size = (int) readIntValue(readHead()[0]);
                byte[] out = new byte[size];
                for (int i = 0; i < size; i++) {
                    readHead();
                    out[i] = data[pos++];
                }
                return out;
            }
            return new byte[0];
        }

        private byte[] copy(int size) {
            int available = Math.max(0, Math.min(size, data.length - pos));
            byte[] out = new byte[available];
            System.arraycopy(data, pos, out, 0, available);
            pos += size;
            return out;
        }

        /** Returns a reader over the inner content of the struct at [tag], or null. */
        public Reader readStruct(int tag) {
            if (!skipToTag(tag)) return null;
            int[] head = peekHead();
            if (head == null || head[0] != STRUCT_BEGIN) return null;
            pos += headSize();
            int contentStart = pos;
            int depth = 1;
            int scan = pos;
            while (scan < data.length) {
                int b = data[scan] & 0xFF;
                int type = b & 0x0F;
                int hTag = (b >> 4) & 0x0F;
                int hSize = hTag == 15 ? 2 : 1;
                if (type == STRUCT_BEGIN) depth++;
                if (type == STRUCT_END) {
                    depth--;
                    if (depth == 0) {
                        byte[] inner = new byte[scan - contentStart];
                        System.arraycopy(data, contentStart, inner, 0, inner.length);
                        pos = scan + hSize;
                        return new Reader(inner);
                    }
                }
                // Advance past this field using a scratch reader.
                Reader scratch = new Reader(data);
                scratch.pos = scan + hSize;
                scratch.skipField(type);
                scan = scratch.pos;
            }
            return null;
        }

        /** Reads a list of structs at [tag]; each element reader covers its inner content. */
        public java.util.List<Reader> readStructList(int tag) {
            java.util.List<Reader> result = new java.util.ArrayList<>();
            if (!skipToTag(tag)) return result;
            int[] head = readHead();
            if (head[0] != LIST) return result;
            int[] sizeHead = readHead();
            int size = (int) readIntValue(sizeHead[0]);
            for (int i = 0; i < size; i++) {
                int[] elemHead = peekHead();
                if (elemHead == null || elemHead[0] != STRUCT_BEGIN) break;
                Reader inner = readStructAtCursor();
                if (inner != null) result.add(inner);
            }
            return result;
        }

        private Reader readStructAtCursor() {
            int[] head = peekHead();
            if (head == null || head[0] != STRUCT_BEGIN) return null;
            pos += headSize();
            int contentStart = pos;
            int depth = 1;
            int scan = pos;
            while (scan < data.length) {
                int b = data[scan] & 0xFF;
                int type = b & 0x0F;
                int hTag = (b >> 4) & 0x0F;
                int hSize = hTag == 15 ? 2 : 1;
                if (type == STRUCT_BEGIN) depth++;
                if (type == STRUCT_END) {
                    depth--;
                    if (depth == 0) {
                        byte[] inner = new byte[scan - contentStart];
                        System.arraycopy(data, contentStart, inner, 0, inner.length);
                        pos = scan + hSize;
                        return new Reader(inner);
                    }
                }
                Reader scratch = new Reader(data);
                scratch.pos = scan + hSize;
                scratch.skipField(type);
                scan = scratch.pos;
            }
            return null;
        }
    }
}
