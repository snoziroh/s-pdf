package vn.fisca.font;

/** The 'glyf' table, read only as far as each glyph's 10-byte header; outlines are not parsed. */
final class GlyfTable {

    private static final int HEADER_LENGTH = 10;

    private final FontDataReader table;
    private final LocaTable loca;

    GlyfTable(FontDataReader table, LocaTable loca) {
        this.table = table;
        this.loca = loca;
    }

    GlyphBounds bounds(int glyphId) {
        GlyphLocation location = loca.glyphLocation(glyphId);
        if (location.isEmpty()) {
            return GlyphBounds.EMPTY;
        }
        if (location.length() < HEADER_LENGTH) {
            throw new FontFormatException("Glyph " + glyphId + " has " + location.length()
                    + " bytes, fewer than its " + HEADER_LENGTH + "-byte header");
        }
        long at = location.offset();
        return new GlyphBounds(table.i16At(at), table.i16At(at + 2), table.i16At(at + 4), table.i16At(at + 6),
                table.i16At(at + 8));
    }
}
