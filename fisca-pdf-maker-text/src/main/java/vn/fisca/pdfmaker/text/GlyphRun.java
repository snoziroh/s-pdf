package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.List;
import java.util.Objects;

/**
 * Immutable shaped glyph run.
 *
 * <p>This is an intermediate text-processing representation. It is not a
 * fixed-layout drawing command.</p>
 *
 * @param sourceText original source text
 * @param font resolved font
 * @param fontSize font size
 * @param direction visual run direction
 * @param script shaping script
 * @param language shaping language
 * @param glyphs shaped glyph sequence
 */
public record GlyphRun(
        String sourceText,
        ResolvedFont font,
        LayoutUnit fontSize,
        TextDirection direction,
        TextScript script,
        LanguageTag language,
        List<ShapedGlyph> glyphs
) {

    public GlyphRun {
        Objects.requireNonNull(
                sourceText,
                "sourceText must not be null"
        );

        Objects.requireNonNull(
                font,
                "font must not be null"
        );

        Objects.requireNonNull(
                fontSize,
                "fontSize must not be null"
        );

        Objects.requireNonNull(
                direction,
                "direction must not be null"
        );

        Objects.requireNonNull(
                script,
                "script must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        Objects.requireNonNull(
                glyphs,
                "glyphs must not be null"
        );

        if (!fontSize.isPositive()) {
            throw new IllegalArgumentException(
                    "fontSize must be greater than zero"
            );
        }

        for (ShapedGlyph glyph : glyphs) {
            Objects.requireNonNull(
                    glyph,
                    "glyphs must not contain null"
            );

            if (glyph.clusterEnd()
                    > sourceText.length()) {
                throw new IllegalArgumentException(
                        "Glyph cluster exceeds source text length"
                );
            }
        }

        glyphs = List.copyOf(glyphs);
    }

    /**
     * Returns the total horizontal advance of all shaped glyphs.
     *
     * @return horizontal run advance
     * @throws ArithmeticException when accumulated layout units overflow
     */
    public LayoutUnit totalAdvanceX() {
        LayoutUnit total = LayoutUnit.ZERO;

        for (ShapedGlyph glyph : glyphs) {
            total = total.plus(
                    glyph.advanceX()
            );
        }

        return total;
    }

    /**
     * Returns the total vertical advance of all shaped glyphs.
     *
     * @return vertical run advance
     * @throws ArithmeticException when accumulated layout units overflow
     */
    public LayoutUnit totalAdvanceY() {
        LayoutUnit total = LayoutUnit.ZERO;

        for (ShapedGlyph glyph : glyphs) {
            total = total.plus(
                    glyph.advanceY()
            );
        }

        return total;
    }
}