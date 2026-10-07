package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfStandardFont;
import vn.fisca.pdf.backend.pdfbox.PdfBoxBackend;
import vn.fisca.pdf.writer.FiscaPdfBackend;

import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class PdfBackendFactoryTest {

    @Test
    void defaultsToFisca() {
        assertThat(PdfBackendFactory.DEFAULT_TYPE).isEqualTo(PdfBackendType.FISCA);
        assertThat(PdfBackendFactory.createDefault()).isInstanceOf(FiscaPdfBackend.class);
    }

    @Test
    void createsEachBackendType() {
        assertThat(PdfBackendFactory.create(PdfBackendType.PDFBOX)).isInstanceOf(PdfBoxBackend.class);
        assertThat(PdfBackendFactory.create(PdfBackendType.FISCA)).isInstanceOf(FiscaPdfBackend.class);
    }

    /** Unicode text through the abstraction only: both backends embed the same TrueType font and extract alike. */
    @Test
    void bothBackendsEmbedUnicodeFonts() throws IOException {
        byte[] font;
        try (var in = PdfBackendFactoryTest.class.getResourceAsStream(
                "/vn/fisca/pdfmaker/core/fonts/LiberationSans-Regular.ttf")) {
            font = in.readAllBytes();
        }
        for (PdfBackendType type : PdfBackendType.values()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (PdfDocumentHandle document = PdfBackendFactory.create(type).createDocument()) {
                PdfCanvas canvas = document.addPage(595, 842).canvas();
                canvas.beginText();
                canvas.setFont(document.embedTrueTypeFont(font), 14);
                canvas.moveText(72, 700);
                canvas.showText("Cộng hòa Xã hội Chủ nghĩa Việt Nam");
                canvas.endText();
                document.write(out);
            }
            try (PDDocument loaded = Loader.loadPDF(out.toByteArray())) {
                assertThat(new PDFTextStripper().getText(loaded).trim()).as(type.name())
                        .isEqualTo("Cộng hòa Xã hội Chủ nghĩa Việt Nam");
            }
        }
    }

    /** The same drawing code, written only against the abstraction, must give equivalent documents on both backends. */
    @Test
    void bothBackendsRenderTheSameDrawingCode() throws IOException {
        for (PdfBackendType type : PdfBackendType.values()) {
            PdfBackend backend = PdfBackendFactory.create(type);
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try (PdfDocumentHandle document = backend.createDocument()) {
                PdfCanvas canvas = document.addPage(595, 842).canvas();
                canvas.beginText();
                canvas.setFont(document.standardFont(PdfStandardFont.TIMES_ROMAN), 14);
                canvas.moveText(72, 700);
                canvas.showText("Same on both backends");
                canvas.endText();
                canvas.rectangle(72, 600, 100, 40);
                canvas.fill();
                document.write(out);
            }
            try (PDDocument loaded = Loader.loadPDF(out.toByteArray())) {
                assertThat(loaded.getNumberOfPages()).as(type.name()).isEqualTo(1);
                assertThat(new PDFTextStripper().getText(loaded).trim()).as(type.name())
                        .isEqualTo("Same on both backends");
            }
        }
    }
}
