package vn.fisca.pdfmaker.importer.markup;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.importer.spi.ImportRequest;
import vn.fisca.pdfmaker.model.document.DocumentNodePath;
import vn.fisca.pdfmaker.model.document.FlowDocument;
import vn.fisca.pdfmaker.model.document.ResolvedDocument;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.inline.LineBreakNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.geometry.PageSpec;
import vn.fisca.pdfmaker.model.style.BorderCollapse;
import vn.fisca.pdfmaker.model.style.BoxStyle;
import vn.fisca.pdfmaker.model.style.CellStyle;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.ComputedStyle;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.model.style.LineSpacing;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;
import vn.fisca.pdfmaker.model.style.TableLayoutMode;
import vn.fisca.pdfmaker.model.style.TableStyle;
import vn.fisca.pdfmaker.model.style.TextAlignment;
import vn.fisca.pdfmaker.model.style.VerticalAlignment;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MarkupDocumentImporterTest {

    @Test
    void shouldImportHtmlParagraphsAndSemanticStyles()
            throws ImportException {
        ResolvedDocument result =
                importer().importDocument(
                        request(
                                """
                                <!doctype html>
                                <html>
                                  <body>
                                    <p>Hello <strong>Fisca</strong></p>
                                    <p><em>PDF</em><br>Maker</p>
                                  </body>
                                </html>
                                """,
                                DocumentFormat.HTML
                        )
                );

        FlowDocument document =
                (FlowDocument) result.document();

        assertThat(
                document.sections()
                        .getFirst()
                        .blocks()
        ).hasSize(2);

        ParagraphNode first =
                (ParagraphNode) document.sections()
                        .getFirst()
                        .blocks()
                        .getFirst();

        assertThat(first.inlines())
                .containsExactly(
                        new TextNode("Hello "),
                        new TextNode("Fisca")
                );

        assertThat(
                result.styleAt(
                        DocumentNodePath.of(
                                0,
                                0,
                                1
                        )
                ).fontStyle().weight()
        ).isEqualTo(FontWeight.BOLD);

        ParagraphNode second =
                (ParagraphNode) document.sections()
                        .getFirst()
                        .blocks()
                        .get(1);

        assertThat(second.inlines())
                .containsExactly(
                        new TextNode("PDF"),
                        LineBreakNode.INSTANCE,
                        new TextNode("Maker")
                );

        assertThat(
                result.styleAt(
                        DocumentNodePath.of(
                                0,
                                1,
                                0
                        )
                ).fontStyle().slant()
        ).isEqualTo(FontSlant.ITALIC);
    }

    @Test
    void shouldImportCanonicalXml()
            throws ImportException {
        ResolvedDocument result =
                importer().importDocument(
                        request(
                                """
                                <?xml version="1.0" encoding="UTF-8"?>
                                <document>
                                  <section>
                                    <p>Hello XML</p>
                                  </section>
                                </document>
                                """,
                                DocumentFormat.XML
                        )
                );

        FlowDocument document =
                (FlowDocument) result.document();

        ParagraphNode paragraph =
                (ParagraphNode) document.sections()
                        .getFirst()
                        .blocks()
                        .getFirst();

        assertThat(paragraph.inlines())
                .containsExactly(
                        new TextNode("Hello XML")
                );

        assertThat(result.computedStyles())
                .containsKeys(
                        DocumentNodePath.root(),
                        DocumentNodePath.of(0),
                        DocumentNodePath.of(0, 0),
                        DocumentNodePath.of(0, 0, 0)
                );
    }

    @Test
    void shouldRejectArbitraryXmlVocabulary() {
        assertThatThrownBy(() ->
                importer().importDocument(
                        request(
                                """
                                <invoice>
                                  <description>Hello</description>
                                </invoice>
                                """,
                                DocumentFormat.XML
                        )
                )
        )
                .isInstanceOf(ImportException.class)
                .hasMessageContaining(
                        "root element must be <document>"
                );
    }

    @Test
    void shouldRejectUnsupportedFormat() {
        assertThatThrownBy(() ->
                importer().importDocument(
                        request(
                                "<p>Hello</p>",
                                DocumentFormat.DOCX
                        )
                )
        )
                .isInstanceOf(ImportException.class)
                .hasMessageContaining(
                        "does not support format DOCX"
                );
    }

    private static ImportRequest request(
            String source,
            DocumentFormat format
    ) {
        return new ImportRequest(
                source.getBytes(
                        StandardCharsets.UTF_8
                ),
                format,
                "test"
        );
    }

    private static MarkupDocumentImporter importer() {
        return new MarkupDocumentImporter(
                PageSpec.a4(),
                defaultStyle()
        );
    }

    private static ComputedStyle defaultStyle() {
        LayoutUnit zero =
                LayoutUnit.ZERO;

        return new ComputedStyle(
                new FontStyle(
                        List.of("Fisca Test"),
                        LayoutUnit.fromPoints(12),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        Color.BLACK
                ),
                new ParagraphStyle(
                        TextAlignment.START,
                        zero,
                        zero,
                        zero,
                        zero,
                        zero,
                        LineSpacing.normal(),
                        false,
                        false
                ),
                BoxStyle.empty(),
                new TableStyle(
                        TableLayoutMode.AUTO,
                        BorderCollapse.SEPARATE,
                        zero,
                        zero
                ),
                new CellStyle(
                        VerticalAlignment.TOP,
                        true
                )
        );
    }
}