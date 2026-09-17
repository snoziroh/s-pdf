package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxHyperlinkTextE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void preservesHyperlinkTextAndSurroundingRunOrder()
            throws Exception {
        byte[] source = createHyperlinkDocument();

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
                                source,
                                "hyperlink-text.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.warnings())
                .isEmpty();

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
                    "Truy cập Fisca Việt Nam để xem tài liệu.",
                    "Liên kết thứ hai có dấu tiếng Việt: "
                            + "hướng dẫn chuyển đổi."
            );

            assertThat(extracted)
                    .containsSubsequence(
                            "Truy cập",
                            "Fisca Việt Nam",
                            "để xem tài liệu."
                    );
        }
    }

    private byte[] createHyperlinkDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFParagraph first =
                    document.createParagraph();

            first.createRun()
                    .setText("Truy cập ");

            XWPFHyperlinkRun firstLink =
                    first.createHyperlinkRun(
                            "https://example.com/fisca"
                    );

            firstLink.setText("Fisca Việt Nam");

            first.createRun()
                    .setText(" để xem tài liệu.");

            XWPFParagraph second =
                    document.createParagraph();

            second.createRun()
                    .setText(
                            "Liên kết thứ hai có dấu "
                                    + "tiếng Việt: "
                    );

            XWPFHyperlinkRun secondLink =
                    second.createHyperlinkRun(
                            "https://example.com/huong-dan"
                    );

            secondLink.setText(
                    "hướng dẫn chuyển đổi"
            );

            second.createRun().setText(".");

            document.write(output);

            return output.toByteArray();
        }
    }
}