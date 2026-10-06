package vn.fisca.font;

/**
 * Font-wide metrics in font design units (divide by {@code unitsPerEm} for em fractions). hhea and head values are
 * always present; the OS/2 values (typo/win/weight/width/fsSelection/familyClass/xHeight/capHeight) are 0 when the
 * font has no OS/2 table or one too short or old to hold them ({@code hasOs2Metrics} covers typo and win). The post
 * values are 0/false without a 'post' table.
 *
 * @param italicAngle counter-clockwise degrees from vertical, negative for a right-leaning font
 */
public record FontMetrics(int unitsPerEm,
                          int ascender, int descender, int lineGap, int advanceWidthMax,
                          int xMin, int yMin, int xMax, int yMax,
                          int weightClass, int widthClass, int fsSelection,
                          int typoAscender, int typoDescender, int typoLineGap, int winAscent, int winDescent,
                          boolean hasOs2Metrics,
                          double italicAngle, boolean fixedPitch, int familyClass, int xHeight, int capHeight) {
}
