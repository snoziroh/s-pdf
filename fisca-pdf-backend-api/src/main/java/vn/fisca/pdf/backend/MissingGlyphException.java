package vn.fisca.pdf.backend;

/**
 * Text contains a character the font cannot draw. Backends reject it instead of substituting '?' or a box; choosing a
 * fallback font is the caller's job.
 */
public class MissingGlyphException extends IllegalArgumentException {

    private final int codePoint;

    public MissingGlyphException(int codePoint, String fontName) {
        super("Font %s has no glyph for U+%04X".formatted(fontName, codePoint));
        this.codePoint = codePoint;
    }

    public int codePoint() {
        return codePoint;
    }
}
