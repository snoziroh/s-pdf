package vn.fisca.font.subset;

import vn.fisca.font.FontFormatException;
import vn.fisca.font.SfntFont;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.SortedMap;

/**
 * Assembles an SFNT file from table bodies: directory sorted by tag, every table 4-byte aligned with zero padding,
 * per-table checksums, then head.checkSumAdjustment. The 'head' body passed in must carry checkSumAdjustment 0; its
 * directory checksum is computed with 0 (as the specification says) and the adjustment is patched in last. Output
 * is a pure function of the input tables, so it is deterministic.
 */
final class SfntSubsetWriter {

    static final long CHECKSUM_MAGIC = 0xB1B0AFBAL;
    private static final int TRUETYPE_SCALER = 0x00010000;

    private SfntSubsetWriter() {
    }

    /** @param tables tag to body; iteration order is the tag order of the directory (ASCII), hence a SortedMap */
    static byte[] write(SortedMap<String, byte[]> tables) {
        int count = tables.size();
        long size = 12L + 16L * count;
        for (byte[] body : tables.values()) {
            size += (body.length + 3L) & ~3L;
        }
        if (size > SfntFont.MAX_FONT_BYTES) {
            throw new FontFormatException("Subset font of " + size + " bytes exceeds the " + SfntFont.MAX_FONT_BYTES
                    + "-byte limit");
        }
        byte[] head = tables.get("head");
        if (head == null || head.length < 12) {
            throw new IllegalArgumentException("A 'head' table is required");
        }

        int entrySelector = 31 - Integer.numberOfLeadingZeros(count);
        int searchRange = 16 << entrySelector;
        ByteBuffer out = ByteBuffer.allocate((int) size);
        out.putInt(TRUETYPE_SCALER).putShort((short) count).putShort((short) searchRange)
                .putShort((short) entrySelector).putShort((short) (16 * count - searchRange));

        int offset = 12 + 16 * count;
        int headOffset = -1;
        for (Map.Entry<String, byte[]> table : tables.entrySet()) {
            byte[] body = table.getValue();
            out.put(tagBytes(table.getKey())).putInt((int) checksum(body, 0, body.length)).putInt(offset)
                    .putInt(body.length);
            int position = out.position();
            out.position(offset).put(body);
            if (table.getKey().equals("head")) {
                headOffset = offset;
            }
            offset += (body.length + 3) & ~3;
            out.position(position);
        }
        byte[] file = out.array();
        long adjustment = (CHECKSUM_MAGIC - checksum(file, 0, file.length)) & 0xFFFFFFFFL;
        file[headOffset + 8] = (byte) (adjustment >> 24);
        file[headOffset + 9] = (byte) (adjustment >> 16);
        file[headOffset + 10] = (byte) (adjustment >> 8);
        file[headOffset + 11] = (byte) adjustment;
        return file;
    }

    /** Sum of big-endian uint32 words modulo 2^32; a trailing partial word is zero padded. */
    static long checksum(byte[] data, int offset, int length) {
        long sum = 0;
        int end = offset + length;
        for (int at = offset; at < end; at += 4) {
            long word = 0;
            for (int i = 0; i < 4; i++) {
                word = (word << 8) | (at + i < end ? data[at + i] & 0xFF : 0);
            }
            sum += word;
        }
        return sum & 0xFFFFFFFFL;
    }

    private static byte[] tagBytes(String tag) {
        return tag.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
    }
}
