package vn.fisca.font.subset;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;

import java.nio.ByteBuffer;
import java.util.SortedSet;

/**
 * Builds the subset 'hmtx' from the original's advances and left side bearings, which are copied, never recomputed.
 * Every subset glyph gets a full (advance, lsb) pair, so hhea.numberOfHMetrics becomes the subset glyph count; the
 * run of bearing-only entries is not reproduced (valid, and simpler to verify).
 */
final class HmtxSubsetBuilder {

    private HmtxSubsetBuilder() {
    }

    static byte[] build(FontDataReader hmtx, int numberOfHMetrics, int numGlyphs, SortedSet<Integer> oldGlyphIds) {
        if (numberOfHMetrics < 1 || numberOfHMetrics > numGlyphs) {
            throw new FontFormatException("numberOfHMetrics " + numberOfHMetrics + " outside 1.." + numGlyphs);
        }
        long needed = 4L * numberOfHMetrics + 2L * (numGlyphs - numberOfHMetrics);
        if (hmtx.length() < needed) {
            throw new FontFormatException("'hmtx' table is " + hmtx.length() + " bytes; " + needed + " needed");
        }
        ByteBuffer out = ByteBuffer.allocate(4 * oldGlyphIds.size());
        for (int glyph : oldGlyphIds) {
            if (glyph < numberOfHMetrics) {
                out.putShort((short) hmtx.u16At(4L * glyph));
                out.putShort((short) hmtx.u16At(4L * glyph + 2));
            } else {
                out.putShort((short) hmtx.u16At(4L * (numberOfHMetrics - 1)));
                out.putShort((short) hmtx.u16At(4L * numberOfHMetrics + 2L * (glyph - numberOfHMetrics)));
            }
        }
        return out.array();
    }
}
