package vn.fisca.pdf.extract;

/**
 * A run of text on one line in one font, size and colour.
 *
 * @param text     the text, including spaces inferred from gaps
 * @param font     font family and style
 * @param fontSize visual em size in points
 * @param rgb      fill colour as 0xRRGGBB
 * @param x        start of the run along the line (display space x for horizontal text)
 * @param endX     end of the run
 */
public record TextSpan(String text, FontInfo font, double fontSize, int rgb, double x, double endX) {
}
