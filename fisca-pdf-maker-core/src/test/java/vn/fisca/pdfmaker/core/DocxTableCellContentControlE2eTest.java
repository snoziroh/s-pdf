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
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;

class DocxTableCellContentControlE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersBlockContentControlTextInsideTableCell()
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
                                "cell-content-control.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.warnings())
                .isEmpty();

        assertThat(result.metadata().pageCount())
                .isEqualTo(1);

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
                            "Thông tin hồ sơ",
                            "Mã hồ sơ:",
                            "HS-2026-001",
                            "Người nộp: Nguyễn Thị Bình",
                            "Hết ô dữ liệu.",
                            "Sau bảng biểu mẫu."
                    );

            assertThat(occurrences(
                    extracted,
                    "Nguyễn Thị Bình"
            )).isEqualTo(1);
        }
    }

    private int occurrences(
            String text,
            String value
    ) {
        return text.split(
                Pattern.quote(value),
                -1
        ).length - 1;
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFTable table =
                    document.createTable(1, 2);

            table.getRow(0)
                    .getCell(0)
                    .setText("Thông tin hồ sơ");

            XWPFTableCell dataCell =
                    table.getRow(0).getCell(1);

            dataCell.setText("Mã hồ sơ:");

            CTSdtContentBlock content =
                    dataCell.getCTTc()
                            .addNewSdt()
                            .addNewSdtContent();

            new XWPFParagraph(
                    content.addNewP(),
                    dataCell
            ).createRun().setText("HS-2026-001");

            new XWPFParagraph(
                    content.addNewP(),
                    dataCell
            ).createRun().setText(
                    "Người nộp: Nguyễn Thị Bình"
            );

            new XWPFParagraph(
                    dataCell.getCTTc().addNewP(),
                    dataCell
            ).createRun().setText("Hết ô dữ liệu.");

            document.createParagraph()
                    .createRun()
                    .setText("Sau bảng biểu mẫu.");

            document.write(output);

            return output.toByteArray();
        }
    }
}