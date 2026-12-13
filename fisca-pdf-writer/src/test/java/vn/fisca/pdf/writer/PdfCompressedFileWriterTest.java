package vn.fisca.pdf.writer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfRectangle;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfCompressedFileWriterTest {

    private static PdfIndirectReference ref(int number) {
        return new PdfIndirectReference(number, 0);
    }

    /** A document with {@code pages} pages, so more than one object stream is needed above 50 pages. */
    private static byte[] document(int pages) throws IOException {
        List<PdfIndirectObject> objects = new ArrayList<>();
        int next = 1;
        PdfIndirectReference catalog = ref(next++);
        PdfIndirectReference pagesRef = ref(next++);
        PdfIndirectReference font = ref(next++);
        PdfIndirectReference info = ref(next++);
        objects.add(new PdfIndirectObject(font, PdfDictionary.builder().putName("Type", "Font")
                .putName("Subtype", "Type1").putName("BaseFont", "Helvetica").build()));
        objects.add(new PdfIndirectObject(info, PdfDictionary.builder()
                .put("Title", PdfString.ofBytes("Nén thử".getBytes(StandardCharsets.UTF_8))).build()));
        List<PdfIndirectReference> kids = new ArrayList<>();
        for (int i = 0; i < pages; i++) {
            PdfIndirectReference page = ref(next++);
            PdfIndirectReference content = ref(next++);
            kids.add(page);
            String text = "BT /F1 12 Tf 72 720 Td (Page " + (i + 1) + ") Tj ET";
            objects.add(new PdfIndirectObject(content, PdfStream.of(
                    PdfDictionary.builder().putName("Filter", "FlateDecode").build(),
                    PdfCompressedFileWriter.deflate(text.getBytes(StandardCharsets.US_ASCII)))));
            objects.add(new PdfIndirectObject(page, PdfDictionary.builder().putName("Type", "Page")
                    .put("Parent", pagesRef)
                    .put("MediaBox", new PdfRectangle(0, 0, 612, 792).toPdfArray())
                    .put("Resources", PdfDictionary.builder()
                            .put("Font", PdfDictionary.builder().put("F1", font).build()).build())
                    .put("Contents", content).build()));
        }
        objects.add(new PdfIndirectObject(pagesRef, PdfDictionary.builder().putName("Type", "Pages")
                .put("Kids", new PdfArray(new ArrayList<>(kids))).putInt("Count", pages).build()));
        objects.add(new PdfIndirectObject(catalog, PdfDictionary.builder().putName("Type", "Catalog")
                .put("Pages", pagesRef).build()));
        PdfArray id = new PdfArray(List.of(PdfString.ofBytes(new byte[16]), PdfString.ofBytes(new byte[16])));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfCompressedFileWriter.write(objects, catalog, info, id, "1.7", out);
        return out.toByteArray();
    }

    @Test
    void pdfboxReadsObjectStreamsAndTheXrefStream() throws IOException {
        byte[] pdf = document(120);
        String head = new String(pdf, 0, 9, StandardCharsets.ISO_8859_1);
        assertThat(head).isEqualTo("%PDF-1.7\n");
        String all = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(all).contains("/Type /XRef").contains("/Type /ObjStm").doesNotContain("\nxref\n");
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(120);
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(120);
            stripper.setEndPage(120);
            assertThat(stripper.getText(document).trim()).isEqualTo("Page 120");
        }
    }

    @Test
    void rejectsGapsAndOldVersions() {
        List<PdfIndirectObject> objects = List.of(new PdfIndirectObject(ref(2), PdfDictionary.builder().build()));
        assertThatThrownBy(() -> PdfCompressedFileWriter.write(objects, ref(2), null, null, "1.7",
                new ByteArrayOutputStream())).isInstanceOf(IllegalArgumentException.class);
        List<PdfIndirectObject> one = List.of(new PdfIndirectObject(ref(1), PdfDictionary.builder().build()));
        assertThatThrownBy(() -> PdfCompressedFileWriter.write(one, ref(1), null, null, "1.4",
                new ByteArrayOutputStream())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void pngUpPredictorIsReversible() {
        byte[] rows = {1, 2, 3, 4, 5, 6, 7, 9, 11};
        byte[] encoded = PdfCompressedFileWriter.pngUp(rows, 3);
        assertThat(encoded).hasSize(12);
        assertThat(encoded[0]).isEqualTo((byte) 2);
        assertThat(encoded[5]).isEqualTo((byte) 3); // 4 - 1
    }
}
