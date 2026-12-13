package vn.fisca.pdf.extract;

/**
 * One shown glyph in display space: points, origin at the top-left corner of the crop box as the page is displayed
 * (after /Rotate), y growing downwards.
 *
 * @param text      Unicode text, empty when the font gives no mapping
 * @param x         x of the glyph origin
 * @param y         y of the baseline at the glyph origin
 * @param width     advance width along the baseline (without character or word spacing)
 * @param fontSize  the visual em size
 * @param angle     direction of the baseline in radians, 0 for left-to-right horizontal text (display space)
 * @param font      font family and style
 * @param rgb       fill colour as 0xRRGGBB
 * @param invisible drawn with text render mode 3 or 7 (e.g. the text layer of a scanned page)
 * @param sequence  position in drawing order across the page
 */
public record TextGlyph(String text, double x, double y, double width, double fontSize, double angle, FontInfo font,
                        int rgb, boolean invisible, int sequence) {

    /** True for text running left to right within about 10 degrees of horizontal. */
    public boolean horizontal() {
        return Math.abs(angle) < 0.17;
    }

    public double endX() {
        return x + width * Math.cos(angle);
    }
}
