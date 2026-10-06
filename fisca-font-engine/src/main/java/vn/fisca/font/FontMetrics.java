package vn.fisca.font;

/**
 * Font-wide metrics in font design units (divide by {@code unitsPerEm} for em fractions). hhea values are always
 * present; the typo/win/weight/width/fsSelection values come from OS/2 and are 0 when the font has no OS/2 table or a
 * table too short to hold them ({@code hasOs2Metrics}).
 */
public record FontMetrics(int unitsPerEm,
                          int ascender, int descender, int lineGap, int advanceWidthMax,
                          int xMin, int yMin, int xMax, int yMax,
                          int weightClass, int widthClass, int fsSelection,
                          int typoAscender, int typoDescender, int typoLineGap, int winAscent, int winDescent,
                          boolean hasOs2Metrics) {
}
