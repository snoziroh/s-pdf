package vn.fisca.font;

/**
 * The 'loca' table: numGlyphs + 1 offsets into 'glyf', short (uint16 x 2) or long (uint32). Offsets must not
 * decrease and must not pass the end of 'glyf'.
 */
public final class LocaTable {

    private final long[] offsets;

    private LocaTable(long[] offsets) {
        this.offsets = offsets;
    }

    static LocaTable parse(FontDataReader table, int indexToLocFormat, int numGlyphs, long glyfLength) {
        int entries = numGlyphs + 1;
        long needed = (long) entries * (indexToLocFormat == 0 ? 2 : 4);
        if (table.length() < needed) {
            throw new FontFormatException("'loca' table is " + table.length() + " bytes; " + needed + " needed for "
                    + numGlyphs + " glyphs");
        }
        long[] offsets = new long[entries];
        for (int i = 0; i < entries; i++) {
            offsets[i] = indexToLocFormat == 0 ? 2L * table.u16() : table.u32();
            if (offsets[i] > glyfLength) {
                throw new FontFormatException("'loca' offset " + offsets[i] + " for glyph " + i
                        + " is past the end of 'glyf' (" + glyfLength + " bytes)");
            }
            if (i > 0 && offsets[i] < offsets[i - 1]) {
                throw new FontFormatException("'loca' offsets decrease at glyph " + i);
            }
        }
        return new LocaTable(offsets);
    }

    public int glyphCount() {
        return offsets.length - 1;
    }

    public GlyphLocation glyphLocation(int glyphId) {
        if (glyphId < 0 || glyphId >= glyphCount()) {
            throw new IllegalArgumentException("Glyph id " + glyphId + " outside 0.." + (glyphCount() - 1));
        }
        return new GlyphLocation(offsets[glyphId], offsets[glyphId + 1] - offsets[glyphId]);
    }
}
