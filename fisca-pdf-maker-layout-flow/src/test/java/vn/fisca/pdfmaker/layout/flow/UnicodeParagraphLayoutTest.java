package vn.fisca.pdfmaker.layout.flow;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.FontResolutionMode;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.layout.DrawGlyphRun;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.LanguageTag;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextEngine;
import vn.fisca.pdfmaker.text.TextMeasurement;
import vn.fisca.pdfmaker.text.TextProcessingResult;
import vn.fisca.pdfmaker.text.TextScript;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class UnicodeParagraphLayoutTest {

    @Test
    void wrapsCjkUsingUnicodeBoundaries()
            throws Exception {
        FlowLayoutDefaults defaults =
                defaults(
                        TextDirection.LEFT_TO_RIGHT,
                        TextScript.COMMON,
                        "zh"
                );

        LayoutContext context =
                context();

        InlineLayoutResult inline =
                new DefaultInlineLayoutEngine(
                        defaults
                ).layout(
                        List.of(
                                new TextNode("中文测试")
                        ),
                        context
                );

        List<ShapedLine> lines =
                new GreedyLineBreaker()
                        .breakLines(
                                inline,
                                LayoutUnit.fromPoints(12),
                                LayoutUnit.fromPoints(12)
                        );

        assertThat(lines)
                .hasSize(2);

        assertThat(lines)
                .extracting(ShapedLine::advance)
                .containsOnly(
                        LayoutUnit.fromPoints(12)
                );

        assertThat(lines.getLast()
                .paragraphFinalLine())
                .isTrue();
    }

    @Test
    void reordersRtlClustersPerVisualLine()
            throws Exception {
        FlowLayoutDefaults defaults =
                defaults(
                        TextDirection.RIGHT_TO_LEFT,
                        new TextScript("Arab"),
                        "ar"
                );

        InlineLayoutResult inline =
                new DefaultInlineLayoutEngine(
                        defaults
                ).layout(
                        List.of(
                                new TextNode("ابج")
                        ),
                        context()
                );

        ShapedLine line =
                new GreedyLineBreaker()
                        .breakLines(
                                inline,
                                LayoutUnit.fromPoints(100),
                                LayoutUnit.fromPoints(100)
                        )
                        .getFirst();

        List<Integer> clusterStarts =
                line.runs()
                        .stream()
                        .flatMap(run ->
                                run.glyphs().stream()
                        )
                        .map(ShapedGlyph::clusterStart)
                        .toList();

        assertThat(line.baseDirection())
                .isEqualTo(
                        TextDirection.RIGHT_TO_LEFT
                );

        assertThat(clusterStarts)
                .containsExactly(
                        2,
                        1,
                        0
                );
    }

    @Test
    void startAlignmentUsesRightEdgeForRtl()
            throws Exception {
        FlowLayoutDefaults defaults =
                defaults(
                        TextDirection.RIGHT_TO_LEFT,
                        new TextScript("Arab"),
                        "ar"
                );

        LayoutContext context =
                context();

        InlineLayoutResult inline =
                new DefaultInlineLayoutEngine(
                        defaults
                ).layout(
                        List.of(
                                new TextNode("ابج")
                        ),
                        context
                );

        LineLayoutResult result =
                new DefaultLineLayoutEngine()
                        .layout(
                                inline,
                                defaults.paragraphStyle(),
                                new LayoutArea(
                                        LayoutUnit.fromPoints(10),
                                        LayoutUnit.ZERO,
                                        LayoutUnit.fromPoints(100),
                                        LayoutUnit.fromPoints(100)
                                ),
                                context
                        );

        DrawGlyphRun command =
                (DrawGlyphRun) result.fragment()
                        .commands()
                        .getFirst();

        assertThat(command.baselineX())
                .isEqualTo(
                        LayoutUnit.fromPoints(92)
                );
    }

    private static FlowLayoutDefaults defaults(
            TextDirection direction,
            TextScript script,
            String language
    ) {
        return new FlowLayoutDefaults(
                new FontStyle(
                        List.of("Test Sans"),
                        LayoutUnit.fromPoints(12),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        Color.BLACK
                ),
                FlowLayoutDefaults
                        .defaultParagraphStyle(),
                direction,
                script,
                new LanguageTag(language)
        );
    }

    private static LayoutContext context() {
        return new LayoutContext(
                fontManager(),
                textEngine()
        );
    }

    private static FontManager fontManager() {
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
                        new byte[]{1, 2, 3}
                );

        return new FontManager() {

            @Override
            public ResolvedFont resolve(
                    FontRequest request
            ) {
                return ResolvedFont.exact(
                        request,
                        face,
                        family
                );
            }

            @Override
            public FontResolutionMode resolutionMode() {
                return FontResolutionMode.STRICT;
            }
        };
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

            if (request.direction()
                    == TextDirection.RIGHT_TO_LEFT) {
                Collections.reverse(glyphs);
            }

            GlyphRun run =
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
                    run,
                    new TextMeasurement(
                            run.totalAdvanceX(),
                            run.totalAdvanceY(),
                            LayoutUnit.fromPoints(9),
                            LayoutUnit.fromPoints(-3),
                            LayoutUnit.fromPoints(2)
                    )
            );
        };
    }
}