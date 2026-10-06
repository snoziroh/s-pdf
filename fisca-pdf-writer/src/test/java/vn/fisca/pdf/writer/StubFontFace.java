package vn.fisca.pdf.writer;

import vn.fisca.font.FontFace;
import vn.fisca.font.FontMetrics;
import vn.fisca.font.FontNames;
import vn.fisca.font.GlyphBounds;
import vn.fisca.font.GlyphHorizontalMetrics;

import java.util.function.IntUnaryOperator;

/** A font defined by lambdas, for testing writer logic without a real TrueType file. */
final class StubFontFace implements FontFace {

    private final int glyphCount;
    private final IntUnaryOperator glyphOf;
    private final FontMetrics metrics;
    private final GlyphBounds hBounds;

    StubFontFace(int glyphCount, IntUnaryOperator glyphOf, FontMetrics metrics, GlyphBounds hBounds) {
        this.glyphCount = glyphCount;
        this.glyphOf = glyphOf;
        this.metrics = metrics;
        this.hBounds = hBounds;
    }

    static StubFontFace mapping(int glyphCount, IntUnaryOperator glyphOf) {
        return new StubFontFace(glyphCount, glyphOf, metrics(1000, 0, 0), GlyphBounds.EMPTY);
    }

    /** All other values 0; typo/win/hhea set through the arguments of {@link #withMetrics}. */
    static FontMetrics metrics(int unitsPerEm, int ascender, int descender) {
        return new FontMetrics(unitsPerEm, ascender, descender, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, false,
                0, false, 0, 0, 0);
    }

    @Override
    public FontNames names() {
        return new FontNames("Stub", "Regular", "Stub", "Stub");
    }

    @Override
    public int unitsPerEm() {
        return metrics.unitsPerEm();
    }

    @Override
    public int glyphCount() {
        return glyphCount;
    }

    @Override
    public int glyphId(int codePoint) {
        return glyphOf.applyAsInt(codePoint);
    }

    @Override
    public GlyphHorizontalMetrics glyphMetrics(int glyphId) {
        return new GlyphHorizontalMetrics(500, 0);
    }

    @Override
    public GlyphBounds glyphBounds(int glyphId) {
        return glyphId == glyphOf.applyAsInt('H') ? hBounds : GlyphBounds.EMPTY;
    }

    @Override
    public FontMetrics metrics() {
        return metrics;
    }
}
