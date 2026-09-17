package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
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

class DocxBlockContentControlE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersBlockContentControlParagraphsTablesAndNestedBlocks()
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
                                "block-content-control.docx"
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
                                .EQUATION_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body content control 1")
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
                            "Mở đầu tài liệu.",
                            "Mục lục tự động",
                            "Chương một",
                            "Trang hai",
                            "Công thức trong khối:",
                            "Nội dung khối lồng nhau.",
                            "Kết thúc tài liệu."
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
                    .setText("Mở đầu tài liệu.");

            CTSdtContentBlock content =
                    document.getDocument()
                            .getBody()
                            .addNewSdt()
                            .addNewSdtContent();

            new XWPFParagraph(
                    content.addNewP(),
                    document
            ).createRun().setText("Mục lục tự động");

            XWPFTable table = new XWPFTable(
                    content.addNewTbl(),
                    document,
                    1,
                    2
            );

            table.getRow(0)
                    .getCell(0)
                    .setText("Chương một");

            table.getRow(0)
                    .getCell(1)
                    .setText("Trang hai");

            XWPFParagraph equationParagraph =
                    new XWPFParagraph(
                            content.addNewP(),
                            document
                    );

            equationParagraph.createRun()
                    .setText("Công thức trong khối: ");

            equationParagraph.getCTP()
                    .addNewOMath()
                    .addNewR()
                    .addNewT2()
                    .setStringValue("e = mc2");

            CTSdtContentBlock nestedContent =
                    content.addNewSdt()
                            .addNewSdtContent();

            new XWPFParagraph(
                    nestedContent.addNewP(),
                    document
            ).createRun().setText("Nội dung khối lồng nhau.");

            document.createParagraph()
                    .createRun()
                    .setText("Kết thúc tài liệu.");

            document.write(output);

            return output.toByteArray();
        }
    }
}