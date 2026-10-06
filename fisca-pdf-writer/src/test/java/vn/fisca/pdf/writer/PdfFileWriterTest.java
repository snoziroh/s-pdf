package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfNumber;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfFileWriterTest {

    private static PdfIndirectObject object(int number, long value) {
        return new PdfIndirectObject(new PdfIndirectReference(number), PdfNumber.of(value));
    }

    @Test
    void xrefOffsetsPointAtTheObjectsActuallyWritten() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfFileWriter.write(List.of(object(2, 20), object(1, 10), object(3, 30)),
                new PdfIndirectReference(1), null, out);
        byte[] bytes = out.toByteArray();
        String text = new String(bytes, StandardCharsets.ISO_8859_1);

        assertThat(text).startsWith("%PDF-1.7\n").endsWith("%%EOF\n");
        Matcher startxref = Pattern.compile("startxref\n(\\d+)\n%%EOF\n$").matcher(text);
        assertThat(startxref.find()).isTrue();
        int xrefOffset = Integer.parseInt(startxref.group(1));
        assertThat(text.substring(xrefOffset)).startsWith("xref\n0 4\n0000000000 65535 f \n");

        String[] entries = text.substring(xrefOffset).split("\n");
        for (int number = 1; number <= 3; number++) {
            String entry = entries[2 + number];
            assertThat(entry).hasSize(19).matches("\\d{10} 00000 n ");
            int offset = Integer.parseInt(entry.substring(0, 10));
            assertThat(text.substring(offset)).startsWith(number + " 0 obj\n");
        }
        assertThat(text).contains("trailer\n<< /Size 4 /Root 1 0 R >>\nstartxref");
    }

    @Test
    void trailerNamesTheInfoDictionaryWhenGiven() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfFileWriter.write(List.of(object(1, 1), object(2, 2)), new PdfIndirectReference(1),
                new PdfIndirectReference(2), out);
        assertThat(out.toString(StandardCharsets.ISO_8859_1)).contains("<< /Size 3 /Root 1 0 R /Info 2 0 R >>");
    }

    @Test
    void rejectsGapsDuplicatesAndDanglingTrailerReferences() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThatThrownBy(() -> PdfFileWriter.write(List.of(object(1, 1), object(3, 3)),
                new PdfIndirectReference(1), null, out)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PdfFileWriter.write(List.of(object(1, 1), object(1, 2)),
                new PdfIndirectReference(1), null, out)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PdfFileWriter.write(List.of(object(1, 1)),
                new PdfIndirectReference(5), null, out)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void contentStreamBuilderEmitsOperatorsAndChecksBalance() {
        ContentStreamBuilder content = new ContentStreamBuilder();
        content.saveState()
                .beginText()
                .setFont(vn.fisca.pdf.core.PdfName.of("F1"), 12)
                .moveText(50, 780.5)
                .showText(vn.fisca.pdf.core.PdfString.ofLatin1("Hi (there)"))
                .endText()
                .moveTo(1, 2).lineTo(3, 4).stroke()
                .rectangle(10, 20, 30, 40).fill()
                .transform(1, 0, 0, 1, 5, 6)
                .restoreState();
        assertThat(new String(content.toByteArray(), StandardCharsets.US_ASCII)).isEqualTo("""
                q
                BT
                /F1 12 Tf
                50 780.5 Td
                (Hi \\(there\\)) Tj
                ET
                1 2 m
                3 4 l
                S
                10 20 30 40 re
                f
                1 0 0 1 5 6 cm
                Q
                """);

        assertThatThrownBy(() -> new ContentStreamBuilder().moveText(1, 1)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new ContentStreamBuilder().restoreState()).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new ContentStreamBuilder().beginText().toByteArray())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new ContentStreamBuilder().saveState().toByteArray())
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new ContentStreamBuilder().beginText().beginText())
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void emptyDictionaryObjectsSerialize() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        PdfFileWriter.write(List.of(new PdfIndirectObject(new PdfIndirectReference(1), PdfDictionary.empty())),
                new PdfIndirectReference(1), null, out);
        assertThat(out.toString(StandardCharsets.ISO_8859_1)).contains("1 0 obj\n<< >>\nendobj\n");
    }
}
