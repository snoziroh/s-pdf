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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DefaultTextEngineTest {

    @Test
    void shouldShapeAndMeasureText()
            throws TextProcessingException {

        ShapingRequest request =
                request();

        GlyphRun expectedRun =
                run(request);

        TextShaper shaper =
                ignored -> expectedRun;

        TextMeasurer measurer =
                glyphRun ->
                        new TextMeasurement(
                                glyphRun.totalAdvanceX(),
                                glyphRun.totalAdvanceY(),
                                LayoutUnit.fromPoints(8),
                                LayoutUnit.fromPoints(-2),
                                LayoutUnit.fromPoints(2)
                        );

        TextEngine engine =
                new DefaultTextEngine(
                        shaper,
                        measurer
                );

        TextProcessingResult result =
                engine.process(request);

        assertThat(result.glyphRun())
                .isSameAs(expectedRun);

        assertThat(
                result.measurement()
                        .advanceX()
        ).isEqualTo(
                LayoutUnit.fromPoints(6)
        );
    }

    @Test
    void shouldPropagateShapingException() {
        TextShaper shaper =
                request -> {
                    throw new TextShapingException(
                            "Shaping failed"
                    );
                };

        TextEngine engine =
                new DefaultTextEngine(
                        shaper,
                        new DefaultTextMeasurer()
                );

        assertThatThrownBy(() ->
                engine.process(request())
        )
                .isInstanceOf(
                        TextShapingException.class
                )
                .hasMessage(
                        "Shaping failed"
                );
    }

    @Test
    void shouldRejectNullResultFromShaper() {
        TextShaper shaper =
                request -> null;

        TextEngine engine =
                new DefaultTextEngine(
                        shaper,
                        new DefaultTextMeasurer()
                );

        assertThatThrownBy(() ->
                engine.process(request())
        )
                .isInstanceOf(
                        TextProcessingException.class
                )
                .hasMessage(
                        "TextShaper returned null"
                );
    }

    private static ShapingRequest request() {
        return new ShapingRequest(
                "A",
                resolvedFont(),
                LayoutUnit.fromPoints(12),
                TextDirection.LEFT_TO_RIGHT,
                TextScript.LATIN,
                new LanguageTag("en")
        );
    }

    private static GlyphRun run(
            ShapingRequest request
    ) {
        return new GlyphRun(
                request.text(),
                request.font(),
                request.fontSize(),
                request.direction(),
                request.script(),
                request.language(),
                List.of(
                        new ShapedGlyph(
                                10,
                                LayoutUnit.fromPoints(6),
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