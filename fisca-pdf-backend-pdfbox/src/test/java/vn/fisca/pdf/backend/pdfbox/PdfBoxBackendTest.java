package vn.fisca.pdf.backend.pdfbox;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;
import vn.fisca.pdf.backend.PdfStandardFont;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfBoxBackendTest {

    @Test
    void drawsTheOnePageDocument() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new PdfBoxBackend().createDocument()) {
            PdfCanvas canvas = document.addPage(595.28, 841.89).canvas();
            PdfFont font = document.standardFont(PdfStandardFont.HELVETICA_BOLD);
            assertThat(font.name()).isEqualTo("Helvetica-Bold");
            canvas.beginText();
            canvas.setFont(font, 12);
            canvas.moveText(50, 780);
            canvas.showText("Hello Fisca PDF");
            canvas.endText();
            canvas.rectangle(50, 700, 200, 50);
            canvas.stroke();
            canvas.moveTo(50, 680);
            canvas.lineTo(400, 680);
            canvas.stroke();
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(document).trim()).isEqualTo("Hello Fisca PDF");
        }
    }

    @Test
    void everyStandardFontMapsToAPdfboxFont() {
        try (PdfDocumentHandle document = new PdfBoxBackend().createDocument()) {
            for (PdfStandardFont font : PdfStandardFont.values()) {
                assertThat(document.standardFont(font).name()).isEqualTo(font.baseFontName());
            }
        }
    }

    @Test
    void closedDocumentsAndEmptyDocumentsAreRejected() {
        PdfDocumentHandle document = new PdfBoxBackend().createDocument();
        assertThatThrownBy(() -> document.write(new ByteArrayOutputStream())).isInstanceOf(IllegalStateException.class);
        PdfCanvas canvas = document.addPage(10, 10).canvas();
        document.close();
        assertThatThrownBy(canvas::saveState).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> document.addPage(10, 10)).isInstanceOf(IllegalStateException.class);
    }

    private static final vn.fisca.pdf.backend.PdfBackend BACKEND = new PdfBoxBackend();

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
