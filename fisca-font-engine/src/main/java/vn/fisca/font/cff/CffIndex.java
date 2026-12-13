package vn.fisca.font.cff;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;

import java.io.ByteArrayOutputStream;
import java.util.List;

/**
 * A CFF INDEX: a count, an offset array and the object data. {@link #read} validates every offset against the data
 * window, so items can be sliced without further checks.
 */
public final class CffIndex {

    /** Largest item count accepted; CFF counts are 16-bit (CFF2's 32-bit counts are not read here). */
    static final int MAX_COUNT = 0xFFFF;

    private final FontDataReader data;
    private final int[] offsets;
    private final int end;

    private CffIndex(FontDataReader data, int[] offsets, int end) {
        this.data = data;
        this.offsets = offsets;
        this.end = end;
    }

    static CffIndex empty(FontDataReader cff, int at) {
        return new CffIndex(cff, new int[] {0}, at);
    }

    /** Reads the INDEX starting at {@code at} in {@code cff}. */
    static CffIndex read(FontDataReader cff, int at) {
        cff.seek(at);
        int count = cff.u16();
        if (count == 0) {
            return new CffIndex(cff, new int[] {0}, at + 2);
        }
        int offSize = cff.u8();
        if (offSize < 1 || offSize > 4) {
            throw new FontFormatException("CFF INDEX offSize " + offSize + " outside 1..4");
        }
        long[] raw = new long[count + 1];
        for (int i = 0; i <= count; i++) {
            long value = 0;
            for (int b = 0; b < offSize; b++) {
                value = (value << 8) | cff.u8();
            }
            raw[i] = value;
        }
        int dataStart = cff.position() - 1; // offsets are 1-based
        if (raw[0] != 1) {
            throw new FontFormatException("CFF INDEX first offset " + raw[0] + " is not 1");
        }
        int[] offsets = new int[count + 1];
        for (int i = 0; i <= count; i++) {
            if (i > 0 && raw[i] < raw[i - 1]) {
                throw new FontFormatException("CFF INDEX offsets decrease at item " + i);
            }
            long absolute = dataStart + raw[i];
            if (absolute > cff.length()) {
                throw new FontFormatException("CFF INDEX item " + i + " runs past the CFF data");
            }
            offsets[i] = (int) absolute;
        }
        return new CffIndex(cff, offsets, offsets[count]);
    }

    public int count() {
        return offsets.length - 1;
    }

    /** First byte after the INDEX. */
    int end() {
        return end;
    }

    public int length(int item) {
        check(item);
        return offsets[item + 1] - offsets[item];
    }

    public FontDataReader item(int item) {
        check(item);
        return data.slice(offsets[item], offsets[item + 1] - offsets[item]);
    }

    public byte[] bytes(int item) {
        FontDataReader reader = item(item);
        return reader.bytes(reader.length());
    }

    private void check(int item) {
        if (item < 0 || item >= count()) {
            throw new FontFormatException("CFF INDEX item " + item + " outside 0.." + (count() - 1));
        }
    }

    /** Serialises {@code items} as an INDEX with the smallest offset size. */
    static byte[] write(List<byte[]> items) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int count = items.size();
        out.write(count >> 8);
        out.write(count);
        if (count == 0) {
            return out.toByteArray();
        }
        long total = 1;
        for (byte[] item : items) {
            total += item.length;
        }
        int offSize = total <= 0xFF ? 1 : total <= 0xFFFF ? 2 : total <= 0xFFFFFF ? 3 : 4;
        out.write(offSize);
        long offset = 1;
        writeOffset(out, offset, offSize);
        for (byte[] item : items) {
            offset += item.length;
            writeOffset(out, offset, offSize);
        }
        for (byte[] item : items) {
            out.writeBytes(item);
        }
        return out.toByteArray();
    }

    private static void writeOffset(ByteArrayOutputStream out, long value, int size) {
        for (int shift = (size - 1) * 8; shift >= 0; shift -= 8) {
            out.write((int) (value >> shift));
        }
    }
}
