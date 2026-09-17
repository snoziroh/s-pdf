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
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxNestedTableE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void flattensNestedTableTextAndWarns()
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

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .NESTED_TABLE_WARNING_CODE,
                        DocxUnsupportedFeatureDetector
                                .NESTED_TABLE_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body table 1 row 1 cell 2")
                .contains("1 nested table(s)");

        assertThat(result.warnings().get(1).message())
                .contains("body content control 1")
                .contains("1 nested table(s)");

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
}