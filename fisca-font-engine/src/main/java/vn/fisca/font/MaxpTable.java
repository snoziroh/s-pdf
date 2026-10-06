package vn.fisca.font;

/** The 'maxp' table; only the glyph count is read. A glyph count is a uint16, so it is at most 65535. */
public record MaxpTable(int numGlyphs) {

    static MaxpTable parse(FontDataReader table) {
        if (table.length() < 6) {
            throw new FontFormatException("'maxp' table is " + table.length() + " bytes; at least 6 needed");
        }
        table.skip(4); // version
        int numGlyphs = table.u16();
        if (numGlyphs < 1) {
            throw new FontFormatException("A font needs at least the .notdef glyph; numGlyphs is 0");
        }
        return new MaxpTable(numGlyphs);
    }
}
