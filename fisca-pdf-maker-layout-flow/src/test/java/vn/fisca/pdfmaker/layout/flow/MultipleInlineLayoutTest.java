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
import vn.fisca.pdfmaker.model.document.inline.FieldNode;
import vn.fisca.pdfmaker.model.document.inline.InlineNode;
import vn.fisca.pdfmaker.model.document.inline.LineBreakNode;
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

import static org.assertj.core.api.Assertions.assertThat;

class MultipleInlineLayoutTest {

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldPlaceMultipleTextRunsOnSameLine()
            throws LayoutException {
        LayoutResult result =
                layout(
                        List.of(
                                new TextNode("Hello"),
                                new TextNode("World")
                        )
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineX)
        ).containsExactly(
                LayoutUnit.fromPoints(10),
                LayoutUnit.fromPoints(30)
        );

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19),
                LayoutUnit.fromPoints(19)
        );

        assertThat(unicodeText(commands))
                .containsExactly(
                        "Hello",
                        "World"
                );

        assertThat(
                result.pagedDocument()
                        .fontResources()
        ).hasSize(1);
    }

    @Test
    void shouldHonorExplicitInlineLineBreak()
            throws LayoutException {
        LayoutResult result =
                layout(
                        List.of(
                                new TextNode("Before"),
                                LineBreakNode.INSTANCE,
                                new TextNode("After")
                        )
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineX)
        ).containsExactly(
                LayoutUnit.fromPoints(10),
                LayoutUnit.fromPoints(10)
        );

        assertThat(
                commands.stream()
                        .map(DrawGlyphRun::baselineY)
        ).containsExactly(
                LayoutUnit.fromPoints(19),
                LayoutUnit.fromPoints(33)
        );

        assertThat(unicodeText(commands))
                .containsExactly(
                        "Before",
                        "After"
                );
    }

    @Test
    void shouldUseCachedFieldDisplayText()
            throws LayoutException {
        LayoutResult result =
                layout(
                        List.of(
                                new TextNode("Page "),
                                new FieldNode(
                                        "PAGE",
                                        "3"
                                ),
                                new FieldNode(
                                        "EMPTY",
                                        ""
                                )
                        )
                );

        List<DrawGlyphRun> commands =
                commands(result);

        assertThat(commands)
                .hasSize(2);

        assertThat(unicodeText(commands))
                .containsExactly(
                        "Page ",
                        "3"
                );
    }

    private static LayoutResult layout(
            List<InlineNode> inlines
    ) throws LayoutException {
        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        return engine.layout(
                document(inlines),
                new LayoutContext(
                        fontManager(),
                        textEngine()
                )
        );
    }

    private static FlowDocument document(
            List<InlineNode> inlines
    ) {
        PageSpec pageSpec =
                new PageSpec(
                        new PageSize(
                                LayoutUnit.fromPoints(100),
                                LayoutUnit.fromPoints(100)
                        ),
                        PageOrientation.PORTRAIT,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(10)
                        )
                );

        return FlowDocument.of(
                new SectionNode(
                        pageSpec,
                        List.of(
                                new ParagraphNode(inlines)
                        )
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

    private static List<String> unicodeText(
            List<DrawGlyphRun> commands
    ) {
        return commands.stream()
                .flatMap(command ->
                        command.glyphs()
                                .stream()
                )
                .map(PositionedGlyph::unicodeText)
                .toList();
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

    private static TextEngine textEngine() {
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