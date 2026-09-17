package vn.fisca.pdfmaker.layout.flow;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.font.FontFace;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.font.FontMetrics;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.FontResolutionMode;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.layout.core.LayoutResult;
import vn.fisca.pdfmaker.model.document.FlowDocument;
import vn.fisca.pdfmaker.model.document.SectionNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.LayoutInsets;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.geometry.PageOrientation;
import vn.fisca.pdfmaker.model.geometry.PageSize;
import vn.fisca.pdfmaker.model.geometry.PageSpec;
import vn.fisca.pdfmaker.model.layout.DrawGlyphRun;
import vn.fisca.pdfmaker.model.layout.PositionedGlyph;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextEngine;
import vn.fisca.pdfmaker.text.TextMeasurement;
import vn.fisca.pdfmaker.text.TextProcessingResult;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowLineWrappingTest {

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldPreferWhitespaceBreakOpportunity()
            throws LayoutException {
        List<ShapedGlyph> glyphs =
                List.of(
                        glyph(1, 50, 0, 5),
                        glyph(2, 10, 5, 6),
                        glyph(3, 50, 6, 11)
                );

        LayoutResult result =
                layout(
                        "Hello world",
                        glyphs
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(unicodeTexts(commands.get(0)))
                .containsExactly(
                        "Hello",
                        " "
                );

        assertThat(unicodeTexts(commands.get(1)))
                .containsExactly(
                        "world"
                );

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19),
                LayoutUnit.fromPoints(33)
        );
    }

    @Test
    void shouldKeepMultipleGlyphClusterAtomic()
            throws LayoutException {
        List<ShapedGlyph> glyphs =
                List.of(
                        glyph(10, 20, 0, 2),
                        glyph(11, 20, 0, 2),
                        glyph(12, 10, 2, 3),
                        glyph(13, 40, 3, 4)
                );

        LayoutResult result =
                layout(
                        "fi x",
                        glyphs
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(unicodeTexts(commands.get(0)))
                .containsExactly(
                        "fi",
                        "",
                        " "
                );

        assertThat(unicodeTexts(commands.get(1)))
                .containsExactly(
                        "x"
                );
    }

    @Test
    void shouldHardBreakAtClusterBoundary()
            throws LayoutException {
        List<ShapedGlyph> glyphs =
                List.of(
                        glyph(20, 40, 0, 1),
                        glyph(21, 40, 1, 2)
                );

        LayoutResult result =
                layout(
                        "AB",
                        glyphs
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(unicodeTexts(commands.get(0)))
                .containsExactly("A");

        assertThat(unicodeTexts(commands.get(1)))
                .containsExactly("B");
    }

    @Test
    void shouldRejectClusterWiderThanAvailableLine() {
        List<ShapedGlyph> glyphs =
                List.of(
                        glyph(30, 70, 0, 1)
                );

        assertThatThrownBy(() ->
                layout(
                        "A",
                        glyphs
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "Single shaped cluster exceeds"
                );
    }

    private static LayoutResult layout(
            String text,
            List<ShapedGlyph> glyphs
    ) throws LayoutException {
        DefaultFlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        return engine.layout(
                document(text),
                new LayoutContext(
                        fontManager(),
                        textEngine(glyphs)
                )
        );
    }

    private static FlowDocument document(
            String text
    ) {
        PageSpec pageSpec =
                new PageSpec(
                        new PageSize(
                                LayoutUnit.fromPoints(80),
                                LayoutUnit.fromPoints(100)
                        ),
                        PageOrientation.PORTRAIT,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(10)
                        )
                );

        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode(text)
                        )
                );

        return FlowDocument.of(
                new SectionNode(
                        pageSpec,
                        List.of(paragraph)
                )
        );
    }

    private static List<DrawGlyphRun> commands(
            LayoutResult result
    ) {
        return result.pagedDocument()
                .pages()
                .getFirst()
                .commands()
                .stream()
                .map(DrawGlyphRun.class::cast)
                .toList();
    }

    private static List<String> unicodeTexts(
            DrawGlyphRun command
    ) {
        return command.glyphs()
                .stream()
                .map(PositionedGlyph::unicodeText)
                .toList();
    }

    private static ShapedGlyph glyph(
            int glyphId,
            double advance,
            int clusterStart,
            int clusterEnd
    ) {
        return new ShapedGlyph(
                glyphId,
                LayoutUnit.fromPoints(advance),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                clusterStart,
                clusterEnd
        );
    }

    private static FlowLayoutDefaults defaults() {
        return FlowLayoutDefaults.latin(
                new FontStyle(
                        List.of(FONT_FAMILY.name()),
                        LayoutUnit.fromPoints(12),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        Color.BLACK
                )
        );
    }

    private static FontManager fontManager() {
        return new FontManager() {

            @Override
            public ResolvedFont resolve(
                    FontRequest request
            ) {
                FontFace face =
                        new FontFace(
                                FONT_FAMILY,
                                "FiscaTest-Regular",
                                FontWeight.NORMAL,
                                FontSlant.NORMAL,
                                new FontMetrics(
                                        1_000,
                                        800,
                                        -200,
                                        200
                                ),
                                FONT_DATA
                        );

                return ResolvedFont.exact(
                        request,
                        face,
                        FONT_FAMILY
                );
            }

            @Override
            public FontResolutionMode resolutionMode() {
                return FontResolutionMode.STRICT;
            }
        };
    }

    private static TextEngine textEngine(
            List<ShapedGlyph> glyphs
    ) {
        List<ShapedGlyph> copiedGlyphs =
                List.copyOf(glyphs);

        return request -> {
            LayoutUnit totalAdvance =
                    LayoutUnit.ZERO;

            for (ShapedGlyph glyph
                    : copiedGlyphs) {
                totalAdvance =
                        totalAdvance.plus(
                                glyph.advanceX()
                        );
            }

            GlyphRun glyphRun =
                    new GlyphRun(
                            request.text(),
                            request.font(),
                            request.fontSize(),
                            request.direction(),
                            request.script(),
                            request.language(),
                            copiedGlyphs
                    );

            TextMeasurement measurement =
                    new TextMeasurement(
                            totalAdvance,
                            LayoutUnit.ZERO,
                            LayoutUnit.fromPoints(9),
                            LayoutUnit.fromPoints(-3),
                            LayoutUnit.fromPoints(2)
                    );

            return new TextProcessingResult(
                    glyphRun,
                    measurement
            );
        };
    }
}