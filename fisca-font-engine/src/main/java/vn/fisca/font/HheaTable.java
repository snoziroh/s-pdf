package vn.fisca.font;

/** The 'hhea' table: horizontal layout metrics in font design units. */
public record HheaTable(int ascender, int descender, int lineGap, int advanceWidthMax, int numberOfHMetrics) {

    private static final int LENGTH = 36;

    static HheaTable parse(FontDataReader table, int numGlyphs) {
        if (table.length() < LENGTH) {
            throw new FontFormatException("'hhea' table is " + table.length() + " bytes; at least " + LENGTH + " needed");
        }
        table.skip(4); // version
        int ascender = table.fword();
        int descender = table.fword();
        int lineGap = table.fword();
        int advanceWidthMax = table.ufword();
        int numberOfHMetrics = table.u16At(34);
        if (numberOfHMetrics < 1 || numberOfHMetrics > numGlyphs) {
            throw new FontFormatException(
                    "numberOfHMetrics " + numberOfHMetrics + " outside 1.." + numGlyphs + " (numGlyphs)");
        }
        return new HheaTable(ascender, descender, lineGap, advanceWidthMax, numberOfHMetrics);
    }
}
