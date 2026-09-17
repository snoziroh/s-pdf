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
import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.document.block.PageBreakNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.LayoutInsets;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.geometry.PageOrientation;
import vn.fisca.pdfmaker.model.geometry.PageSize;
import vn.fisca.pdfmaker.model.geometry.PageSpec;
import vn.fisca.pdfmaker.model.layout.DrawGlyphRun;
import vn.fisca.pdfmaker.model.layout.FixedPage;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowPaginationTest {

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldFlowParagraphsAcrossPages()
            throws LayoutException {
        PageSpec pageSpec =
                pageSpec(200, 50, 5);

        FlowDocument document =
                document(
                        pageSpec,
                        List.of(
                                paragraph("First"),
                                paragraph("Second"),
                                paragraph("Third")
                        )
                );

        LayoutResult result =
                engine().layout(
                        document,
                        context()
                );

        assertThat(
                result.pagedDocument().pages()
        ).hasSize(2);

        FixedPage firstPage =
                result.pagedDocument()
                        .pages()
                        .get(0);

        FixedPage secondPage =
                result.pagedDocument()
                        .pages()
                        .get(1);

        assertThat(firstPage.commands())
                .hasSize(2);

        assertThat(secondPage.commands())
                .hasSize(1);

        assertThat(baselineYs(firstPage))
                .containsExactly(
                        LayoutUnit.fromPoints(14),
                        LayoutUnit.fromPoints(28)
                );

        assertThat(baselineYs(secondPage))
                .containsExactly(
                        LayoutUnit.fromPoints(14)
                );

        assertThat(
                result.pagedDocument()
                        .fontResources()
        ).hasSize(1);
    }

    @Test
    void shouldHonorExplicitPageBreak()
            throws LayoutException {
        PageSpec pageSpec =
                pageSpec(200, 100, 5);

        FlowDocument document =
                document(
                        pageSpec,
                        List.of(
                                paragraph("Before"),
                                PageBreakNode.INSTANCE,
                                paragraph("After")
                        )
                );

        LayoutResult result =
                engine().layout(
                        document,
                        context()
                );

        assertThat(
                result.pagedDocument().pages()
        ).hasSize(2);

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(0)
                        .commands()
        ).hasSize(1);

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(1)
                        .commands()
        ).hasSize(1);

        assertThat(
                baselineYs(
                        result.pagedDocument()
                                .pages()
                                .get(0)
                )
        ).containsExactly(
                LayoutUnit.fromPoints(14)
        );

        assertThat(
                baselineYs(
                        result.pagedDocument()
                                .pages()
                                .get(1)
                )
        ).containsExactly(
                LayoutUnit.fromPoints(14)
        );
    }

    @Test
    void shouldPreserveBlankPageAfterTrailingPageBreak()
            throws LayoutException {
        FlowDocument document =
                document(
                        pageSpec(200, 100, 5),
                        List.of(
                                paragraph("Before"),
                                PageBreakNode.INSTANCE
                        )
                );

        LayoutResult result =
                engine().layout(
                        document,
                        context()
                );

        assertThat(
                result.pagedDocument().pages()
        ).hasSize(2);

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(0)
                        .commands()
        ).hasSize(1);

        assertThat(
                result.pagedDocument()
                        .pages()
                        .get(1)
                        .commands()
        ).isEmpty();
    }

    @Test
    void shouldRejectBlockTallerThanEmptyPage() {
        FlowDocument document =
                document(
                        pageSpec(200, 20, 5),
                        List.of(
                                paragraph("Too tall")
                        )
                );

        assertThatThrownBy(() ->
                engine().layout(
                        document,
                        context()
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "does not fit on an empty page"
                );
    }

    private static DefaultFlowLayoutEngine engine() {
        return new DefaultFlowLayoutEngine(
                defaults()
        );
    }

    private static LayoutContext context() {
        return new LayoutContext(
                fontManager(),
                deterministicTextEngine()
        );
    }

    private static FlowDocument document(
            PageSpec pageSpec,
            List<BlockNode> blocks
    ) {
        return FlowDocument.of(
                new SectionNode(
                        pageSpec,
                        blocks
                )
        );
    }

    private static ParagraphNode paragraph(
            String text
    ) {
        return new ParagraphNode(
                List.of(
                        new TextNode(text)
                )
        );
    }

    private static PageSpec pageSpec(
            double width,
            double height,
            double margin
    ) {
        return new PageSpec(
                new PageSize(
                        LayoutUnit.fromPoints(width),
                        LayoutUnit.fromPoints(height)
                ),
                PageOrientation.LANDSCAPE,
                LayoutInsets.all(
                        LayoutUnit.fromPoints(margin)
                )
        );
    }

    private static List<LayoutUnit> baselineYs(
            FixedPage page
    ) {
        return page.commands()
                .stream()
                .map(DrawGlyphRun.class::cast)
                .map(DrawGlyphRun::baselineY)
                .toList();
    }

    private static FlowLayoutDefaults defaults() {
        FontStyle fontStyle =
                new FontStyle(
                        List.of(FONT_FAMILY.name()),
                        LayoutUnit.fromPoints(12),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        Color.BLACK
                );

        return FlowLayoutDefaults.latin(
                fontStyle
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

    private static TextEngine deterministicTextEngine() {
        return request -> {
            LayoutUnit advance =
                    LayoutUnit.fromPoints(20);

            ShapedGlyph glyph =
                    new ShapedGlyph(
                            42,
                            advance,
                            LayoutUnit.ZERO,
                            LayoutUnit.ZERO,
                            LayoutUnit.ZERO,
                            0,
                            request.text().length()
                    );

            GlyphRun glyphRun =
                    new GlyphRun(
                            request.text(),
                            request.font(),
                            request.fontSize(),
                            request.direction(),
                            request.script(),
                            request.language(),
                            List.of(glyph)
                    );

            TextMeasurement measurement =
                    new TextMeasurement(
                            advance,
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