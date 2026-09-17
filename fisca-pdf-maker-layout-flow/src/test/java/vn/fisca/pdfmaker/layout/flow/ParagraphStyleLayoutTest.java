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
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.model.style.LineSpacing;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;
import vn.fisca.pdfmaker.model.style.TextAlignment;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextEngine;
import vn.fisca.pdfmaker.text.TextMeasurement;
import vn.fisca.pdfmaker.text.TextProcessingResult;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ParagraphStyleLayoutTest {

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldApplySpacingIndentsAlignmentAndExactLineHeight()
            throws LayoutException {
        ParagraphStyle paragraphStyle =
                new ParagraphStyle(
                        TextAlignment.CENTER,
                        LayoutUnit.fromPoints(5),
                        LayoutUnit.fromPoints(7),
                        LayoutUnit.fromPoints(10),
                        LayoutUnit.fromPoints(10),
                        LayoutUnit.fromPoints(20),
                        LineSpacing.exact(
                                LayoutUnit.fromPoints(20)
                        ),
                        false,
                        false
                );

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults(paragraphStyle)
                );

        LayoutResult result =
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                textEngine()
                        )
                );

        List<DrawGlyphRun> commands =
                result.pagedDocument()
                        .pages()
                        .getFirst()
                        .commands()
                        .stream()
                        .map(DrawGlyphRun.class::cast)
                        .toList();

        assertThat(commands)
                .hasSize(4);

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineX)
        ).containsExactly(
                LayoutUnit.fromPoints(50),
                LayoutUnit.fromPoints(40),
                LayoutUnit.fromPoints(50),
                LayoutUnit.fromPoints(40)
        );

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(24),
                LayoutUnit.fromPoints(44),
                LayoutUnit.fromPoints(76),
                LayoutUnit.fromPoints(96)
        );

        assertThat(
                result.pagedDocument()
                        .fontResources()
        ).hasSize(1);
    }

    @Test
    void shouldResolveSupportedLineSpacingPolicies()
            throws LayoutException {
        LineHeightResolver resolver =
                new LineHeightResolver();

        TextMeasurement measurement =
                new TextMeasurement(
                        LayoutUnit.fromPoints(10),
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(9),
                        LayoutUnit.fromPoints(-3),
                        LayoutUnit.fromPoints(2)
                );

        assertThat(
                resolver.resolve(
                        LineSpacing.normal(),
                        measurement
                )
        ).isEqualTo(
                LayoutUnit.fromPoints(14)
        );

        assertThat(
                resolver.resolve(
                        LineSpacing.exact(
                                LayoutUnit.fromPoints(20)
                        ),
                        measurement
                )
        ).isEqualTo(
                LayoutUnit.fromPoints(20)
        );

        assertThat(
                resolver.resolve(
                        LineSpacing.atLeast(
                                LayoutUnit.fromPoints(18)
                        ),
                        measurement
                )
        ).isEqualTo(
                LayoutUnit.fromPoints(18)
        );

        assertThat(
                resolver.resolve(
                        LineSpacing.multiple(1_500),
                        measurement
                )
        ).isEqualTo(
                LayoutUnit.fromPoints(21)
        );
    }

    @Test
    void shouldRejectUnsupportedJustification() {
        ParagraphStyle paragraphStyle =
                new ParagraphStyle(
                        TextAlignment.JUSTIFY,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LineSpacing.normal(),
                        false,
                        false
                );

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults(paragraphStyle)
                );

        assertThatThrownBy(() ->
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                textEngine()
                        )
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "Justified alignment"
                );
    }

    private static FlowDocument document() {
        PageSpec pageSpec =
                new PageSpec(
                        new PageSize(
                                LayoutUnit.fromPoints(120),
                                LayoutUnit.fromPoints(160)
                        ),
                        PageOrientation.PORTRAIT,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(10)
                        )
                );

        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode("AB")
                        )
                );

        return FlowDocument.of(
                new SectionNode(
                        pageSpec,
                        List.of(
                                paragraph,
                                paragraph
                        )
                )
        );
    }

    private static FlowLayoutDefaults defaults(
            ParagraphStyle paragraphStyle
    ) {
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
                fontStyle,
                paragraphStyle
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

    private static TextEngine textEngine() {
        return request -> {
            List<ShapedGlyph> glyphs =
                    List.of(
                            glyph(1, 0, 1),
                            glyph(2, 1, 2)
                    );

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
                            LayoutUnit.fromPoints(80),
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