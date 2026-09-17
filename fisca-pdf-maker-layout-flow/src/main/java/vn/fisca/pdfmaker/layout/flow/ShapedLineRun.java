package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.text.ShapedGlyph;

import java.util.List;
import java.util.Objects;

/**
 * Portion of one processed text run assigned to a visual line.
 *
 * @param sourceRun original processed text run
 * @param glyphs complete shaped clusters assigned to this line
 * @param advance horizontal advance of the run portion
 */
public record ShapedLineRun(
        InlineTextRun sourceRun,
        List<ShapedGlyph> glyphs,
        LayoutUnit advance
) {

    public ShapedLineRun {
        Objects.requireNonNull(
                sourceRun,
                "sourceRun must not be null"
        );

        Objects.requireNonNull(
                glyphs,
                "glyphs must not be null"
        );

        Objects.requireNonNull(
                advance,
                "advance must not be null"
        );

        if (glyphs.isEmpty()) {
            throw new IllegalArgumentException(
                    "glyphs must not be empty"
            );
        }

        if (glyphs.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "glyphs must not contain null values"
            );
        }

        if (advance.isNegative()) {
            throw new IllegalArgumentException(
                    "advance must not be negative"
            );
        }

        glyphs = List.copyOf(glyphs);

        LayoutUnit calculatedAdvance =
                LayoutUnit.ZERO;

        for (ShapedGlyph glyph : glyphs) {
            calculatedAdvance =
                    calculatedAdvance.plus(
                            glyph.advanceX()
                    );
        }

        if (!advance.equals(calculatedAdvance)) {
            throw new IllegalArgumentException(
                    "advance must equal the sum of glyph advances"
            );
        }
    }
}