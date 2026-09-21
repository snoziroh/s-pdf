package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Paragraph spacing that does not fit at the bottom of a page is dropped, not
 * carried to the top of the next one. In {@code Certificate_Flow_Design.docx}
 * Word starts page 3 with Heading 1 at the top margin although the style asks
 * for 18pt before; carrying it pushed every later placeholder down.
 */
class DocxPageTopSpacingE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");

    @Test
    void spacingThatEndsThePageDoesNotMoveTheNextPageDown() throws Exception {
        Map<String, float[]> positions = render(document());

        float[] first = positions.get("FILLER0");
        float[] spaced = positions.get("SPACED");

        assertThat(spaced[0]).isEqualTo(2.0f);
        assertThat(first[0]).isEqualTo(1.0f);
        assertThat(spaced[1]).isCloseTo(first[1], within(0.01f));
    }

    /** Page number and baseline of each marker. */
    private static Map<String, float[]> render(byte[] source) throws Exception {
        DocumentRenderer renderer = new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS));
        byte[] rendered = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "spacing.docx")).build()).output();
        Map<String, float[]> positions = new HashMap<>();

        try (PDDocument pdf = Loader.loadPDF(rendered)) {
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                int number = page;
                PDFTextStripper stripper = new PDFTextStripper() {
                    @Override
                    protected void writeString(String text, List<TextPosition> glyphs) {
                        positions.putIfAbsent(text.trim(), new float[]{number, glyphs.getFirst().getYDirAdj()});
                    }
                };
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                stripper.getText(pdf);
            }
        }

        return positions;
    }

    /** Forty short paragraphs, then one asking for 400pt before it. */
    private static byte[] document() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            for (int index = 0; index < 40; index++) {
                document.createParagraph().createRun().setText("FILLER" + index);
            }

            XWPFParagraph spaced = document.createParagraph();
            spaced.setSpacingBefore(400 * 20);
            spaced.createRun().setText("SPACED");
            document.write(output);

            return output.toByteArray();
        }
    }
}
