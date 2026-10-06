package vn.fisca.font;

/**
 * The 'hmtx' table. The first numberOfHMetrics glyphs have an advance and a left side bearing each; every later glyph
 * reuses the last advance and has only its own left side bearing.
 */
public final class HmtxTable {

    private final int[] advances;
    private final int[] leftSideBearings;
    private final int numGlyphs;

    private HmtxTable(int[] advances, int[] leftSideBearings, int numGlyphs) {
        this.advances = advances;
        this.leftSideBearings = leftSideBearings;
        this.numGlyphs = numGlyphs;
    }

    static HmtxTable parse(FontDataReader table, int numberOfHMetrics, int numGlyphs) {
        long needed = 4L * numberOfHMetrics + 2L * (numGlyphs - numberOfHMetrics);
        if (table.length() < needed) {
            throw new FontFormatException("'hmtx' table is " + table.length() + " bytes; " + needed + " needed for "
                    + numberOfHMetrics + " metrics and " + numGlyphs + " glyphs");
        }
        int[] advances = new int[numberOfHMetrics];
        int[] bearings = new int[numGlyphs];
        for (int i = 0; i < numberOfHMetrics; i++) {
            advances[i] = table.ufword();
            bearings[i] = table.fword();
        }
        for (int i = numberOfHMetrics; i < numGlyphs; i++) {
            bearings[i] = table.fword();
        }
        return new HmtxTable(advances, bearings, numGlyphs);
    }

    public GlyphHorizontalMetrics metrics(int glyphId) {
        if (glyphId < 0 || glyphId >= numGlyphs) {
            throw new IllegalArgumentException("Glyph id " + glyphId + " outside 0.." + (numGlyphs - 1));
        }
        int advance = advances[Math.min(glyphId, advances.length - 1)];
        return new GlyphHorizontalMetrics(advance, leftSideBearings[glyphId]);
    }
}
