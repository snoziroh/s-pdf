package vn.fisca.pdfmaker.text;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.font.ConfiguredFontFallbackResolver;
import vn.fisca.pdfmaker.font.DefaultFontManager;
import vn.fisca.pdfmaker.font.DeterministicFontResolver;
import vn.fisca.pdfmaker.font.ExactFontMatcher;
import vn.fisca.pdfmaker.font.FontCoverage;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.font.FontRegistry;
import vn.fisca.pdfmaker.font.FontResolutionMode;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;

class DefaultTextPipelineTest {

    private final TextPipeline pipeline =
            new DefaultTextPipeline();

    @Test
    void resolvesFallbackAndBidiAcrossParagraph()
            throws Exception {
        String text = "abc اب";

        TextPipelineResult result =
                pipeline.process(
                        request(
                                text,
                                List.of(
                                        span(
                                                0,
                                                text.length(),
                                                primaryStyle(),
                                                "en"
                                        )
                                )
                        ),
                        fontManager(),
                        textEngine()
                );

        assertThat(result.baseDirection())
                .isEqualTo(
                        TextDirection.LEFT_TO_RIGHT
                );

        assertThat(result.logicalRuns())
                .isNotEmpty();

        assertThat(result.logicalRuns())
                .anyMatch(run ->
                        run.direction()
                                == TextDirection.RIGHT_TO_LEFT
                );

        assertThat(result.logicalRuns())
                .extracting(run ->
                        run.processingResult()
                                .glyphRun()
                                .font()
                                .face()
                                .postScriptName()
                )
                .contains(
                        "Primary-Regular",
                        "ArabicFallback-Regular"
                );

        assertThat(result.logicalRuns()
                .getFirst()
                .sourceStart())
                .isZero();

        assertThat(result.logicalRuns()
                .getLast()
                .sourceEnd())
                .isEqualTo(text.length());
    }

    @Test
    void preservesMultipleStyleSpans()
            throws Exception {
        String text = "AB";

        TextPipelineResult result =
                pipeline.process(
                        request(
                                text,
                                List.of(
                                        span(
                                                0,
                                                1,
                                                primaryStyle(),
                                                "en"
                                        ),
                                        span(
                                                1,
                                                2,
                                                secondaryStyle(),
                                                "en"
                                        )
                                )
                        ),
                        fontManager(),
                        textEngine()
                );

        assertThat(result.logicalRuns())
                .hasSize(2);

        assertThat(result.logicalRuns()
                .get(0)
                .styleSpan()
                .fontStyle()
                .color())
                .isEqualTo(Color.BLACK);

        assertThat(result.logicalRuns()
                .get(1)
                .styleSpan()
                .fontStyle()
                .color())
                .isEqualTo(
                        Color.rgb(200, 0, 0)
                );
    }

    @Test
    void rejectsStyleBoundaryInsideGrapheme()
            throws Exception {
        String text = "A\u0301";

        TextPipelineRequest request =
                request(
                        text,
                        List.of(
                                span(
                                        0,
                                        1,
                                        primaryStyle(),
                                        "en"
                                ),
                                span(
                                        1,
                                        text.length(),
                                        secondaryStyle(),
                                        "en"
                                )
                        )
                );

        assertThatExceptionOfType(
                TextProcessingException.class
        ).isThrownBy(() ->
                pipeline.process(
                        request,
                        fontManager(),
                        textEngine()
                )
        ).withMessageContaining(
                "grapheme cluster"
        );
    }

    @Test
    void rejectsHardLineSeparators()
            throws Exception {
        String text = "first\nsecond";

        assertThatExceptionOfType(
                TextProcessingException.class
        ).isThrownBy(() ->
                pipeline.process(
                        request(
                                text,
                                List.of(
                                        span(
                                                0,
                                                text.length(),
                                                primaryStyle(),
                                                "en"
                                        )
                                )
                        ),
                        fontManager(),
                        textEngine()
                )
        ).withMessageContaining(
                "one hard-line range"
        );
    }

    @Test
    void handlesEmptyTextDeterministically()
            throws Exception {
        TextPipelineResult result =
                pipeline.process(
                        new TextPipelineRequest(
                                "",
                                ParagraphDirection.RIGHT_TO_LEFT,
                                List.of()
                        ),
                        fontManager(),
                        textEngine()
                );

        assertThat(result.sourceText())
                .isEmpty();

        assertThat(result.baseDirection())
                .isEqualTo(
                        TextDirection.RIGHT_TO_LEFT
                );

        assertThat(result.logicalRuns())
                .isEmpty();

        assertThat(result.boundaryAnalysis()
                .graphemeBoundaries())
                .containsExactly(0);
    }

    private static TextPipelineRequest request(
            String text,
            List<TextStyleSpan> spans
    ) {
        return new TextPipelineRequest(
                text,
                ParagraphDirection.AUTO,
                spans
        );
    }

    private static TextStyleSpan span(
            int start,
            int end,
            FontStyle style,
            String language
    ) {
        return new TextStyleSpan(
                start,
                end,
                style,
                new LanguageTag(language)
        );
    }

    private static FontStyle primaryStyle() {
        return new FontStyle(
                List.of("Primary"),
                LayoutUnit.fromPoints(12),
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                Set.of(),
                Color.BLACK
        );
    }

    private static FontStyle secondaryStyle() {
        return new FontStyle(
                List.of("Secondary"),
                LayoutUnit.fromPoints(12),
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                Set.of(),
                Color.rgb(200, 0, 0)
        );
    }

    private static FontManager fontManager() {
        FontFace primary =
                face(
                        "Primary",
                        "Primary-Regular",
                        asciiCoverage()
                );

        FontFace secondary =
                face(
                        "Secondary",
                        "Secondary-Regular",
                        asciiCoverage()
                );

        FontFace arabic =
                face(
                        "Arabic Fallback",
                        "ArabicFallback-Regular",
                        FontCoverage.of(
                                List.of(
                                        0x0627,
                                        0x0628
                                )
                        )
                );

        return new DefaultFontManager(
                new DeterministicFontResolver(
                        new FontRegistry(
                                List.of(
                                        primary,
                                        secondary,
                                        arabic
                                )
                        ),
                        new ExactFontMatcher(),
                        new ConfiguredFontFallbackResolver(
                                List.of(
                                        new FontFamily(
                                                "Arabic Fallback"
                                        )
                                )
                        )
                ),
                FontResolutionMode.SUBSTITUTE
        );
    }

    private static FontCoverage asciiCoverage() {
        List<Integer> codePoints =
                new ArrayList<>();

        for (int codePoint = 0x20;
             codePoint <= 0x7E;
             codePoint++) {
            codePoints.add(codePoint);
        }

        codePoints.add(0x0301);

        return FontCoverage.of(codePoints);
    }

    private static FontFace face(
            String familyName,
            String postScriptName,
            FontCoverage coverage
    ) {
        return new FontFace(
                new FontFamily(familyName),
                postScriptName,
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                metrics(),
                coverage,
                new byte[]{1, 2, 3}
        );
    }

    private static FontMetrics metrics() {
        return new FontMetrics(
                1000,
                800,
                -200,
                200
        );
    }

    private static TextEngine textEngine() {
        return request -> {
            List<ShapedGlyph> glyphs =
                    new ArrayList<>();

            int offset = 0;

            while (offset < request.text().length()) {
                int codePoint =
                        request.text()
                                .codePointAt(offset);

                int end =
                        offset
                                + Character.charCount(
                                codePoint
                        );

                glyphs.add(
                        new ShapedGlyph(
                                codePoint,
                                LayoutUnit.fromPoints(6),
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                offset,
                                end
                        )
                );

                offset = end;
            }

            GlyphRun glyphRun =
                    new GlyphRun(
                            request.text(),
                            request.font(),
                            request.fontSize(),
                            request.direction(),
                            request.script(),
                            request.language(),
                            glyphs
                    );

            return new TextProcessingResult(
                    glyphRun,
                    new TextMeasurement(
                            glyphRun.totalAdvanceX(),
                            glyphRun.totalAdvanceY(),
                            LayoutUnit.fromPoints(9),
                            LayoutUnit.fromPoints(-3),
                            LayoutUnit.fromPoints(2)
                    )
            );
        };
    }
}