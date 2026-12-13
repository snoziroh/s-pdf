package vn.fisca.font.cff;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A parsed CFF DICT. Operators are keyed as their byte value, or 1200 + the second byte for two-byte operators (so
 * {@code 12 30}, ROS, is 1230). Each entry keeps its operands both as numbers and as the raw operand bytes, so
 * entries can be copied verbatim into a rewritten DICT.
 */
final class CffDict {

    static final int VERSION = 0, NOTICE = 1, FULL_NAME = 2, FAMILY_NAME = 3, WEIGHT = 4, FONT_BBOX = 5;
    static final int UNIQUE_ID = 13, XUID = 14, CHARSET = 15, ENCODING = 16, CHAR_STRINGS = 17, PRIVATE = 18;
    static final int SUBRS = 19, DEFAULT_WIDTH_X = 20, NOMINAL_WIDTH_X = 21;
    static final int COPYRIGHT = 1200, FONT_MATRIX = 1207, SYNTHETIC_BASE = 1220, POSTSCRIPT = 1221,
            BASE_FONT_NAME = 1222, BASE_FONT_BLEND = 1223, ROS = 1230, CID_FONT_VERSION = 1231,
            CID_FONT_REVISION = 1232, CID_FONT_TYPE = 1233, CID_COUNT = 1234, UID_BASE = 1235, FD_ARRAY = 1236,
            FD_SELECT = 1237, FONT_NAME = 1238;

    /** Most operands any operator takes (BlueValues and friends hold at most 14; leave room). */
    private static final int MAX_OPERANDS = 48;

    record Entry(double[] operands, byte[] raw) {
        int intAt(int index) {
            if (index >= operands.length) {
                throw new FontFormatException("CFF DICT operator lacks operand " + index);
            }
            return (int) operands[index];
        }
    }

    private final Map<Integer, Entry> entries;

    private CffDict(Map<Integer, Entry> entries) {
        this.entries = entries;
    }

    static CffDict parse(FontDataReader reader) {
        Map<Integer, Entry> entries = new LinkedHashMap<>();
        List<Double> operands = new ArrayList<>();
        int operandStart = reader.position();
        while (reader.remaining() > 0) {
            int b0 = reader.u8();
            if (b0 <= 21) {
                int op = b0;
                if (b0 == 12) {
                    op = 1200 + reader.u8();
                }
                int operandEnd = reader.position() - (b0 == 12 ? 2 : 1);
                int here = reader.position();
                reader.seek(operandStart);
                byte[] raw = reader.bytes(operandEnd - operandStart);
                reader.seek(here);
                double[] values = new double[operands.size()];
                for (int i = 0; i < values.length; i++) {
                    values[i] = operands.get(i);
                }
                entries.put(op, new Entry(values, raw));
                operands.clear();
                operandStart = reader.position();
            } else {
                if (operands.size() >= MAX_OPERANDS) {
                    throw new FontFormatException("CFF DICT has more than " + MAX_OPERANDS + " operands");
                }
                operands.add(readOperand(reader, b0));
            }
        }
        if (!operands.isEmpty()) {
            throw new FontFormatException("CFF DICT ends with operands but no operator");
        }
        return new CffDict(entries);
    }

    private static double readOperand(FontDataReader reader, int b0) {
        if (b0 == 28) {
            return reader.i16();
        }
        if (b0 == 29) {
            return reader.i32();
        }
        if (b0 == 30) {
            return readReal(reader);
        }
        if (b0 >= 32 && b0 <= 246) {
            return b0 - 139;
        }
        if (b0 >= 247 && b0 <= 250) {
            return (b0 - 247) * 256 + reader.u8() + 108;
        }
        if (b0 >= 251 && b0 <= 254) {
            return -(b0 - 251) * 256 - reader.u8() - 108;
        }
        throw new FontFormatException("Reserved CFF DICT byte " + b0);
    }

    private static double readReal(FontDataReader reader) {
        StringBuilder text = new StringBuilder();
        while (true) {
            int b = reader.u8();
            for (int nibble : new int[] {b >> 4, b & 0xF}) {
                switch (nibble) {
                    case 0xA -> text.append('.');
                    case 0xB -> text.append('E');
                    case 0xC -> text.append("E-");
                    case 0xE -> text.append('-');
                    case 0xF -> {
                        try {
                            return text.isEmpty() ? 0 : Double.parseDouble(text.toString());
                        } catch (NumberFormatException e) {
                            throw new FontFormatException("Malformed CFF real number " + text);
                        }
                    }
                    case 0xD -> throw new FontFormatException("Reserved nibble in CFF real number");
                    default -> text.append((char) ('0' + nibble));
                }
            }
            if (text.length() > 64) {
                throw new FontFormatException("CFF real number too long");
            }
        }
    }

    boolean has(int op) {
        return entries.containsKey(op);
    }

    Entry get(int op) {
        return entries.get(op);
    }

    int intValue(int op, int fallback) {
        Entry entry = entries.get(op);
        return entry == null || entry.operands().length == 0 ? fallback : (int) entry.operands()[0];
    }

    double numberValue(int op, double fallback) {
        Entry entry = entries.get(op);
        return entry == null || entry.operands().length == 0 ? fallback : entry.operands()[0];
    }

    double[] numbers(int op) {
        Entry entry = entries.get(op);
        return entry == null ? null : entry.operands().clone();
    }

    Map<Integer, Entry> entries() {
        return entries;
    }

    /** Writes DICT entries in order. */
    static final class Writer {
        private final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Writer copy(int op, Entry entry) {
            out.writeBytes(entry.raw());
            operator(op);
            return this;
        }

        /** Integers in the fixed 5-byte form, so offsets can be filled in after the size is known. */
        Writer fixedInts(int op, int... values) {
            for (int value : values) {
                out.write(29);
                out.write(value >> 24);
                out.write(value >> 16);
                out.write(value >> 8);
                out.write(value);
            }
            operator(op);
            return this;
        }

        Writer ints(int op, int... values) {
            for (int value : values) {
                writeInt(value);
            }
            operator(op);
            return this;
        }

        private void writeInt(int value) {
            if (value >= -107 && value <= 107) {
                out.write(value + 139);
            } else if (value >= 108 && value <= 1131) {
                int v = value - 108;
                out.write((v >> 8) + 247);
                out.write(v);
            } else if (value >= -1131 && value <= -108) {
                int v = -value - 108;
                out.write((v >> 8) + 251);
                out.write(v);
            } else if (value >= -32768 && value <= 32767) {
                out.write(28);
                out.write(value >> 8);
                out.write(value);
            } else {
                out.write(29);
                out.write(value >> 24);
                out.write(value >> 16);
                out.write(value >> 8);
                out.write(value);
            }
        }

        private void operator(int op) {
            if (op >= 1200) {
                out.write(12);
                out.write(op - 1200);
            } else {
                out.write(op);
            }
        }

        byte[] toByteArray() {
            return out.toByteArray();
        }
    }

    @Override
    public String toString() {
        StringBuilder text = new StringBuilder("{");
        entries.forEach((op, entry) -> text.append(op).append('=').append(Arrays.toString(entry.operands())).append(' '));
        return text.append('}').toString();
    }
}
