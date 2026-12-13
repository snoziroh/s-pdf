package vn.fisca.pdf.writer;

import org.apache.fontbox.cff.CFFCIDFont;
import org.apache.fontbox.cff.CFFParser;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDCIDFontType0;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** OpenType fonts with CFF outlines embed as Type0 / CIDFontType0 with a CID-keyed CFF subset (FontFile3). */
class CffFontEmbeddingTest {

    private static final byte[] INTER = read("Inter-Regular.otf");
    private static final List<String> LINES = List.of(
            "Xin chào Việt Nam", "Đặng Nguyễn – Cộng hòa Xã hội Chủ nghĩa Việt Nam", "Hợp đồng số 01/2026: 1.250.000 ₫");

    private static byte[] read(String name) {
        try {
            return Files.readAllBytes(Path.of(System.getProperty("fisca.cfffonts.dir"), name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static byte[] pdf(byte[] font) {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont embedded = document.embedTrueTypeFont(font);
            PdfCanvas canvas = document.addPage(595.28, 841.89).canvas();
            double y = 780;
            for (String line : LINES) {
                canvas.beginText();
                canvas.setFont(embedded, 16);
                canvas.moveText(50, y);
                canvas.showText(line);
                canvas.endText();
                y -= 30;
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }

    private static int dark(BufferedImage image) {
        int dark = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFF) < 128) {
                    dark++;
                }
            }
        }
        return dark;
    }

    @Test
    void vietnameseRendersAndExtractsThroughACidKeyedCffSubset() throws IOException {
        byte[] pdf = pdf(INTER);
        Path directory = Path.of("target", "generated-pdf");
        Files.createDirectories(directory);
        Files.write(directory.resolve("cff-inter-vietnamese.pdf"), pdf);
        assertThat(pdf.length).as("subset, not the whole 600 KB font").isLessThan(40_000);

        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document).replace("\r\n", "\n");
            for (String line : LINES) {
                assertThat(text).contains(line);
            }
            PDType0Font font = (PDType0Font) document.getPage(0).getResources().getFont(COSName.getPDFName("F1"));
            assertThat(font.getName()).matches("[A-Z]{6}[+]Inter-Regular");
            assertThat(font.getDescendantFont()).isInstanceOf(PDCIDFontType0.class);
            PDStream fontFile = font.getFontDescriptor().getFontFile3();
            assertThat(fontFile).isNotNull();
            assertThat(fontFile.getCOSObject().getNameAsString(COSName.SUBTYPE)).isEqualTo("CIDFontType0C");
            CFFCIDFont program = (CFFCIDFont) new CFFParser()
                    .parse(new RandomAccessReadBuffer(fontFile.toByteArray())).get(0);
            assertThat(program.getName()).isEqualTo(font.getName());
            int distinct = (int) String.join("", LINES).codePoints().distinct().count();
            assertThat(program.getNumCharStrings()).isEqualTo(distinct + 1);

            // The /W widths match each glyph's own advance in the embedded program (2048 units per em).
            for (int cid = 1; cid < program.getNumCharStrings(); cid++) {
                assertThat((double) font.getDescendantFont().getWidth(cid)).as("CID %d", cid)
                        .isCloseTo(program.getType2CharString(cid).getWidth() * 1000.0 / 2048,
                                org.assertj.core.data.Offset.offset(1.0));
            }
            assertThat(dark(new PDFRenderer(document).renderImageWithDPI(0, 72))).isGreaterThan(1500);
        }
    }

    @Test
    void cffAndTrueTypeInOneDocument() throws IOException {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont cff = document.embedTrueTypeFont(INTER);
            PdfFont trueType = document.embedTrueTypeFont(TestFonts.bundled("LiberationSans-Regular.ttf"));
            PdfCanvas canvas = document.addPage(300, 200).canvas();
            canvas.beginText();
            canvas.setFont(cff, 12);
            canvas.moveText(20, 150);
            canvas.showText("Inter: Việt Nam");
            canvas.setFont(trueType, 12);
            canvas.moveText(0, -30);
            canvas.showText("Liberation: Việt Nam");
            canvas.endText();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            try (PDDocument parsed = Loader.loadPDF(out.toByteArray())) {
                String text = new PDFTextStripper().getText(parsed);
                assertThat(text).contains("Inter: Việt Nam").contains("Liberation: Việt Nam");
            }
        }
    }
}
