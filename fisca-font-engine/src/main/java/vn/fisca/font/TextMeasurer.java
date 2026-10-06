package vn.fisca.font;

import java.util.Objects;

/**
 * Text width from advance widths alone: sum(advance) * fontSize / unitsPerEm over the code points of the string, so
 * supplementary characters count once. No kerning or shaping. A code point the font lacks is measured with the
 * .notdef advance, which is what the glyph drawn for it would occupy.
 */
public final class TextMeasurer {

    private TextMeasurer() {
    }

    /** Width in the unit of {@code fontSize}. */
    public static double measure(FontFace font, String text, double fontSize) {
        Objects.requireNonNull(font, "font");
        Objects.requireNonNull(text, "text");
        if (!Double.isFinite(fontSize) || fontSize < 0) {
            throw new IllegalArgumentException("Font size must be finite and >= 0: " + fontSize);
        }
        return advanceUnits(font, text) * fontSize / font.unitsPerEm();
    }

    /** Total advance in font design units. */
    public static long advanceUnits(FontFace font, String text) {
        long total = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            total += font.glyphMetrics(font.glyphId(codePoint)).advanceWidth();
            offset += Character.charCount(codePoint);
        }
        return total;
    }

    public static double measureCodePoint(FontFace font, int codePoint, double fontSize) {
        return font.glyphMetrics(font.glyphId(codePoint)).advanceWidth() * fontSize / font.unitsPerEm();
    }
}
