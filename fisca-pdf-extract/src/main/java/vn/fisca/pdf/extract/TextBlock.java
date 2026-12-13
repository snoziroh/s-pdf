package vn.fisca.pdf.extract;

import java.util.List;

/**
 * A paragraph of a page: horizontal lines of one size that follow each other with even spacing, in display space (see
 * {@link TextGlyph}). This is what a user edits as one box in a PDF editor.
 *
 * @param lines      the lines, top to bottom
 * @param x          left edge of the widest extent
 * @param y          top of the first line
 * @param width      from the leftmost start to the rightmost end
 * @param height     from the top of the first line to the bottom of the last
 * @param fontSize   the em size most of the text uses
 * @param lineHeight distance between baselines; 1.2 em for a single line
 * @param font       the font most of the text uses
 * @param rgb        the colour most of the text uses
 * @param alignment  how the lines sit between the left and right edges
 */
public record TextBlock(List<TextLine> lines, double x, double y, double width, double height, double fontSize,
                        double lineHeight, FontInfo font, int rgb, Alignment alignment) {

    public enum Alignment { LEFT, CENTER, RIGHT, JUSTIFY }

    public TextBlock {
        lines = List.copyOf(lines);
    }

    /** The paragraph as one string: lines joined with a space (a line ending in a hyphen is joined without one). */
    public String text() {
        StringBuilder text = new StringBuilder();
        for (TextLine line : lines) {
            String part = line.text().strip();
            if (part.isEmpty()) {
                continue;
            }
            if (!text.isEmpty() && text.charAt(text.length() - 1) != '-') {
                text.append(' ');
            }
            text.append(part);
        }
        return text.toString();
    }

    /** Baseline of the first line. */
    public double firstBaseline() {
        return lines.get(0).baseline();
    }
}
