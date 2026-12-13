package vn.fisca.pdf.optimize;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfOptimizerTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /** A smooth gradient with noise: compresses like a photograph. */
    static BufferedImage photo(int width, int height, long seed) {
        Random random = new Random(seed);
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int r = clamp(x * 255 / width + random.nextInt(21) - 10);
                int g = clamp(y * 255 / height + random.nextInt(21) - 10);
                int b = clamp(((x + y) * 128 / (width + height)) + 60 + random.nextInt(21) - 10);
                image.setRGB(x, y, r << 16 | g << 8 | b);
            }
        }
        return image;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    /** Two pages: text plus one large photo drawn small (about 600 dpi), stored losslessly and as JPEG. */
    static byte[] photoDocument() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDImageXObject lossless = LosslessFactory.createFromImage(document, photo(1500, 1000, 1));
            PDImageXObject jpeg = JPEGFactory.createFromImage(document, photo(1500, 1000, 2), 0.95f);
            PDImageXObject[] images = {lossless, jpeg};
            for (int i = 0; i < 2; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 14);
                    content.newLineAtOffset(72, 780);
                    content.showText("Trang " + (i + 1) + " - bao cao kiem tra nen PDF");
                    content.endText();
                    content.drawImage(images[i], 72, 400, 180, 120);
                }
            }
            return save(document);
        }
    }

    static String text(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document);
        }
    }

    /** Mean absolute difference per channel (0..255) between two renderings of the first page at 50 dpi. */
    static double renderDifference(byte[] a, byte[] b) throws IOException {
        try (PDDocument da = Loader.loadPDF(a); PDDocument db = Loader.loadPDF(b)) {
            BufferedImage ia = new PDFRenderer(da).renderImageWithDPI(0, 50);
            BufferedImage ib = new PDFRenderer(db).renderImageWithDPI(0, 50);
            assertThat(ib.getWidth()).isEqualTo(ia.getWidth());
            assertThat(ib.getHeight()).isEqualTo(ia.getHeight());
            long total = 0;
            for (int y = 0; y < ia.getHeight(); y++) {
                for (int x = 0; x < ia.getWidth(); x++) {
                    int p = ia.getRGB(x, y);
                    int q = ib.getRGB(x, y);
                    for (int shift = 0; shift <= 16; shift += 8) {
                        total += Math.abs(((p >> shift) & 0xFF) - ((q >> shift) & 0xFF));
                    }
                }
            }
            return total / (3.0 * ia.getWidth() * ia.getHeight());
        }
    }

    @Test
    void downsamplesAndReencodesPhotosKeepingTextAndLook() throws IOException {
        byte[] input = photoDocument();
        OptimizeResult result = PdfOptimizer.optimize(input, OptimizeOptions.MEDIUM);

        assertThat(result.unchanged()).isFalse();
        assertThat(result.signed()).isFalse();
        assertThat(result.imagesDownsampled()).isEqualTo(2);
        assertThat(result.optimizedSize()).isEqualTo(result.output().length);
        assertThat(result.savedRatio()).isGreaterThan(0.8);
        assertThat(text(result.output())).isEqualTo(text(input));
        assertThat(renderDifference(input, result.output())).isLessThan(4.0);

        try (PDDocument document = Loader.loadPDF(result.output())) {
            assertThat(document.getNumberOfPages()).isEqualTo(2);
            PDImageXObject image = (PDImageXObject) document.getPage(0).getResources()
                    .getXObject(document.getPage(0).getResources().getXObjectNames().iterator().next());
            // 180 pt at 150 dpi = 375 pixels
            assertThat(image.getWidth()).isEqualTo(375);
            assertThat(image.getHeight()).isEqualTo(250);
            assertThat(image.getCOSObject().getCOSName(COSName.FILTER)).isEqualTo(COSName.DCT_DECODE);
        }
        try (PdfReadDocument ours = PdfReader.open(result.output())) {
            assertThat(ours.pageCount()).isEqualTo(2);
        }
    }

    @Test
    void presetsOrderBySize() throws IOException {
        byte[] input = photoDocument();
        long low = PdfOptimizer.optimize(input, OptimizeOptions.LOW).optimizedSize();
        long medium = PdfOptimizer.optimize(input, OptimizeOptions.MEDIUM).optimizedSize();
        long high = PdfOptimizer.optimize(input, OptimizeOptions.HIGH).optimizedSize();
        assertThat(low).isLessThan(input.length);
        assertThat(medium).isLessThan(low);
        assertThat(high).isLessThan(medium);
        assertThat(OptimizeOptions.preset("High")).isEqualTo(OptimizeOptions.HIGH);
        assertThatThrownBy(() -> OptimizeOptions.preset("x")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void keepsLineArtLosslessAndMergesDuplicates() throws IOException {
        byte[] input;
        BufferedImage chart = new BufferedImage(400, 300, BufferedImage.TYPE_INT_RGB);
        java.awt.Graphics2D g = chart.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, 400, 300);
        g.setColor(java.awt.Color.BLUE);
        g.fillRect(40, 100, 60, 180);
        g.setColor(java.awt.Color.RED);
        g.fillRect(140, 50, 60, 230);
        g.dispose();
        try (PDDocument document = new PDDocument()) {
            for (int i = 0; i < 3; i++) {
                // a fresh XObject per page: three identical streams
                PDImageXObject image = LosslessFactory.createFromImage(document, chart);
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, false)) {
                    content.drawImage(image, 72, 400, 400, 300); // 72 dpi: no downsampling
                }
            }
            input = save(document);
        }
        OptimizeResult result = PdfOptimizer.optimize(input, OptimizeOptions.HIGH);
        assertThat(result.unchanged()).isFalse();
        assertThat(result.duplicatesRemoved()).isGreaterThanOrEqualTo(2);
        assertThat(result.imagesDownsampled()).isZero();
        assertThat(renderDifference(input, result.output())).isLessThan(0.01);
        try (PDDocument document = Loader.loadPDF(result.output())) {
            PDImageXObject image = (PDImageXObject) document.getPage(2).getResources()
                    .getXObject(document.getPage(2).getResources().getXObjectNames().iterator().next());
            assertThat(image.getCOSObject().getCOSName(COSName.FILTER)).isEqualTo(COSName.FLATE_DECODE);
            assertThat(image.getImage().getRGB(150, 100) & 0xFFFFFF).isEqualTo(0xFF0000);
        }
    }

    @Test
    void reportsSignedFilesAndKeepsForms() throws IOException {
        byte[] input;
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PDAcroForm form = new PDAcroForm(document);
            form.setSignaturesExist(true);
            form.setAppendOnly(true);
            document.getDocumentCatalog().setAcroForm(form);
            input = save(document);
        }
        OptimizeResult result = PdfOptimizer.optimize(input, OptimizeOptions.LOW);
        assertThat(result.signed()).isTrue();
        try (PDDocument document = Loader.loadPDF(result.output())) {
            assertThat(document.getDocumentCatalog().getAcroForm()).isNotNull();
        }
    }

    @Test
    void corpusReferencePdfsKeepTextAndPages() throws Exception {
        java.util.List<Path> references;
        try (var files = Files.walk(CORPUS)) {
            references = files.filter(p -> p.getFileName().toString().equals("reference.pdf")).sorted().toList();
        }
        assertThat(references).isNotEmpty();
        for (Path reference : references) {
            byte[] input = Files.readAllBytes(reference);
            OptimizeResult result = PdfOptimizer.optimize(input, OptimizeOptions.MEDIUM);
            assertThat(result.optimizedSize()).as(reference.toString()).isLessThanOrEqualTo(input.length);
            assertThat(text(result.output())).as(reference.toString()).isEqualTo(text(input));
            try (PDDocument a = Loader.loadPDF(input); PDDocument b = Loader.loadPDF(result.output())) {
                assertThat(b.getNumberOfPages()).as(reference.toString()).isEqualTo(a.getNumberOfPages());
            }
            assertThat(renderDifference(input, result.output())).as(reference.toString()).isLessThan(3.0);
        }
    }

    @Test
    void fiscaOutputIsCompressedLosslessly() throws Exception {
        byte[] input = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(false).downloadFonts(false)
                .build().render(RenderRequest.builder(InputDocument.of(
                        Files.readAllBytes(CORPUS.resolve("docx/DOCX-BASE-001/input.docx")), "input.docx")).build())
                .output();
        OptimizeResult result = PdfOptimizer.optimize(input, OptimizeOptions.LOW);
        assertThat(text(result.output())).isEqualTo(text(input));
        assertThat(renderDifference(input, result.output())).isLessThan(0.01);
    }

    @Test
    void returnsTheInputWhenNothingCanBeSaved() throws IOException {
        byte[] once = PdfOptimizer.optimize(photoDocument(), OptimizeOptions.HIGH).output();
        OptimizeResult again = PdfOptimizer.optimize(once, OptimizeOptions.LOW);
        if (again.unchanged()) {
            assertThat(again.output()).isSameAs(once);
        } else {
            assertThat(again.optimizedSize()).isLessThan(once.length);
        }
    }
}
