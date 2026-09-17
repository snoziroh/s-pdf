package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PptxBaselineE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersOneSlideSizedPagePerVisibleSlideInOrder() throws Exception {
        RenderResult result = renderBaseline();

        assertThat(result.outputFormat()).isEqualTo(OutputFormat.PDF);
        assertThat(result.metadata().inputFormat())
                .isEqualTo(DocumentFormat.PPTX);
        assertThat(result.metadata().pageCount()).isEqualTo(3);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.output()).startsWith("%PDF-".getBytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);

            for (int page = 0; page < 3; page++) {
                assertThat(pdf.getPage(page).getMediaBox().getWidth())
                        .isCloseTo(960.0f, within(0.01f));
                assertThat(pdf.getPage(page).getMediaBox().getHeight())
                        .isCloseTo(540.0f, within(0.01f));
            }

            String titleSlide = pageText(pdf, 1);
            assertThat(titleSlide).contains(
                    "Bản trình bày cơ sở",
                    "Fisca corpus PPTX-BASE-001"
            );
            assertThat(titleSlide.indexOf("Bản trình bày cơ sở"))
                    .isLessThan(titleSlide.indexOf("Fisca corpus"));

            String bulletSlide = pageText(pdf, 2);
            assertThat(bulletSlide).containsSubsequence(
                    "Danh sách dấu đầu dòng",
                    "Mục thứ nhất",
                    "Mục thứ hai",
                    "Mục con hai một",
                    "Mục con hai hai",
                    "Mục thứ ba"
            );

            assertThat(pageText(pdf, 3)).contains("Lớp trên cùng");
            assertThat(allText(pdf)).doesNotContain("Slide ẩn");
        }
    }

    @Test
    void resolvesPlaceholderPositionsAndBulletIndentFromLayout()
            throws Exception {
        RenderResult result = renderBaseline();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> title = line(glyphs(pdf, 1), "B");
            float left = title.get(0).getXDirAdj();
            TextPosition lastGlyph = title.get(title.size() - 1);
            float right = lastGlyph.getXDirAdj() + lastGlyph.getWidthDirAdj();

            // The centred title sits inside the 120..840 pt placeholder.
            assertThat((left + right) / 2).isCloseTo(480.0f, within(6.0f));
            assertThat(left).isGreaterThan(120.0f);

            List<TextPosition> bullets = glyphs(pdf, 2);
            float levelOne = firstX(bullets, "Mục thứ nhất");
            float levelTwo = firstX(bullets, "Mục con hai một");
            float levelOneAgain = firstX(bullets, "Mục thứ ba");

            // Anchors A2 and A3, measured on a PowerPoint export.
            assertThat(levelOne).isCloseTo(91.2f, within(1.0f));
            assertThat(levelTwo).isCloseTo(127.2f, within(1.0f));
            assertThat(levelOneAgain).isCloseTo(levelOne, within(0.5f));
            assertThat(firstY(bullets, "Mục thứ ba"))
                    .isCloseTo(312.8f, within(2.0f));
            assertThat(pageText(pdf, 2)).contains("•");
        }
    }

    @Test
    void drawsShapesBackToFrontWithTextBoxOnTop() throws Exception {
        RenderResult result = renderBaseline();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            BufferedImage slide = new PDFRenderer(pdf)
                    .renderImageWithDPI(2, 72.0f);

            assertThat(rgb(slide, 100, 130)).isEqualTo(0x2E5E9E);
            assertThat(rgb(slide, 300, 230)).isEqualTo(0xF2C200);
            assertThat(rgb(slide, 60, 60)).isEqualTo(0xFFFFFF);

            List<TextPosition> text = glyphs(pdf, 3);
            TextPosition first = text.stream()
                    .filter(glyph -> glyph.getUnicode().equals("L"))
                    .findFirst()
                    .orElseThrow();

            // Anchor A6: text box at 360,252 with default 7.2/3.6 pt insets;
            // expected values measured on a PowerPoint export.
            assertThat(first.getXDirAdj()).isCloseTo(367.3f, within(1.5f));
            assertThat(first.getYDirAdj()).isCloseTo(278.2f, within(1.5f));
            assertThat(first.getFontSizeInPt()).isCloseTo(24.0f,
                    within(0.01f));

            // The oval would be yellow here; the glyph drawn above it wins.
            assertThat(darkestLuminance(slide,
                    Math.round(first.getXDirAdj()),
                    Math.round(first.getYDirAdj() - 12),
                    Math.round(first.getWidthDirAdj()),
                    10))
                    .isLessThan(80);
        }
    }

    private static RenderResult renderBaseline() throws Exception {
        byte[] source = Files.readAllBytes(CORPUS.resolve(
                "pptx/PPTX-BASE-001/input.pptx"
        ));
        DefaultDocumentRenderer renderer = new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        );

        return renderer.render(RenderRequest.builder(
                InputDocument.of(source, "slides.bin")
        ).build());
    }

    private static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    private static int darkestLuminance(
            BufferedImage image,
            int x,
            int y,
            int width,
            int height
    ) {
        int darkest = 255;

        for (int dx = 0; dx < Math.max(1, width); dx++) {
            for (int dy = 0; dy < height; dy++) {
                Color color = new Color(image.getRGB(x + dx, y + dy));
                int luminance = (color.getRed() * 299
                        + color.getGreen() * 587
                        + color.getBlue() * 114) / 1000;
                darkest = Math.min(darkest, luminance);
            }
        }

        return darkest;
    }

    private static float firstY(List<TextPosition> glyphs, String text) {
        return glyphAt(glyphs, text).getYDirAdj();
    }

    private static float firstX(List<TextPosition> glyphs, String text) {
        return glyphAt(glyphs, text).getXDirAdj();
    }

    private static TextPosition glyphAt(
            List<TextPosition> glyphs,
            String text
    ) {
        StringBuilder joined = new StringBuilder();
        List<TextPosition> order = new ArrayList<>();

        for (TextPosition glyph : glyphs) {
            joined.append(glyph.getUnicode());
            order.add(glyph);
        }

        // Spaces advance the pen but are not drawn as glyphs.
        int index = joined.indexOf(text.replace(" ", ""));
        assertThat(index).as("glyphs for %s", text).isNotNegative();
        return order.get(index);
    }

    private static List<TextPosition> line(
            List<TextPosition> glyphs,
            String firstGlyph
    ) {
        TextPosition start = glyphs.stream()
                .filter(glyph -> glyph.getUnicode().equals(firstGlyph))
                .findFirst()
                .orElseThrow();

        return glyphs.stream()
                .filter(glyph -> Math.abs(glyph.getYDirAdj()
                        - start.getYDirAdj()) < 1.0f)
                .toList();
    }

    private static String pageText(PDDocument pdf, int page)
            throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf).replaceAll("\\s+", " ");
    }

    private static String allText(PDDocument pdf) throws IOException {
        return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
    }

    private static List<TextPosition> glyphs(PDDocument pdf, int page)
            throws IOException {
        List<TextPosition> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(
                    String text,
                    List<TextPosition> positions
            ) {
                glyphs.addAll(positions);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(pdf);
        return glyphs;
    }
}
