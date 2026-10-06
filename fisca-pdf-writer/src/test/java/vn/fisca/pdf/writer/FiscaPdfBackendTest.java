package vn.fisca.pdf.writer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;
import vn.fisca.pdf.backend.PdfImage;
import vn.fisca.pdf.backend.PdfStandardFont;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** PDFBox appears here only as a test oracle: it must be able to read what the Fisca writer produced. */
class FiscaPdfBackendTest {

    private static final double A4_WIDTH = 595.28;
    private static final double A4_HEIGHT = 841.89;

    /** The one-page document of the acceptance criteria: A4, a line of text, a rectangle and a line. */
    private static byte[] onePage(FiscaPdfBackend backend) {
        try (PdfDocumentHandle document = backend.createDocument()) {
            PdfCanvas canvas = document.addPage(A4_WIDTH, A4_HEIGHT).canvas();
            PdfFont font = document.standardFont(PdfStandardFont.HELVETICA);
            canvas.beginText();
            canvas.setFont(font, 12);
            canvas.moveText(50, 780);
            canvas.showText("Hello Fisca PDF");
            canvas.endText();
            canvas.setLineWidth(1.5);
            canvas.setStrokeColor(0, 0, 0.8);
            canvas.rectangle(50, 700, 200, 50);
            canvas.stroke();
            canvas.setFillColor(0.9, 0.2, 0.2);
            canvas.rectangle(300, 700, 100, 50);
            canvas.fill();
            canvas.moveTo(50, 680);
            canvas.lineTo(400, 680);
            canvas.stroke();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.write(out);
            return out.toByteArray();
        }
    }

    @Test
    void generatesTheOnePageDocumentWithTheExpectedStructure() throws IOException {
        byte[] pdf = onePage(new FiscaPdfBackend(false));
        String text = new String(pdf, StandardCharsets.ISO_8859_1);

        assertThat(text).startsWith("%PDF-1.7");
        assertThat(text).contains("/Type /Catalog", "/Type /Pages", "/Type /Page ", "/MediaBox [0 0 595.28 841.89]",
                "/BaseFont /Helvetica", "xref", "trailer", "startxref", "%%EOF");
        // Uncompressed so the operators are visible.
        assertThat(text).contains("BT\n/F1 12 Tf\n50 780 Td\n(Hello Fisca PDF) Tj\nET\n",
                "50 700 200 50 re\nS\n", "300 700 100 50 re\nf\n", "50 680 m\n400 680 l\nS\n");

        Path target = Path.of("target", "generated-pdf");
        Files.createDirectories(target);
        Files.write(target.resolve("one-page.pdf"), pdf);
    }

    @Test
    void pdfboxCanOpenTheGeneratedFileAndReadItsText() throws IOException {
        for (boolean compress : new boolean[]{false, true}) {
            byte[] pdf = onePage(new FiscaPdfBackend(compress));
            try (PDDocument document = Loader.loadPDF(pdf)) {
                assertThat(document.getNumberOfPages()).isEqualTo(1);
                PDPage page = document.getPage(0);
                assertThat(page.getMediaBox().getWidth()).isEqualTo((float) A4_WIDTH);
                assertThat(page.getMediaBox().getHeight()).isEqualTo((float) A4_HEIGHT);
                assertThat(new PDFTextStripper().getText(document).trim()).isEqualTo("Hello Fisca PDF");
            }
        }
    }

    @Test
    void outputIsByteForByteDeterministic() {
        assertThat(onePage(new FiscaPdfBackend())).isEqualTo(onePage(new FiscaPdfBackend()));
    }

    @Test
    void xrefOffsetsMatchTheObjectsInTheFile() {
        byte[] pdf = onePage(new FiscaPdfBackend(false));
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        int xref = Integer.parseInt(text.replaceAll("(?s).*startxref\n(\\d+)\n%%EOF\n$", "$1"));
        String[] lines = text.substring(xref).split("\n");
        int size = Integer.parseInt(lines[1].split(" ")[1]);
        assertThat(size).isGreaterThan(5);
        for (int number = 1; number < size; number++) {
            int offset = Integer.parseInt(lines[2 + number].substring(0, 10));
            assertThat(text.substring(offset)).startsWith(number + " 0 obj\n");
        }
    }

    @Test
    void multiplePagesShareFontsAndKeepTheirOwnSizes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont regular = document.standardFont(PdfStandardFont.TIMES_ROMAN);
            PdfFont bold = document.standardFont(PdfStandardFont.COURIER_BOLD);
            String[] words = {"first", "second", "third"};
            double[] widths = {200, 300, 400};
            for (int i = 0; i < 3; i++) {
                PdfCanvas canvas = document.addPage(widths[i], 100).canvas();
                canvas.beginText();
                canvas.setFont(i == 1 ? bold : regular, 10);
                canvas.setTextMatrix(1, 0, 0, 1, 10, 50);
                canvas.showText(words[i]);
                canvas.endText();
            }
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            PDFTextStripper stripper = new PDFTextStripper();
            String[] words = {"first", "second", "third"};
            for (int i = 0; i < 3; i++) {
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                assertThat(stripper.getText(document).trim()).isEqualTo(words[i]);
                assertThat(document.getPage(i).getMediaBox().getWidth()).isEqualTo((float) (200 + 100 * i));
            }
            assertThat(document.getPage(1).getResources().getFontNames()).hasSize(1);
        }
    }

    @Test
    void imagesRoundTripThroughPdfbox() throws IOException {
        byte[] rgb = new byte[2 * 2 * 3];
        rgb[0] = (byte) 255; // top-left pixel red
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfImage image = document.createRgbImage(2, 2, rgb);
            assertThat(image.width()).isEqualTo(2);
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.drawImage(image, 10, 20, 40, 30);
            canvas.drawImage(image, 50, 60, 20, 20);
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(document.getPage(0).getResources().getXObjectNames()).hasSize(1);
            var image = (org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject)
                    document.getPage(0).getResources().getXObject(
                            document.getPage(0).getResources().getXObjectNames().iterator().next());
            assertThat(image.getWidth()).isEqualTo(2);
            assertThat(image.getImage().getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFF0000);
        }
    }

    @Test
    void rejectsTextTheFontCannotEncodeInsteadOfDroppingIt() {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.beginText();
            canvas.setFont(document.standardFont(PdfStandardFont.HELVETICA), 12);
            assertThatThrownBy(() -> canvas.showText("Việt")).isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void winAnsiAccentsAreWrittenAsSingleBytes() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend(false).createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.beginText();
            canvas.setFont(document.standardFont(PdfStandardFont.HELVETICA), 10);
            canvas.showText("café €");
            canvas.endText();
            document.write(out);
        }
        assertThat(out.toString(StandardCharsets.ISO_8859_1)).contains("(caf\\351 \\200) Tj");
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(new PDFTextStripper().getText(document).trim()).isEqualTo("café €");
        }
    }

    @Test
    void handlesFromAnotherDocumentOrAClosedDocumentAreRejected() {
        FiscaPdfBackend backend = new FiscaPdfBackend();
        PdfDocumentHandle first = backend.createDocument();
        PdfDocumentHandle second = backend.createDocument();
        PdfFont foreign = first.standardFont(PdfStandardFont.HELVETICA);
        PdfCanvas canvas = second.addPage(100, 100).canvas();
        canvas.beginText();
        assertThatThrownBy(() -> canvas.setFont(foreign, 10)).isInstanceOf(IllegalArgumentException.class);

        second.close();
        assertThatThrownBy(() -> canvas.endText()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> second.addPage(10, 10)).isInstanceOf(IllegalStateException.class);
        first.close();
    }

    @Test
    void invalidDocumentsFailBeforeWritingGarbage() {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            assertThatThrownBy(() -> document.write(new ByteArrayOutputStream()))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> document.addPage(0, 10)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> document.addPage(Double.NaN, 10)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> document.createRgbImage(2, 2, new byte[3]))
                    .isInstanceOf(IllegalArgumentException.class);
            PdfCanvas canvas = document.addPage(10, 10).canvas();
            canvas.saveState();
            assertThatThrownBy(() -> document.write(new ByteArrayOutputStream()))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    private static final vn.fisca.pdf.backend.PdfBackend BACKEND = new FiscaPdfBackend(false);

    @Test
    void clipRestrictsPaintingUntilTheStateIsRestored() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = BACKEND.createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.saveState();
            canvas.rectangle(10, 10, 20, 20);
            canvas.clip();
            canvas.setFillColor(1, 0, 0);
            canvas.rectangle(0, 0, 100, 100);
            canvas.fill();
            canvas.restoreState();
            canvas.setFillColor(0, 0, 1);
            canvas.rectangle(60, 60, 10, 10);
            canvas.fill();
            document.write(out);
        }
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            java.awt.image.BufferedImage image = new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(0, 1.0f);
            assertThat(image.getRGB(20, 100 - 20) & 0xFFFFFF).as("inside the clip").isEqualTo(0xFF0000);
            assertThat(image.getRGB(50, 100 - 50) & 0xFFFFFF).as("clipped away").isEqualTo(0xFFFFFF);
            assertThat(image.getRGB(65, 100 - 65) & 0xFFFFFF).as("after Q the clip is gone").isEqualTo(0x0000FF);
        }
    }

    @Test
    void lineDashIsWrittenAsPatternAndPhase() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = BACKEND.createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.setLineDash(new double[]{3, 1.5}, 0.5);
            canvas.moveTo(0, 50);
            canvas.lineTo(100, 50);
            canvas.stroke();
            canvas.setLineDash(new double[0], 0);
            document.write(out);
        }
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            var tokens = new org.apache.pdfbox.pdfparser.PDFStreamParser(pdf.getPage(0)).parse();
            java.util.List<String> dashes = new java.util.ArrayList<>();
            for (int index = 0; index < tokens.size(); index++) {
                if (tokens.get(index) instanceof org.apache.pdfbox.contentstream.operator.Operator operator
                        && operator.getName().equals("d")) {
                    var pattern = (org.apache.pdfbox.cos.COSArray) tokens.get(index - 2);
                    var phase = (org.apache.pdfbox.cos.COSNumber) tokens.get(index - 1);
                    StringBuilder text = new StringBuilder();
                    for (int item = 0; item < pattern.size(); item++) {
                        text.append(((org.apache.pdfbox.cos.COSNumber) pattern.get(item)).floatValue()).append(' ');
                    }
                    dashes.add(text + "| " + phase.floatValue());
                }
            }
            assertThat(dashes).containsExactly("3.0 1.5 | 0.5", "| 0.0");
        }
    }

    @Test
    void evenOddFillLeavesTheOverlappedAreaUnpainted() throws IOException {
        for (boolean evenOdd : new boolean[]{true, false}) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (PdfDocumentHandle document = BACKEND.createDocument()) {
                PdfCanvas canvas = document.addPage(100, 100).canvas();
                canvas.setFillColor(1, 0, 0);
                canvas.rectangle(10, 10, 80, 80);
                canvas.rectangle(30, 30, 40, 40);
                if (evenOdd) {
                    canvas.fillEvenOdd();
                } else {
                    canvas.fill();
                }
                document.write(out);
            }
            try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
                java.awt.image.BufferedImage image = new org.apache.pdfbox.rendering.PDFRenderer(pdf)
                        .renderImage(0, 1.0f);
                assertThat(image.getRGB(20, 80) & 0xFFFFFF).as("ring").isEqualTo(0xFF0000);
                assertThat(image.getRGB(50, 50) & 0xFFFFFF).as(evenOdd ? "even-odd hole" : "non-zero centre")
                        .isEqualTo(evenOdd ? 0xFFFFFF : 0xFF0000);
            }
        }
    }

    @Test
    void lineCapAndJoinAreWrittenAndValidated() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = BACKEND.createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.setLineCap(1);
            canvas.setLineJoin(2);
            canvas.moveTo(10, 10);
            canvas.lineTo(90, 90);
            canvas.stroke();
            assertThatThrownBy(() -> canvas.setLineCap(3)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> canvas.setLineJoin(-1)).isInstanceOf(IllegalArgumentException.class);
            document.write(out);
        }
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            var tokens = new org.apache.pdfbox.pdfparser.PDFStreamParser(pdf.getPage(0)).parse();
            java.util.List<String> operators = new java.util.ArrayList<>();
            for (int index = 0; index < tokens.size(); index++) {
                if (tokens.get(index) instanceof org.apache.pdfbox.contentstream.operator.Operator operator
                        && (operator.getName().equals("J") || operator.getName().equals("j"))) {
                    operators.add(operator.getName() + " "
                            + ((org.apache.pdfbox.cos.COSNumber) tokens.get(index - 1)).intValue());
                }
            }
            assertThat(operators).containsExactly("J 1", "j 2");
        }
    }

    @Test
    void alphaIsConstantUntilTheStateIsRestored() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = BACKEND.createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.saveState();
            canvas.setFillAlpha(0.5);
            canvas.setFillColor(1, 0, 0);
            canvas.rectangle(0, 0, 40, 100);
            canvas.fill();
            canvas.restoreState();
            canvas.setFillColor(0, 0, 1);
            canvas.rectangle(60, 0, 40, 100);
            canvas.fill();
            canvas.saveState();
            canvas.setStrokeAlpha(0.25);
            canvas.setStrokeColor(0, 0, 0);
            canvas.setLineWidth(10);
            canvas.moveTo(0, 50);
            canvas.lineTo(40, 50);
            canvas.stroke();
            canvas.restoreState();
            document.write(out);
        }
        try (org.apache.pdfbox.pdmodel.PDDocument pdf = org.apache.pdfbox.Loader.loadPDF(out.toByteArray())) {
            java.awt.image.BufferedImage image = new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImage(0, 1.0f);
            int half = image.getRGB(20, 10) & 0xFFFFFF;
            assertThat(half >> 16).isEqualTo(255);
            assertThat((half >> 8) & 255).isBetween(126, 129);
            assertThat(image.getRGB(80, 10) & 0xFFFFFF).as("opaque after Q").isEqualTo(0x0000FF);
            int stroke = (image.getRGB(20, 50) >> 8) & 255;
            assertThat(stroke).as("stroke alpha 0.25 over the half red").isBetween(90, 100);
        }
    }

    @Test
    void alphaOutsideZeroToOneIsRejected() {
        try (PdfDocumentHandle document = BACKEND.createDocument()) {
            PdfCanvas canvas = document.addPage(10, 10).canvas();
            assertThatThrownBy(() -> canvas.setFillAlpha(1.5)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> canvas.setStrokeAlpha(-0.1)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> canvas.setFillAlpha(Double.NaN)).isInstanceOf(IllegalArgumentException.class);
        }
    }
}
