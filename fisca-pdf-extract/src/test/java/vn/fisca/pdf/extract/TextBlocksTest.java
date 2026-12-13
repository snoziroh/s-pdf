package vn.fisca.pdf.extract;

import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** {@link TextBlocks}: lines become the paragraphs a user would edit as one box. */
class TextBlocksTest {

    @Test
    void groupsLinesIntoParagraphsWithTheirSizeSpacingFontAndAlignment() throws IOException {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (document, page, content) -> {
            PDType0Font bold = TestPdfs.noto(document, "Bold");
            PDType0Font regular = TestPdfs.noto(document, "Regular");
            // A centred title
            String title = "Quyết định bổ nhiệm";
            float width = bold.getStringWidth(title) / 1000 * 18;
            TestPdfs.text(content, bold, 18, (595 - width) / 2, 780, title);
            // A left-aligned paragraph of three lines, 14 pt apart
            TestPdfs.text(content, regular, 11, 72, 740, "Căn cứ Luật Giao dịch điện tử ngày 22 tháng 6 năm 2023;");
            TestPdfs.text(content, regular, 11, 72, 726, "Căn cứ Nghị định về chữ ký số và dịch vụ chứng thực;");
            TestPdfs.text(content, regular, 11, 72, 712, "Xét đề nghị của Trưởng phòng.");
            // After a wide gap, another paragraph
            TestPdfs.text(content, regular, 11, 72, 670, "Điều 1. Bổ nhiệm ông Nguyễn Văn A");
            TestPdfs.text(content, regular, 11, 72, 656, "giữ chức vụ Trưởng nhóm.");
            // Two columns on the same rows stay apart
            TestPdfs.text(content, regular, 10, 72, 560, "Nơi nhận:");
            TestPdfs.text(content, regular, 10, 72, 547, "Như Điều 1;");
            TestPdfs.text(content, regular, 10, 380, 560, "GIÁM ĐỐC");
        });
        List<TextBlock> blocks = blocks(pdf);

        assertThat(blocks).extracting(TextBlock::text).containsExactly(
                "Quyết định bổ nhiệm",
                "Căn cứ Luật Giao dịch điện tử ngày 22 tháng 6 năm 2023; Căn cứ Nghị định về chữ ký số và dịch vụ "
                        + "chứng thực; Xét đề nghị của Trưởng phòng.",
                "Điều 1. Bổ nhiệm ông Nguyễn Văn A giữ chức vụ Trưởng nhóm.",
                "Nơi nhận: Như Điều 1;",
                "GIÁM ĐỐC");
        TextBlock title = blocks.get(0);
        assertThat(title.font().bold()).isTrue();
        assertThat(title.fontSize()).isCloseTo(18, within(0.1));
        TextBlock paragraph = blocks.get(1);
        assertThat(paragraph.lines()).hasSize(3);
        assertThat(paragraph.fontSize()).isCloseTo(11, within(0.1));
        assertThat(paragraph.lineHeight()).isCloseTo(14, within(0.01));
        assertThat(paragraph.font().bold()).isFalse();
        assertThat(paragraph.alignment()).isEqualTo(TextBlock.Alignment.LEFT);
        assertThat(paragraph.x()).isCloseTo(72, within(0.5));
        assertThat(paragraph.firstBaseline()).isCloseTo(842 - 740, within(0.5));
        assertThat(paragraph.y()).isLessThan(paragraph.firstBaseline());
        assertThat(paragraph.y() + paragraph.height()).isGreaterThan(842 - 712);
    }

    @Test
    void splitsJustifiedParagraphsThatHaveNoSpaceBetweenThem() throws IOException {
        String[][] paragraphs = {
                {"Điều 1. Bên A cung cấp cho Bên B dịch vụ ký số", "trực tuyến theo các điều khoản dưới đây và cam kết", "thực hiện đúng."},
                {"Điều 2. Hai bên thống nhất mọi thay đổi phải lập", "phụ lục bằng văn bản."}};
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (document, page, content) -> {
            PDType0Font regular = TestPdfs.noto(document, "Regular");
            float target = 0;
            for (String[] paragraph : paragraphs) {
                for (int i = 0; i < paragraph.length - 1; i++) {
                    target = Math.max(target, regular.getStringWidth(paragraph[i]) / 1000 * 12);
                }
            }
            float y = 760;
            for (String[] paragraph : paragraphs) {
                for (int i = 0; i < paragraph.length; i++) {
                    String line = paragraph[i];
                    content.beginText();
                    content.setFont(regular, 12);
                    if (i < paragraph.length - 1) {
                        // Stretch every line but the last to the right margin, like justified text
                        float natural = regular.getStringWidth(line) / 1000 * 12;
                        content.setCharacterSpacing((target + 2 - natural) / (line.codePointCount(0, line.length()) - 1));
                    } else {
                        content.setCharacterSpacing(0);
                    }
                    content.newLineAtOffset(72, y);
                    content.showText(line);
                    content.endText();
                    y -= 15;
                }
            }
        });
        List<TextBlock> blocks = blocks(pdf);

        assertThat(blocks).extracting(TextBlock::text).containsExactly(
                "Điều 1. Bên A cung cấp cho Bên B dịch vụ ký số trực tuyến theo các điều khoản dưới đây và cam kết "
                        + "thực hiện đúng.",
                "Điều 2. Hai bên thống nhất mọi thay đổi phải lập phụ lục bằng văn bản.");
        assertThat(blocks.get(0).alignment()).isEqualTo(TextBlock.Alignment.JUSTIFY);
    }

    @Test
    void recognisesCentredLinesAndLeavesOutInvisibleText() throws IOException {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (document, page, content) -> {
            PDType0Font regular = TestPdfs.noto(document, "Regular");
            for (int i = 0; i < 3; i++) {
                String line = List.of("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", "Độc lập - Tự do - Hạnh phúc",
                        "Hà Nội, ngày 13 tháng 12 năm 2026").get(i);
                float width = regular.getStringWidth(line) / 1000 * 12;
                TestPdfs.text(content, regular, 12, (595 - width) / 2, 780 - i * 15, line);
            }
            content.beginText();
            content.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
            content.setFont(regular, 12);
            content.newLineAtOffset(72, 400);
            content.showText("Lớp chữ ẩn của bản quét");
            content.endText();
        });
        List<TextBlock> blocks = blocks(pdf);

        assertThat(blocks).hasSize(1);
        assertThat(blocks.get(0).alignment()).isEqualTo(TextBlock.Alignment.CENTER);
        assertThat(blocks.get(0).lines()).hasSize(3);
    }

    @Test
    void erasingABlockRemovesExactlyItsText() throws IOException {
        byte[] pdf = TestPdfs.onePage(PDRectangle.A4, 0, (document, page, content) -> {
            PDType0Font regular = TestPdfs.noto(document, "Regular");
            TestPdfs.text(content, regular, 12, 72, 700, "Đoạn thứ nhất, dòng một");
            TestPdfs.text(content, regular, 12, 72, 685, "Đoạn thứ nhất, dòng hai");
            TestPdfs.text(content, regular, 12, 72, 640, "Đoạn thứ hai giữ nguyên");
        });
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            TextBlock first = TextBlocks.blocks(new PdfContentExtractor(document).page(0)).get(0);
            PdfTextEraser.Rewrite rewrite = new PdfTextEraser(document).erase(0, List.of(
                    new PdfTextEraser.Region(first.x(), first.y(), first.width(), first.height())));
            assertThat(rewrite).isNotNull();
            assertThat(rewrite.forms()).isEmpty();
            assertThat(rewrite.erased()).isEqualTo("Đoạn thứ nhất, dòng một".length() + "Đoạn thứ nhất, dòng hai".length());
        }
    }

    private static List<TextBlock> blocks(byte[] pdf) throws IOException {
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            return TextBlocks.blocks(new PdfContentExtractor(document).page(0));
        }
    }
}
