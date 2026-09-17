package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Measured geometry of one shaped glyph run.
 *
 * <p>Ascender and descender retain their signed baseline-relative
 * semantics. A typical ascender is positive and a typical descender is
 * negative.</p>
 *
 * @param advanceX total horizontal advance
 * @param advanceY total vertical advance
 * @param ascender scaled font ascender
 * @param descender scaled font descender
 * @param lineGap scaled recommended line gap
 */
public record TextMeasurement(
        LayoutUnit advanceX,
        LayoutUnit advanceY,
        LayoutUnit ascender,
        LayoutUnit descender,
        LayoutUnit lineGap
) {

    public TextMeasurement {
        Objects.requireNonNull(
                advanceX,
                "advanceX must not be null"
        );

        Objects.requireNonNull(
                advanceY,
                "advanceY must not be null"
        );

        Objects.requireNonNull(
                ascender,
                "ascender must not be null"
        );

        Objects.requireNonNull(
                descender,
                "descender must not be null"
        );

        Objects.requireNonNull(
                lineGap,
                "lineGap must not be null"
        );
    }

    /**
     * Returns the baseline-derived recommended line height.
     *
     * @return ascender minus descender plus line gap
     */
    public LayoutUnit lineHeight() {
        return ascender
                .minus(descender)
                .plus(lineGap);
    }
}