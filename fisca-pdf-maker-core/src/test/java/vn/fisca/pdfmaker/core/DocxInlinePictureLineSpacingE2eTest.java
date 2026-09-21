package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSpacing;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STLineSpacingRule;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Proportional line spacing grows a line by (multiple - 1) text lines and
 * never scales an inline picture. Measured in Word with a picture-only line:
 * 100pt and 30pt pictures both grow by 1.92pt from single to 1.15 spacing and
 * by 13.3pt at double. Scaling the picture pushed the 665pt diagram of
 * {@code Certificate_Flow_Design.docx} to its own page and every placeholder
 * after it down by 23-27pt.
 */
class DocxInlinePictureLineSpacingE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");

    @Test
    void spacingGrowthDoesNotDependOnThePictureHeight() throws Exception {
        for (int line : new int[]{276, 480}) {
            float tall = markerDistance(line, 100) - markerDistance(240, 100);
            float short_ = markerDistance(line, 30) - markerDistance(240, 30);

            assertThat(tall).as("line %d", line).isCloseTo(short_, within(0.01f));
        }
    }

    @Test
    void doubleSpacingAddsOneTextLine() throws Exception {
        float growth = markerDistance(480, 100) - markerDistance(240, 100);
        float textLine = markerDistance(240, 0) - markerDistance(240, -1);

        assertThat(growth).isCloseTo(textLine, within(0.01f));
    }

    @Test
    void singleSpacedPictureLineIsThePictureHeight() throws Exception {
        float withPicture = markerDistance(240, 100);
        float withoutMiddle = markerDistance(240, -1);

        assertThat(withPicture - withoutMiddle).isCloseTo(100.0f, within(0.01f));
    }

    /**
     * Baseline distance from TOPMARK to BOTMARK around a middle paragraph:
     * a picture of {@code pictureHeight} points, an empty paragraph for 0,
     * nothing for a negative height.
     */
    private static float markerDistance(int line, float pictureHeight) throws Exception {
        DocumentRenderer renderer = new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS));
        byte[] rendered = renderer.render(RenderRequest.builder(
                InputDocument.of(document(line, pictureHeight), "picture.docx")).build()).output();
        Map<String, Float> baselines = new HashMap<>();

        try (PDDocument pdf = Loader.loadPDF(rendered)) {
            new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    baselines.putIfAbsent(text.trim(), positions.getFirst().getYDirAdj());
                }
            }.getText(pdf);
        }

        return baselines.get("BOTMARK") - baselines.get("TOPMARK");
    }

    private static byte[] document(int line, float pictureHeight) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            text(document, "TOPMARK");

            if (pictureHeight >= 0) {
                XWPFParagraph middle = document.createParagraph();
                spacing(middle, line);

                if (pictureHeight > 0) {
                    XWPFRun run = middle.createRun();
                    run.addPicture(new ByteArrayInputStream(png()), Document.PICTURE_TYPE_PNG, "p.png",
                            Units.toEMU(100), Units.toEMU(pictureHeight));
                }
            }

            text(document, "BOTMARK");
            document.write(output);

            return output.toByteArray();
        }
    }

    private static void text(XWPFDocument document, String text) {
        XWPFParagraph paragraph = document.createParagraph();
        spacing(paragraph, 240);
        paragraph.createRun().setText(text);
    }

    private static void spacing(XWPFParagraph paragraph, int line) {
        CTSpacing spacing = paragraph.getCTP().addNewPPr().addNewSpacing();
        spacing.setBefore(BigInteger.ZERO);
        spacing.setAfter(BigInteger.ZERO);
        spacing.setLine(BigInteger.valueOf(line));
        spacing.setLineRule(STLineSpacingRule.AUTO);
    }

    private static byte[] png() throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(20, 20, BufferedImage.TYPE_INT_RGB), "png", bytes);
        return bytes.toByteArray();
    }
}
