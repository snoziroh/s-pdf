package vn.fisca.pdfmaker.layout.flow;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.exception.FontException;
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
import vn.fisca.pdfmaker.model.layout.FixedPage;
import vn.fisca.pdfmaker.model.layout.FontResource;
import vn.fisca.pdfmaker.model.layout.PagedDocument;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextEngine;
import vn.fisca.pdfmaker.text.TextMeasurement;
import vn.fisca.pdfmaker.text.TextProcessingException;
import vn.fisca.pdfmaker.text.TextProcessingResult;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FlowDocumentVerticalSliceTest {

    private static final String TEXT =
            "Hello Fisca PDF Maker";

    private static final FontFamily FONT_FAMILY =
            new FontFamily("Fisca Test");

    private static final byte[] FONT_DATA =
            new byte[]{0, 1, 2, 3};

    @Test
    void shouldLayoutHelloDocumentDeterministically()
            throws LayoutException {
        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        TextEngine textEngine =
                deterministicTextEngine(
                        LayoutUnit.fromPoints(120)
                );

        LayoutResult first =
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                textEngine
                        )
                );

        LayoutResult second =
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                textEngine
                        )
                );

        PagedDocument pagedDocument =
                first.pagedDocument();

        assertThat(pagedDocument.pages())
                .hasSize(1);

        assertThat(pagedDocument.fontResources())
                .hasSize(1);

        assertThat(pagedDocument.imageResources())
                .isEmpty();

        FixedPage page =
                pagedDocument.pages().getFirst();

        assertThat(page.width())
                .isEqualTo(PageSize.A4.width());

        assertThat(page.height())
                .isEqualTo(PageSize.A4.height());

        assertThat(page.commands())
                .hasSize(1);

        DrawGlyphRun command =
                (DrawGlyphRun) page.commands()
                        .getFirst();

        assertThat(command.fontSize())
                .isEqualTo(
                        LayoutUnit.fromPoints(12)
                );

        assertThat(command.baselineX())
                .isEqualTo(
                        LayoutUnit.fromPoints(36)
                );

        assertThat(command.baselineY())
                .isEqualTo(
                        LayoutUnit.fromPoints(45)
                );

        assertThat(command.color())
                .isEqualTo(Color.BLACK);

        assertThat(command.glyphs())
                .hasSize(1);

        assertThat(
                command.glyphs()
                        .getFirst()
                        .unicodeText()
        ).isEqualTo(TEXT);

        assertThat(
                command.glyphs()
                        .getFirst()
                        .advance()
        ).isEqualTo(
                LayoutUnit.fromPoints(120)
        );

        FontResource fontResource =
                pagedDocument.fontResources()
                        .getFirst();

        assertThat(command.fontResourceId())
                .isEqualTo(fontResource.id());

        assertThat(fontResource.postScriptName())
                .isEqualTo("FiscaTest-Regular");

        assertThat(fontResource.data())
                .containsExactly(FONT_DATA);

        assertThat(
                second.pagedDocument()
                        .fontResources()
                        .getFirst()
                        .id()
        ).isEqualTo(fontResource.id());

        DrawGlyphRun secondCommand =
                (DrawGlyphRun) second.pagedDocument()
                        .pages()
                        .getFirst()
                        .commands()
                        .getFirst();

        assertThat(secondCommand)
                .isEqualTo(command);
    }

    @Test
    void shouldRejectMultipleSections() {
        SectionNode section =
                document().sections().getFirst();

        FlowDocument multipleSections =
                new FlowDocument(
                        List.of(section, section)
                );

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        assertThatThrownBy(() ->
                engine.layout(
                        multipleSections,
                        new LayoutContext(
                                fontManager(),
                                deterministicTextEngine(
                                        LayoutUnit.fromPoints(120)
                                )
                        )
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "exactly one document section"
                );
    }

    @Test
    void shouldTranslateTextProcessingFailure() {
        TextProcessingException failure =
                new TextProcessingException(
                        "Test shaping failure"
                );

        TextEngine failingTextEngine =
                request -> {
                    throw failure;
                };

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        assertThatThrownBy(() ->
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                failingTextEngine
                        )
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "Unable to process text"
                )
                .hasCause(failure);
    }

    @Test
    void shouldTranslateFontResolutionFailure() {
        FontException failure =
                new FontException(
                        "Test font failure"
                );

        FontManager failingFontManager =
                new FontManager() {

                    @Override
                    public ResolvedFont resolve(
                            FontRequest request
                    ) throws FontException {
                        throw failure;
                    }

                    @Override
                    public FontResolutionMode resolutionMode() {
                        return FontResolutionMode.STRICT;
                    }
                };

        TextEngine unusedTextEngine =
                request -> {
                    throw new AssertionError(
                            "Text engine must not be called"
                    );
                };

        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        assertThatThrownBy(() ->
                engine.layout(
                        document(),
                        new LayoutContext(
                                failingFontManager,
                                unusedTextEngine
                        )
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "Unable to resolve font"
                )
                .hasCause(failure);
    }

    @Test
    void shouldRejectSingleClusterWiderThanLine() {
        FlowLayoutEngine engine =
                new DefaultFlowLayoutEngine(
                        defaults()
                );

        TextEngine wideTextEngine =
                deterministicTextEngine(
                        LayoutUnit.fromPoints(1_000)
                );

        assertThatThrownBy(() ->
                engine.layout(
                        document(),
                        new LayoutContext(
                                fontManager(),
                                wideTextEngine
                        )
                )
        )
                .isInstanceOf(LayoutException.class)
                .hasMessageContaining(
                        "Single shaped cluster exceeds"
                );
    }

    private static FlowDocument document() {
        PageSpec pageSpec =
                new PageSpec(
                        PageSize.A4,
                        PageOrientation.PORTRAIT,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(36)
                        )
                );

        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode(TEXT)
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

    private static TextEngine deterministicTextEngine(
            LayoutUnit advance
    ) {
        return request -> {
            ShapedGlyph shapedGlyph =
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
                            List.of(shapedGlyph)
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