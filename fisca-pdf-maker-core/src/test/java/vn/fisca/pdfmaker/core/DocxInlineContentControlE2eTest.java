package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtContentRun;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxInlineContentControlE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersInlineContentControlTextInRunOrder()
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
                                "inline-content-control.docx"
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

            assertThat(extracted).contains(
                    "Họ và tên: Nguyễn Văn An, đã ký."
            );

            assertThat(extracted)
                    .containsSubsequence(
                            "Họ và tên:",
                            "Nguyễn Văn An",
                            "đã ký.",
                            "Ngày ký: 16/09/2026",
                            "Nơi ký: Hà Nội",
                            "Kết thúc biểu mẫu."
                    );

            assertThat(occurrences(
                    extracted,
                    "Nguyễn Văn An"
            )).isEqualTo(1);
        }
    }

    private int occurrences(
            String text,
            String value
    ) {
        return text.split(
                java.util.regex.Pattern.quote(value),
                -1
        ).length - 1;
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFParagraph first =
                    document.createParagraph();

            first.createRun()
                    .setText("Họ và tên: ");

            CTSdtContentRun nameContent =
                    first.getCTP()
                            .addNewSdt()
                            .addNewSdtContent();

            new XWPFRun(
                    nameContent.addNewR(),
                    first
            ).setText("Nguyễn Văn An");

            first.createRun()
                    .setText(", đã ký.");

            XWPFParagraph second =
                    document.createParagraph();

            CTSdtContentRun dateContent =
                    second.getCTP()
                            .addNewSdt()
                            .addNewSdtContent();

            new XWPFRun(
                    dateContent.addNewR(),
                    second
            ).setText("Ngày ký: 16/09/2026");

            XWPFRun placeRun = new XWPFRun(
                    dateContent.addNewR(),
                    second
            );

            placeRun.addBreak(BreakType.TEXT_WRAPPING);
            placeRun.setText("Nơi ký: Hà Nội");

            document.createParagraph()
                    .createRun()
                    .setText("Kết thúc biểu mẫu.");

            document.write(output);

            return output.toByteArray();
        }
    }
}