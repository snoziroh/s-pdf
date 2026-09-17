package vn.fisca.pdfmaker.text;

/**
 * Measures an already-shaped glyph run.
 *
 * <p>This service does not perform shaping or line breaking.</p>
 */
public interface TextMeasurer {

    /**
     * Measures a shaped glyph run.
     *
     * @param glyphRun shaped glyph run
     * @return text measurement
     */
    TextMeasurement measure(
            GlyphRun glyphRun
    );
}