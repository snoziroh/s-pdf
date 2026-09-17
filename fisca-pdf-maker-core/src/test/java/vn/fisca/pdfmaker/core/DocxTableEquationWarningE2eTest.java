package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocxTableEquationWarningE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void warnsForTableCellEquationsInDocumentOrder()
            throws Exception {
        RenderResult result = renderer().render(
                RenderRequest.builder(
                        InputDocument.of(
                                createDocument(),
                                "table-equation.docx"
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
                                .EQUATION_WARNING_CODE,
                        DocxUnsupportedFeatureDetector
                                .EQUATION_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body table 1 row 2 cell 1")
                .contains("1 OMML equation");

        assertThat(result.warnings().get(1).message())
                .contains("body paragraph 2")
                .contains("1 OMML equation");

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
                            "Đoạn trước bảng.",
                            "Tiêu đề trái",
                            "Tiêu đề phải",
                            "Ô có công thức:",
                            "Ô tiếng Việt đầy đủ",
                            "Đoạn sau bảng có công thức:"
                    );
        }
    }

    @Test
    void strictModeRejectsTableCellEquation()
            throws Exception {
        DocumentRenderer renderer = renderer();

        RenderRequest strictRequest =
                RenderRequest.builder(
                                InputDocument.of(
                                        createDocument(),
                                        "strict-table-equation.docx"
                                )
                        )
                        .options(
                                RenderOptions.builder()
                                        .failOnWarnings(true)
                                        .build()
                        )
                        .build();

        assertThatThrownBy(
                () -> renderer.render(strictRequest)
        )
                .isInstanceOf(RenderException.class)
                .hasMessageContaining("2 warning(s)")
                .hasMessageContaining(
                        "body table 1 row 2 cell 1"
                );
    }

    private DocumentRenderer renderer()
            throws Exception {
        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve(
                        "fonts/NotoSans-Regular.ttf"
                )
        );

        return new DefaultDocumentRenderer(notoSans);
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Đoạn trước bảng.");

            XWPFTable table =
                    document.createTable(2, 2);

            table.getRow(0)
                    .getCell(0)
                    .setText("Tiêu đề trái");

            table.getRow(0)
                    .getCell(1)
                    .setText("Tiêu đề phải");

            XWPFTableCell equationCell =
                    table.getRow(1).getCell(0);

            equationCell.setText("Ô có công thức:");

            equationCell.getParagraphArray(0)
                    .getCTP()
                    .addNewOMath()
                    .addNewR()
                    .addNewT2()
                    .setStringValue("a + b = c");

            table.getRow(1)
                    .getCell(1)
                    .setText("Ô tiếng Việt đầy đủ");

            XWPFParagraph after =
                    document.createParagraph();

            after.createRun()
                    .setText("Đoạn sau bảng có công thức:");

            after.getCTP()
                    .addNewOMath()
                    .addNewR()
                    .addNewT2()
                    .setStringValue("d = 4");

            document.write(output);

            return output.toByteArray();
        }
    }
}