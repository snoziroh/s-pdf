package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DocxFailOnWarningsE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rejectsResultWhenWarningsExistAndFailOnWarningsIsEnabled()
            throws Exception {
        DocumentRenderer renderer = renderer();

        byte[] source = createDocument(true);

        RenderRequest strictRequest =
                RenderRequest.builder(
                                InputDocument.of(
                                        source,
                                        "strict-equation.docx"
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
                .hasMessageContaining("failOnWarnings")
                .hasMessageContaining("1 warning(s)")
                .hasMessageContaining(
                        DocxUnsupportedFeatureDetector
                                .EQUATION_WARNING_CODE
                )
                .hasMessageContaining("body paragraph 2");
    }

    @Test
    void lenientDefaultStillReturnsPdfWithWarnings()
            throws Exception {
        DocumentRenderer renderer = renderer();

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                createDocument(true),
                                "lenient-equation.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.warnings())
                .hasSize(1);
    }

    @Test
    void strictModeReturnsPdfWhenNoWarningsAreProduced()
            throws Exception {
        DocumentRenderer renderer = renderer();

        RenderResult result = renderer.render(
                RenderRequest.builder(
                                InputDocument.of(
                                        createDocument(false),
                                        "strict-clean.docx"
                                )
                        )
                        .options(
                                RenderOptions.builder()
                                        .failOnWarnings(true)
                                        .build()
                        )
                        .build()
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
                            "Chế độ nghiêm ngặt không có cảnh báo.",
                            "Đoạn thứ hai hiển thị đầy đủ."
                    );
        }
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

    private byte[] createDocument(
            boolean includeEquation
    ) throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText(
                            "Chế độ nghiêm ngặt "
                                    + "không có cảnh báo."
                    );

            XWPFParagraph second =
                    document.createParagraph();

            second.createRun()
                    .setText(
                            "Đoạn thứ hai hiển thị đầy đủ."
                    );

            if (includeEquation) {
                second.getCTP()
                        .addNewOMath()
                        .addNewR()
                        .addNewT2()
                        .setStringValue("z = 3");
            }

            document.write(output);

            return output.toByteArray();
        }
    }
}