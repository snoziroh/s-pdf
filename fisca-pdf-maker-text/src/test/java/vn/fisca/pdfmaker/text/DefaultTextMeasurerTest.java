package vn.fisca.pdfmaker.text;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultTextMeasurerTest {

    private final TextMeasurer measurer =
            new DefaultTextMeasurer();

    @Test
    void shouldMeasureGlyphAdvances() {
        GlyphRun run =
                run(
                        LayoutUnit.fromPoints(10)
                );

        TextMeasurement measurement =
                measurer.measure(run);

        assertThat(measurement.advanceX())
                .isEqualTo(
                        LayoutUnit.fromPoints(10)
                );

        assertThat(measurement.advanceY())
                .isEqualTo(LayoutUnit.ZERO);
    }

    @Test
    void shouldScaleAscenderFromDesignUnits() {
        TextMeasurement measurement =
                measurer.measure(
                        run(
                                LayoutUnit.fromPoints(10)
                        )
                );

        assertThat(measurement.ascender())
                .isEqualTo(
                        LayoutUnit.fromPoints(8)
                );
    }

    @Test
    void shouldScaleNegativeDescender() {
        TextMeasurement measurement =
                measurer.measure(
                        run(
                                LayoutUnit.fromPoints(10)
                        )
                );

        assertThat(measurement.descender())
                .isEqualTo(
                        LayoutUnit.fromPoints(-2)
                );
    }

    @Test
    void shouldScaleLineGap() {
        TextMeasurement measurement =
                measurer.measure(
                        run(
                                LayoutUnit.fromPoints(10)
                        )
                );

        assertThat(measurement.lineGap())
                .isEqualTo(
                        LayoutUnit.fromPoints(2)
                );
    }

    @Test
    void shouldCalculateRecommendedLineHeight() {
        TextMeasurement measurement =
                measurer.measure(
                        run(
                                LayoutUnit.fromPoints(10)
                        )
                );

        assertThat(measurement.lineHeight())
                .isEqualTo(
                        LayoutUnit.fromPoints(12)
                );
    }

    @Test
    void shouldScaleMetricsAtDifferentFontSize() {
        TextMeasurement measurement =
                measurer.measure(
                        run(
                                LayoutUnit.fromPoints(20)
                        )
                );

        assertThat(measurement.ascender())
                .isEqualTo(
                        LayoutUnit.fromPoints(16)
                );

        assertThat(measurement.descender())
                .isEqualTo(
                        LayoutUnit.fromPoints(-4)
                );
    }

    private static GlyphRun run(
            LayoutUnit fontSize
    ) {
        ResolvedFont resolvedFont =
                resolvedFont();

        return new GlyphRun(
                "A",
                resolvedFont,
                fontSize,
                TextDirection.LEFT_TO_RIGHT,
                TextScript.LATIN,
                new LanguageTag("en"),
                List.of(
                        new ShapedGlyph(
                                10,
                                LayoutUnit.fromPoints(10),
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                0,
                                1
                        )
                )
        );
    }

    private static ResolvedFont resolvedFont() {
        FontFamily family =
                new FontFamily("Test Sans");

        FontFace face =
                new FontFace(
                        family,
                        "TestSans-Regular",
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        new FontMetrics(
                                1000,
                                800,
                                -200,
                                200
                        ),
                        new byte[]{1}
                );

        FontRequest request =
                new FontRequest(
                        List.of(family),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL
                );

        return ResolvedFont.exact(
                request,
                face,
                family
        );
    }
}