package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DefaultDocumentRendererE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersBaselineDocxThroughPublicApiWithSearchableVietnameseText()
            throws Exception {
        byte[] source = Files.readAllBytes(CORPUS.resolve(
                "docx/DOCX-BASE-001/input.docx"
        ));
        byte[] notoSans = Files.readAllBytes(CORPUS.resolve(
                "fonts/NotoSans-Regular.ttf"
        ));
        DocumentRenderer renderer = new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "content-without-docx-extension.bin")
        ).build());

        assertThat(result.outputFormat()).isEqualTo(OutputFormat.PDF);
        assertThat(result.metadata().inputFormat()).isEqualTo(DocumentFormat.DOCX);
        assertThat(result.metadata().pageCount()).isEqualTo(3);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.output()).startsWith("%PDF-".getBytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);
            assertThat(pdf.getPage(0).getMediaBox().getWidth())
                    .isCloseTo(595.35f, within(0.01f));
            assertThat(pdf.getPage(0).getMediaBox().getHeight())
                    .isCloseTo(841.95f, within(0.01f));
            assertThat(pdf.getPage(1).getMediaBox().getWidth())
                    .isCloseTo(841.95f, within(0.01f));
            assertThat(pdf.getPage(1).getMediaBox().getHeight())
                    .isCloseTo(595.35f, within(0.01f));

            String extracted = new PDFTextStripper().getText(pdf)
                    .replaceAll("\\s+", " ");
            assertThat(extracted).contains(
                    "Báo cáo thử nghiệm bố cục",
                    "Đoạn văn cơ sở dùng để kiểm tra thứ tự văn bản "
                            + "và dấu tiếng Việt: ăn, ắt, ầm, ẫu, ợ, ự, ỹ.",
                    "Chuỗi định dạng: đậm, nghiêng, đậm nghiêng.",
                    "Cột trái",
                    "Cột phải tại 6 cm",
                    "Đoạn có giãn dòng 1,5 dòng để kiểm tra khoảng cách dòng "
                            + "khi một đoạn văn bản tiếng Việt kéo dài qua "
                            + "nhiều dòng liên tiếp.",
                    "Phần ngang",
                    "Trang ngang đầu tiên của phần hai.",
                    "Trang ngang thứ hai sau ngắt trang tường minh."
            );
        }
    }

    @Test
    void preservesInlineLineAndPageBreaks() throws Exception {
        byte[] notoSans = Files.readAllBytes(CORPUS.resolve(
                "fonts/NotoSans-Regular.ttf"
        ));
        byte[] source;
        try (XWPFDocument docx = new XWPFDocument();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XWPFParagraph paragraph = docx.createParagraph();
            XWPFRun run = paragraph.createRun();
            run.setText("Dòng một");
            run.addBreak(BreakType.TEXT_WRAPPING);
            run.setText("Dòng hai");
            run.addBreak(BreakType.PAGE);
            run.setText("Trang mới");
            docx.write(bytes);
            source = bytes.toByteArray();
        }

        DocumentRenderer renderer = new DefaultDocumentRenderer(notoSans);
        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "breaks.data")
        ).build());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);
            assertThat(new PDFTextStripper().getText(pdf))
                    .contains("Dòng một", "Dòng hai", "Trang mới");
        }
    }

    private static org.assertj.core.data.Offset<Float> within(float value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}
