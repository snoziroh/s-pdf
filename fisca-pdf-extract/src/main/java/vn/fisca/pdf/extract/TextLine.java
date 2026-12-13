package vn.fisca.pdf.extract;

import java.util.List;

/**
 * A piece of one line of text without large gaps, in display space.
 *
 * @param spans     runs of text in one style, left to right
 * @param x         left edge (start of the first glyph)
 * @param endX      right edge (end of the last glyph)
 * @param baseline  y of the baseline
 * @param fontSize  the largest em size on the line
 * @param angle     baseline direction in radians; 0 for horizontal text
 * @param sequence  drawing order of the line's first glyph
 */
public record TextLine(List<TextSpan> spans, double x, double endX, double baseline, double fontSize, double angle,
                       int sequence) {

    public String text() {
        StringBuilder text = new StringBuilder();
        for (TextSpan span : spans) {
            text.append(span.text());
        }
        return text.toString();
    }

    /** Approximate top of the line's glyphs (baseline minus the ascent of the largest font). */
    public double top() {
        return baseline - fontSize * 0.8;
    }

    /** Approximate bottom of the line's glyphs (baseline plus the descent of the largest font). */
    public double bottom() {
        return baseline + fontSize * 0.2;
    }

    public double width() {
        return endX - x;
    }

    public boolean horizontal() {
        return Math.abs(angle) < 0.17;
    }
}
