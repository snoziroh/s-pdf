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
}
