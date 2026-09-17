package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Deterministic text measurer based on shaped glyph advances and intrinsic
 * resolved-font metrics.
 */
public final class DefaultTextMeasurer
        implements TextMeasurer {

    @Override
    public TextMeasurement measure(
            GlyphRun glyphRun
    ) {
        Objects.requireNonNull(
                glyphRun,
                "glyphRun must not be null"
        );

        FontMetrics metrics =
                glyphRun.font()
                        .face()
                        .metrics();

        LayoutUnit fontSize =
                glyphRun.fontSize();

        return new TextMeasurement(
                glyphRun.totalAdvanceX(),
                glyphRun.totalAdvanceY(),
                scaleDesignUnits(
                        metrics.ascender(),
                        metrics.unitsPerEm(),
                        fontSize
                ),
                scaleDesignUnits(
                        metrics.descender(),
                        metrics.unitsPerEm(),
                        fontSize
                ),
                scaleDesignUnits(
                        metrics.lineGap(),
                        metrics.unitsPerEm(),
                        fontSize
                )
        );
    }

    private static LayoutUnit scaleDesignUnits(
            int designUnits,
            int unitsPerEm,
            LayoutUnit fontSize
    ) {
        BigDecimal numerator =
                BigDecimal.valueOf(
                                fontSize.rawValue()
                        )
                        .multiply(
                                BigDecimal.valueOf(
                                        designUnits
                                )
                        );

        BigDecimal scaled =
                numerator.divide(
                        BigDecimal.valueOf(
                                unitsPerEm
                        ),
                        0,
                        RoundingMode.HALF_UP
                );

        return LayoutUnit.ofRaw(
                scaled.longValueExact()
        );
    }
}