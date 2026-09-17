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

import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class ParagraphPaginationTest {

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldSplitWrappedParagraphWithoutShapingAgain()
            throws LayoutException {
        AtomicInteger shapingCalls =
                new AtomicInteger();

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        LayoutResult result =
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                textEngine(shapingCalls)
                        )
                );

        assertThat(shapingCalls)
                .hasValue(1);

        assertThat(
                result.pagedDocument().pages()
        ).hasSize(3);

        assertThat(
                result.pagedDocument()
                        .pages()
                        .stream()
                        .map(page ->
                                page.commands().size()
                        )
        ).containsExactly(
                2,
                2,
                1
        );

        assertThat(
                result.pagedDocument()
                        .pages()
                        .stream()
                        .flatMap(page ->
                                page.commands()
                                        .stream()
                        )
                        .map(DrawGlyphRun.class::cast)
                        .map(command ->
                                command.glyphs()
                                        .getFirst()
                        )
                        .map(PositionedGlyph::unicodeText)
        ).containsExactly(
                "A",
                "B",
                "C",
                "D",
                "E"
        );

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(0)
                        .commands()
                        .stream()
                        .map(DrawGlyphRun.class::cast)
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19),
                LayoutUnit.fromPoints(33)
        );

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(1)
                        .commands()
                        .stream()
                        .map(DrawGlyphRun.class::cast)
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19),
                LayoutUnit.fromPoints(33)
        );

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(2)
                        .commands()
                        .stream()
                        .map(DrawGlyphRun.class::cast)
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19)
        );

        assertThat(
                result.pagedDocument()
                        .fontResources()
        ).hasSize(1);
    }

    private static FlowDocument document() {
        PageSpec pageSpec =
                new PageSpec(
                        new PageSize(
                                LayoutUnit.fromPoints(80),
                                LayoutUnit.fromPoints(48)
                        ),
                        PageOrientation.LANDSCAPE,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(10)
                        )
                );

        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode("ABCDE")
                        )
                );

        return FlowDocument.of(
                new SectionNode(
                        pageSpec,
                        List.of(paragraph)
                )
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
            AtomicInteger shapingCalls
    ) {
        return request -> {
            shapingCalls.incrementAndGet();

            List<ShapedGlyph> glyphs =
                    List.of(
                            glyph(1, 0, 1),
                            glyph(2, 1, 2),
                            glyph(3, 2, 3),
                            glyph(4, 3, 4),
                            glyph(5, 4, 5)
                    );

            LayoutUnit totalAdvance =
                    LayoutUnit.fromPoints(200);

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

    private static ShapedGlyph glyph(
            int glyphId,
            int clusterStart,
            int clusterEnd
    ) {
        return new ShapedGlyph(
                glyphId,
                LayoutUnit.fromPoints(40),
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                clusterStart,
                clusterEnd
        );
    }
}