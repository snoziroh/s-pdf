package vn.fisca.font;

import java.nio.ByteBuffer;

/** Builds synthetic TrueType collections from standalone fonts, so tests need no licensed {@code .ttc} file. */
public final class TestCollections {

    private TestCollections() {
    }

    /** A version 1.0 collection whose members are the given fonts, each placed whole with its table offsets shifted. */
    public static byte[] collection(byte[]... fonts) {
        return collection(0x00010000, fonts);
    }

    public static byte[] collection(int version, byte[]... fonts) {
        int headerSize = 12 + 4 * fonts.length;
        int[] starts = new int[fonts.length];
        int total = headerSize;
        for (int i = 0; i < fonts.length; i++) {
            total = (total + 3) & ~3;
            starts[i] = total;
            total += fonts[i].length;
        }
        ByteBuffer out = ByteBuffer.allocate(total);
        out.putInt(0x74746366).putInt(version).putInt(fonts.length);
        for (int start : starts) {
            out.putInt(start);
        }
        for (int i = 0; i < fonts.length; i++) {
            byte[] font = fonts[i].clone();
            ByteBuffer view = ByteBuffer.wrap(font);
            int tables = view.getShort(4) & 0xFFFF;
            for (int t = 0; t < tables; t++) {
                int at = 12 + t * 16 + 8;
                view.putInt(at, view.getInt(at) + starts[i]);
            }
            out.position(starts[i]);
            out.put(font);
        }
        return out.array();
    }
}
