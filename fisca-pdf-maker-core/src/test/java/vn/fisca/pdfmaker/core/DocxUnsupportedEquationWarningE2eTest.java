package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.officeDocument.x2006.math.CTOMath;
import org.openxmlformats.schemas.officeDocument.x2006.math.CTOMathPara;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxUnsupportedEquationWarningE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void warnsForEquationsWithoutDroppingSurroundingText()
            throws Exception {
        byte[] source = createEquationDocument();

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
                                "equation-warning.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.metadata().pageCount())
                .isEqualTo(1);

        assertThat(result.hasWarnings())
                .isTrue();

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .EQUATION_WARNING_CODE,
                        DocxUnsupportedFeatureDetector
                                .EQUATION_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body paragraph 2")
                .contains("1 OMML equation");

        assertThat(result.warnings().get(1).message())
                .contains("body paragraph 3")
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
                            "Đoạn mở đầu trước công thức.",
                            "Công thức nội dòng:",
                            "Đoạn kết thúc sau công thức "
                                    + "vẫn giữ dấu tiếng Việt."
                    );
        }
    }

    private byte[] createEquationDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Đoạn mở đầu trước công thức.");

            XWPFParagraph inlineEquation =
                    document.createParagraph();

            inlineEquation.createRun()
                    .setText("Công thức nội dòng: ");

            CTOMath inlineMath =
                    inlineEquation.getCTP()
                            .addNewOMath();

            inlineMath.addNewR()
                    .addNewT2()
                    .setStringValue("x = 1");

            XWPFParagraph displayEquation =
                    document.createParagraph();

            CTOMathPara mathParagraph =
                    displayEquation.getCTP()
                            .addNewOMathPara();

            mathParagraph.addNewOMath()
                    .addNewR()
                    .addNewT2()
                    .setStringValue("y = 2");

            document.createParagraph()
                    .createRun()
                    .setText(
                            "Đoạn kết thúc sau công thức "
                                    + "vẫn giữ dấu tiếng Việt."
                    );

            document.write(output);

            return output.toByteArray();
        }
    }
}