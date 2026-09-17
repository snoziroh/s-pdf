package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtContentBlock;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxNestedTableE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersNestedTablesAsGridsWithoutWarnings()
            throws Exception {
        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve(
                        "fonts/NotoSans-Regular.ttf"
                )
        );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                createDocument(),
                                "nested-table.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.metadata().pageCount())
                .isEqualTo(1);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(1);

            String extracted =
                    new PDFTextStripper()
                            .getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(extracted)
                    .containsSubsequence(
                            "Trước bảng lồng.",
                            "Ô ngoài trái",
                            "Ô chứa bảng con:",
                            "Con A1",
                            "Con B1",
                            "Con A2",
                            "Con B2 tiếng Việt",
                            "Sau bảng con",
                            "Sau bảng lồng.",
                            "Lồng trong khối"
                    );

            var a1 = firstGlyph(pdf, 1, "Con A1");
            var b1 = firstGlyph(pdf, 1, "Con B1");
            var a2 = firstGlyph(pdf, 1, "Con A2");
            var host = firstGlyph(pdf, 1, "Ô chứa bảng con:");

            // The nested grid sits inside the host cell: two columns, two rows.
            assertThat(b1.getYDirAdj()).isEqualTo(a1.getYDirAdj());
            assertThat(b1.getXDirAdj()).isGreaterThan(a1.getXDirAdj() + 20.0f);
            assertThat(a2.getXDirAdj()).isEqualTo(a1.getXDirAdj());
            assertThat(a2.getYDirAdj()).isGreaterThan(a1.getYDirAdj());
            assertThat(a1.getXDirAdj()).isGreaterThanOrEqualTo(host.getXDirAdj());
        }
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Trước bảng lồng.");

            XWPFTable outer =
                    document.createTable(1, 2);

            outer.getRow(0)
                    .getCell(0)
                    .setText("Ô ngoài trái");

            XWPFTableCell host =
                    outer.getRow(0).getCell(1);

            host.setText("Ô chứa bảng con:");

            XWPFTable nested = new XWPFTable(
                    host.getCTTc().addNewTbl(),
                    host,
                    2,
                    2
            );

            nested.getRow(0).getCell(0).setText("Con A1");
            nested.getRow(0).getCell(1).setText("Con B1");
            nested.getRow(1).getCell(0).setText("Con A2");
            nested.getRow(1).getCell(1)
                    .setText("Con B2 tiếng Việt");

            new XWPFParagraph(
                    host.getCTTc().addNewP(),
                    host
            ).createRun().setText("Sau bảng con");

            document.createParagraph()
                    .createRun()
                    .setText("Sau bảng lồng.");

            CTSdtContentBlock content =
                    document.getDocument()
                            .getBody()
                            .addNewSdt()
                            .addNewSdtContent();

            XWPFTable blockTable = new XWPFTable(
                    content.addNewTbl(),
                    document,
                    1,
                    1
            );

            XWPFTableCell blockCell =
                    blockTable.getRow(0).getCell(0);

            XWPFTable blockNested = new XWPFTable(
                    blockCell.getCTTc().addNewTbl(),
                    blockCell,
                    1,
                    1
            );

            blockNested.getRow(0)
                    .getCell(0)
                    .setText("Lồng trong khối");

            document.write(output);

            return output.toByteArray();
        }
    }

    /** First glyph of the first occurrence of {@code text} on a page. */
    private static org.apache.pdfbox.text.TextPosition firstGlyph(
            PDDocument pdf,
            int page,
            String text
    ) throws java.io.IOException {
        java.util.List<org.apache.pdfbox.text.TextPosition> glyphs =
                new java.util.ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(
                    org.apache.pdfbox.text.TextPosition position
            ) {
                glyphs.add(position);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(pdf);

        StringBuilder joined = new StringBuilder();
        java.util.List<Integer> owners = new java.util.ArrayList<>();

        for (int index = 0; index < glyphs.size(); index++) {
            String unicode = glyphs.get(index).getUnicode();
            joined.append(unicode);

            for (int count = 0; count < unicode.length(); count++) {
                owners.add(index);
            }
        }

        int start = joined.indexOf(text);
        assertThat(start).as("glyphs of %s", text).isNotNegative();
        return glyphs.get(owners.get(start));
    }
}
