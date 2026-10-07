package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.reader.EncryptedPdfNotSupportedException;
import vn.fisca.pdf.reader.PdfPageView;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;
import vn.fisca.pdf.reader.PdfVersion;

import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfManipulationTest {

    private static String line(int tag, int index) {
        return "0 0 m " + tag + " " + (index + 10) + " l S";
    }

    private static List<String> lines(int tag, int... indexes) {
        List<String> result = new ArrayList<>();
        for (int index : indexes) {
            result.add(line(tag, index));
        }
        return result;
    }

    @Test
    void extractFollowsTheRequestedOrderIncludingRepeats() {
        byte[] source = Pdfs.pages(10, 7);
        try (PdfReadDocument document = PdfReader.open(source)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.extract(document, List.of(2, 5, 8, 2), o));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(lines(7, 2, 5, 8, 2));
        }
    }

    @Test
    void deleteKeepsTheRestInSourceOrder() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(4, 7))) {
            byte[] out = Pdfs.run(o -> PdfManipulation.delete(document, Set.of(1, 3), o));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(lines(7, 0, 2));
        }
    }

    @Test
    void reorderIsAPermutation() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(4, 7))) {
            byte[] out = Pdfs.run(o -> PdfManipulation.reorder(document, List.of(3, 1, 0, 2), o));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(lines(7, 3, 1, 0, 2));
            assertThatThrownBy(() -> PdfManipulation.reorder(document, List.of(0, 1, 2), new ByteArrayOutputStream()))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.reorder(document, List.of(0, 1, 1, 2), new ByteArrayOutputStream()))
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }

    @Test
    void duplicateInsertsCopiesAfterTheOriginal() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(3, 7))) {
            byte[] out = Pdfs.run(o -> PdfManipulation.duplicate(document, 1, 1, o));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(lines(7, 0, 1, 1, 2));
            try (PdfReadDocument result = PdfReader.open(out)) {
                // two distinct page objects, each with the output page tree as parent
                assertThat(result.page(1).reference()).isNotEqualTo(result.page(2).reference());
                assertThat(result.page(1).dictionary().get("Parent")).isEqualTo(result.page(2).dictionary().get("Parent"));
                assertThat(result.page(1).dictionary().get("Contents")).isEqualTo(result.page(2).dictionary().get("Contents"));
            }
        }
    }

    @Test
    void mergeKeepsSourceOrderAndEveryPage() {
        try (PdfReadDocument a = PdfReader.open(Pdfs.pages(3, 1));
             PdfReadDocument b = PdfReader.open(Pdfs.pages(2, 2));
             PdfReadDocument c = PdfReader.open(Pdfs.pages(5, 3))) {
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(a, b, c), o));
            List<String> expected = new ArrayList<>(lines(1, 0, 1, 2));
            expected.addAll(lines(2, 0, 1));
            expected.addAll(lines(3, 0, 1, 2, 3, 4));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(expected);
        }
    }

    @Test
    void mergeOfTheSameOpenDocumentTwiceGivesDistinctPagesAndSharedResources() {
        try (PdfReadDocument a = PdfReader.open(Pdfs.pages(2, 1))) {
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(a, a), o));
            assertThat(Pdfs.contents(out)).containsExactlyElementsOf(lines(1, 0, 1, 0, 1));
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.pages().stream().map(PdfPageView::reference).distinct()).hasSize(4);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Pages"))).isEqualTo(1);
            }
        }
    }

    @Test
    void splitWritesOnePdfPerRange() throws Exception {
        List<ByteArrayOutputStream> parts = new ArrayList<>();
        PdfSplitTarget target = (part, range) -> {
            ByteArrayOutputStream stream = new ByteArrayOutputStream();
            parts.add(stream);
            return stream;
        };
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(10, 7))) {
            List<PdfManipulationReport> reports = PdfManipulation.split(document,
                    List.of(PdfPageRange.of(0, 2), PdfPageRange.of(3, 5), PdfPageRange.of(6, 9)), target);
            assertThat(reports).extracting(PdfManipulationReport::pageCount).containsExactly(3, 3, 4);
        }
        assertThat(parts).hasSize(3);
        assertThat(Pdfs.contents(parts.get(0).toByteArray())).containsExactlyElementsOf(lines(7, 0, 1, 2));
        assertThat(Pdfs.contents(parts.get(2).toByteArray())).containsExactlyElementsOf(lines(7, 6, 7, 8, 9));
    }

    @Test
    void splitEveryUsesAShorterLastPart() throws Exception {
        List<ByteArrayOutputStream> parts = new ArrayList<>();
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(10, 7))) {
            PdfManipulation.splitEvery(document, 4, (part, range) -> {
                ByteArrayOutputStream stream = new ByteArrayOutputStream();
                parts.add(stream);
                return stream;
            });
        }
        assertThat(parts.stream().map(p -> Pdfs.contents(p.toByteArray()).size())).containsExactly(4, 4, 2);
    }

    @Test
    void splitValidatesEveryRangeBeforeOpeningAnything() throws Exception {
        List<Integer> opened = new ArrayList<>();
        PdfSplitTarget target = (part, range) -> {
            opened.add(part);
            return OutputStream.nullOutputStream();
        };
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(3, 7))) {
            assertThatThrownBy(() -> PdfManipulation.split(document,
                    List.of(PdfPageRange.of(0, 1), PdfPageRange.of(2, 3)), target))
                    .isInstanceOf(IllegalArgumentException.class);
        }
        assertThat(opened).isEmpty();
    }

    @Test
    void pageRangesRejectNonsense() {
        assertThatThrownBy(() -> PdfPageRange.of(-1, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PdfPageRange.of(3, 2)).isInstanceOf(IllegalArgumentException.class);
        assertThat(PdfPageRange.of(1, 3).pages(5)).containsExactly(1, 2, 3);
        assertThatThrownBy(() -> PdfPageRange.of(1, 5).pages(5)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void invalidRequestsAreRejectedClearly() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(3, 7))) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(), out))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(3), out))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(-1), out))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.delete(document, Set.of(0, 1, 2), out))
                    .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("empty document");
            assertThatThrownBy(() -> PdfManipulation.merge(List.of(), out)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.duplicate(document, 0, 0, out))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfManipulation.extract(null, List.of(0), out))
                    .isInstanceOf(NullPointerException.class);
            assertThat(out.size()).as("nothing written for a rejected request").isZero();
        }
    }

    @Test
    void aClosedSourceFailsAsAStateErrorNotAMalformedPdf() {
        PdfReadDocument document = PdfReader.open(Pdfs.pages(3, 7));
        document.close();
        assertThatThrownBy(() -> PdfManipulation.extract(document, List.of(0), new ByteArrayOutputStream()))
                .isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> PdfManipulation.merge(List.of(document), new ByteArrayOutputStream()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void anEncryptedSourceIsRejectedByTheReaderAsBefore() {
        byte[] encrypted = Pdfs.onePage("").obj(9, "<< /Filter /Standard /V 1 /R 2 /O (x) /U (y) /P -4 >>")
                .classic("/Root 1 0 R /Encrypt 9 0 R");
        assertThatThrownBy(() -> PdfReader.open(encrypted)).isInstanceOf(EncryptedPdfNotSupportedException.class);
    }

    @Test
    void outputIsByteIdenticalAcrossRuns() {
        byte[] source = Pdfs.pages(6, 7);
        try (PdfReadDocument document = PdfReader.open(source)) {
            byte[] first = Pdfs.run(o -> PdfManipulation.extract(document, List.of(5, 0, 3), o));
            byte[] second = Pdfs.run(o -> PdfManipulation.extract(document, List.of(5, 0, 3), o));
            assertThat(second).isEqualTo(first);
        }
        try (PdfReadDocument again = PdfReader.open(source)) {
            byte[] third = Pdfs.run(o -> PdfManipulation.extract(again, List.of(5, 0, 3), o));
            try (PdfReadDocument document = PdfReader.open(source)) {
                assertThat(third).isEqualTo(Pdfs.run(o -> PdfManipulation.extract(document, List.of(5, 0, 3), o)));
            }
        }
    }

    @Test
    void versionIsTheHighestSourceVersionAndNeverLower() {
        byte[] old = TestPdf.create().header("%PDF-1.4\n%âãÏÓ\n")
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 100 100] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R >>").classic("/Root 1 0 R");
        byte[] modern = TestPdf.create().header("%PDF-2.0\n%âãÏÓ\n")
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 100 100] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R >>").classic("/Root 1 0 R");
        try (PdfReadDocument a = PdfReader.open(old); PdfReadDocument b = PdfReader.open(modern);
             PdfReadDocument c = PdfReader.open(Pdfs.pages(1, 1))) {
            assertThat(headerOf(Pdfs.run(o -> assertThat(PdfManipulation.merge(List.of(a), o).version())
                    .isEqualTo(new PdfVersion(1, 4))))).isEqualTo("%PDF-1.4");
            assertThat(headerOf(Pdfs.run(o -> PdfManipulation.merge(List.of(a, b), o)))).isEqualTo("%PDF-2.0");
            assertThat(headerOf(Pdfs.run(o -> PdfManipulation.merge(List.of(b, a), o)))).isEqualTo("%PDF-2.0");
            assertThat(headerOf(Pdfs.run(o -> PdfManipulation.merge(List.of(a, c), o)))).isEqualTo("%PDF-1.7");
        }
    }

    private static String headerOf(byte[] pdf) {
        return new String(pdf, 0, 8, java.nio.charset.StandardCharsets.ISO_8859_1);
    }

    @Test
    void metadataIsTheFirstSourcesAndTheProducerIsFiscas() {
        byte[] first = Pdfs.onePage("").obj(9, "<< /Title (First) /Author (Ann) /Producer (Old) /ModDate (D:20200101000000Z) >>")
                .classic("/Root 1 0 R /Info 9 0 R");
        byte[] second = Pdfs.onePage("").obj(9, "<< /Title (Second) >>").classic("/Root 1 0 R /Info 9 0 R");
        try (PdfReadDocument a = PdfReader.open(first); PdfReadDocument b = PdfReader.open(second)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(a, b), o));
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.info().title()).isEqualTo("First");
                assertThat(result.info().author()).isEqualTo("Ann");
                assertThat(result.info().producer()).isEqualTo("Fisca PDF Manipulation");
                assertThat(result.info().modDateRaw()).isNull();
                assertThat(result.documentId()).as("source /ID is not copied").isEmpty();
            }
        }
    }

    @Test
    void pageGeometryRotationAndUserUnitSurvive() {
        byte[] source = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R 4 0 R 5 0 R 6 0 R] /Count 4 /Rotate 180 >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 595 842] /Rotate 0 >>")
                .obj(4, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 612 792] /CropBox [10 20 300 400] /Rotate 90 >>")
                .obj(5, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 842 595] >>")
                .obj(6, "<< /Type /Page /Parent 2 0 R /MediaBox [-50 -50 250 150] /Rotate 270 /UserUnit 2.5 "
                        + "/BleedBox [0 0 240 140] /TrimBox [5 5 235 135] /ArtBox [10 10 230 130] >>")
                .classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(document), o));
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.pages()).extracting(PdfPageView::rotation).containsExactly(0, 90, 180, 270);
                assertThat(result.page(0).mediaBox().width()).isEqualTo(595);
                assertThat(result.page(1).cropBox().llx()).isEqualTo(10);
                assertThat(result.page(1).cropBox().ury()).isEqualTo(400);
                assertThat(result.page(2).mediaBox().width()).isEqualTo(842);
                assertThat(result.page(3).mediaBox().llx()).isEqualTo(-50);
                PdfDictionary last = result.page(3).dictionary();
                assertThat(((PdfNumber) last.get("UserUnit")).toPdf()).isEqualTo("2.5");
                assertThat(last.get("BleedBox")).isNotNull();
                assertThat(last.get("TrimBox")).isNotNull();
                assertThat(last.get("ArtBox")).isNotNull();
            }
        }
    }

    @Test
    void anEmptyOutputDocumentCannotBeWritten() {
        assertThatThrownBy(() -> new PdfOutputDocument().write(new ByteArrayOutputStream()))
                .isInstanceOf(IllegalStateException.class);
    }

    @Test
    void generatedAndImportedPagesMixInOneOutput() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(2, 7))) {
            PdfOutputDocument output = new PdfOutputDocument();
            output.appendPage(generated(output, "0 0 m 1 1 l S"));
            output.importPage(document, 1);
            output.appendPage(generated(output, "0 0 m 2 2 l S"));
            output.importPage(document, 0);
            byte[] bytes = Pdfs.run(output::write);
            assertThat(Pdfs.contents(bytes)).containsExactly("0 0 m 1 1 l S", line(7, 1), "0 0 m 2 2 l S", line(7, 0));
            try (PdfReadDocument result = PdfReader.open(bytes)) {
                assertThat(result.pageCount()).isEqualTo(4);
                assertThat(result.page(1).mediaBox().width()).isEqualTo(200);
            }
        }
    }

    private static PdfDictionary generated(PdfOutputDocument output, String content) {
        var stream = output.addObject(vn.fisca.pdf.core.PdfStream.of(PdfDictionary.empty(),
                content.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1)));
        return PdfDictionary.builder()
                .put("MediaBox", vn.fisca.pdf.core.PdfArray.ofNumbers(0, 0, 100, 100))
                .put("Contents", stream)
                .build();
    }
}
