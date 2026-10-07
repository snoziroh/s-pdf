package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfRectangle;
import vn.fisca.pdf.core.PdfStream;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Explicit fixtures for every file structure the reader supports. */
class PdfReaderStructureTest {

    private static String contentOf(PdfReadDocument document, int page) {
        PdfStream stream = document.page(page).contentStreams().get(0);
        return new String(document.decode(stream), StandardCharsets.ISO_8859_1);
    }

    @Test
    void classicXrefDocumentExposesVersionPagesBoxesRotationAndContent() {
        byte[] bytes = TestPdf.pages(3).classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(bytes)) {
            assertThat(document.version()).isEqualTo(new PdfVersion(1, 7));
            assertThat(document.revisionCount()).isEqualTo(1);
            assertThat(document.pageCount()).isEqualTo(3);
            assertThat(document.catalog().dictionary().get("Type")).isEqualTo(PdfName.of("Catalog"));
            for (int i = 0; i < 3; i++) {
                PdfPageView page = document.page(i);
                assertThat(page.index()).isEqualTo(i);
                assertThat(page.mediaBox()).isEqualTo(new PdfRectangle(0, 0, 200, 300));
                assertThat(page.cropBox()).isEqualTo(page.mediaBox());
                assertThat(page.rotation()).isEqualTo(90);
                assertThat(page.contentStreams()).hasSize(1);
                assertThat(contentOf(document, i)).isEqualTo("0 0 m " + (i + 10) + " 20 l S");
            }
            assertThat(document.trailer().get("Size")).isEqualTo(PdfNumber.of(9));
        }
    }

    @Test
    void headerVersionsOneZeroToTwoZeroAreAccepted() {
        for (String version : new String[]{"1.0", "1.4", "1.7", "2.0"}) {
            byte[] bytes = TestPdf.pages(1).header("%PDF-" + version + "\n").classic("/Root 1 0 R");
            try (PdfReadDocument document = PdfReader.open(bytes)) {
                String[] parts = version.split("\\.");
                assertThat(document.version()).isEqualTo(new PdfVersion(Integer.parseInt(parts[0]), Integer.parseInt(parts[1])));
            }
        }
        assertThatThrownBy(() -> PdfReader.open(TestPdf.pages(1).header("%PDF-3.0\n").classic("/Root 1 0 R")))
                .isInstanceOf(UnsupportedPdfFeatureException.class);
    }

    @Test
    void junkBeforeTheHeaderIsToleratedAndOffsetsStayHeaderRelative() {
        byte[] pdf = TestPdf.pages(2).classic("/Root 1 0 R");
        byte[] junk = "GARBAGE BEFORE THE HEADER\r\n".repeat(10).getBytes(StandardCharsets.ISO_8859_1);
        byte[] bytes = new byte[junk.length + pdf.length];
        System.arraycopy(junk, 0, bytes, 0, junk.length);
        System.arraycopy(pdf, 0, bytes, junk.length, pdf.length);
        try (PdfReadDocument document = PdfReader.open(bytes)) {
            assertThat(document.pageCount()).isEqualTo(2);
            assertThat(contentOf(document, 1)).startsWith("0 0 m 11");
        }
    }

    @Test
    void headerFartherThanTheSearchWindowIsRejected() {
        byte[] pdf = TestPdf.pages(1).classic("/Root 1 0 R");
        byte[] bytes = new byte[2000 + pdf.length];
        java.util.Arrays.fill(bytes, 0, 2000, (byte) ' ');
        System.arraycopy(pdf, 0, bytes, 2000, pdf.length);
        assertThatThrownBy(() -> PdfReader.open(bytes)).isInstanceOf(MalformedPdfException.class);
    }

    @Test
    void startxrefIsFoundEvenWithTrailingWhitespaceAndNoEofNewline() {
        byte[] pdf = TestPdf.pages(1).classic("/Root 1 0 R");
        byte[] padded = new byte[pdf.length + 300];
        System.arraycopy(pdf, 0, padded, 0, pdf.length);
        java.util.Arrays.fill(padded, pdf.length, padded.length, (byte) '\n');
        try (PdfReadDocument document = PdfReader.open(padded)) {
            assertThat(document.pageCount()).isEqualTo(1);
        }
    }

    @Test
    void multipleXrefSubsectionsWithGapsAreAccepted() {
        TestPdf pdf = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [10 0 R 40 0 R] /Count 2 >>")
                .obj(10, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 10 20] >>")
                .obj(40, "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 30 40] >>");
        byte[] bytes = pdf.classic("/Root 1 0 R");
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        assertThat(text).contains("\n10 1\n").contains("\n40 1\n").contains("\n0 1\n").contains("\n1 2\n");
        try (PdfReadDocument document = PdfReader.open(bytes)) {
            assertThat(document.pageCount()).isEqualTo(2);
            assertThat(document.page(1).mediaBox()).isEqualTo(new PdfRectangle(0, 0, 30, 40));
            assertThat(document.xref().get(10).type()).isEqualTo(PdfXrefEntry.Type.IN_USE);
            assertThat(document.xref().get(11)).isNull();
        }
    }

    @Test
    void inheritedAttributesComeFromTheNearestAncestor() {
        TestPdf pdf = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R 5 0 R] /Count 2 /MediaBox [0 0 100 100] /Rotate 180 /Resources << /ProcSet [/PDF] >> >>")
                .obj(3, "<< /Type /Pages /Parent 2 0 R /Kids [4 0 R] /Count 1 /CropBox [10 10 50 50] >>")
                .obj(4, "<< /Type /Page /Parent 3 0 R /MediaBox 7 0 R >>")
                .obj(5, "<< /Type /Page /Parent 2 0 R /Rotate -90 /Resources << /Font << >> >> >>")
                .obj(7, "[0 0 50 60]");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"))) {
            PdfPageView first = document.page(0);
            assertThat(first.mediaBox()).isEqualTo(new PdfRectangle(0, 0, 50, 60)); // page's own, via a reference
            assertThat(first.cropBox()).isEqualTo(new PdfRectangle(10, 10, 50, 50)); // from the intermediate node
            assertThat(first.rotation()).isEqualTo(180);                               // from the root node
            assertThat(first.resources().get("ProcSet")).isNotNull();
            PdfPageView second = document.page(1);
            assertThat(second.mediaBox()).isEqualTo(new PdfRectangle(0, 0, 100, 100));
            assertThat(second.rotation()).isEqualTo(270);
            assertThat(second.resources().get("Font")).isNotNull();
            assertThat(second.resources().get("ProcSet")).isNull(); // own /Resources replaces the inherited one
            assertThat(second.contentStreams()).isEmpty();
        }
    }

    @Test
    void missingMediaBoxFallsBackToLetter() {
        TestPdf pdf = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R >>");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"))) {
            assertThat(document.page(0).mediaBox()).isEqualTo(new PdfRectangle(0, 0, 612, 792));
        }
    }

    @Test
    void contentsMayBeAnArrayOfStreams() {
        TestPdf pdf = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents [4 0 R 5 0 R] >>")
                .stream(4, "", TestPdf.latin1("q"))
                .stream(5, "", TestPdf.latin1("Q"));
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"))) {
            List<PdfStream> streams = document.page(0).contentStreams();
            assertThat(streams).hasSize(2);
            assertThat(document.decode(streams.get(0))).isEqualTo(TestPdf.latin1("q"));
            assertThat(document.decode(streams.get(1))).isEqualTo(TestPdf.latin1("Q"));
        }
    }

    @Test
    void infoMetadataIsDecodedAndRawValuesAreKept() {
        TestPdf pdf = TestPdf.pages(1)
                .obj(20, "<< /Title (Hello \\(World\\)) /Author <FEFF00540068006F006D0061015B> /Subject <FFFE4100> "
                        + "/Keywords (a, b) /Creator (Fisca) /Producer (\\200\\204) "
                        + "/CreationDate (D:20260102030405+07'00') /ModDate (D:20261231) >>");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R /Info 20 0 R /ID [<0102AA> <0304BB>]"))) {
            PdfDocumentInfo info = document.info();
            assertThat(info.title()).isEqualTo("Hello (World)");
            assertThat(info.author()).isEqualTo("Thomaś");
            assertThat(info.subject()).isEqualTo("A");
            assertThat(info.keywords()).isEqualTo("a, b");
            assertThat(info.creator()).isEqualTo("Fisca");
            assertThat(info.producer()).isEqualTo("•—");
            assertThat(info.creationDateRaw()).isEqualTo("D:20260102030405+07'00'");
            assertThat(info.creationDate()).hasValueSatisfying(date -> {
                assertThat(date.toString()).isEqualTo("2026-01-02T03:04:05+07:00");
            });
            assertThat(info.modDate()).hasValueSatisfying(date -> assertThat(date.toString()).isEqualTo("2026-12-31T00:00Z"));
            assertThat(info.raw().get("Title")).isNotNull();
            PdfDocumentId id = document.documentId().orElseThrow();
            assertThat(id.first()).containsExactly(0x01, 0x02, 0xAA - 256);
            assertThat(id.second()).containsExactly(0x03, 0x04, 0xBB - 256);
        }
    }

    @Test
    void missingInfoAndIdGiveEmptyResults() {
        try (PdfReadDocument document = PdfReader.open(TestPdf.pages(1).classic("/Root 1 0 R"))) {
            assertThat(document.info().title()).isNull();
            assertThat(document.info().creationDate()).isEmpty();
            assertThat(document.documentId()).isEmpty();
        }
    }

    @Test
    void pdfDocEncodingAndUtfBoms() {
        assertThat(PdfTextStrings.decode(new byte[]{(byte) 0xA0, 0x41, (byte) 0xE9})).isEqualTo("€Aé");
        assertThat(PdfTextStrings.decode(new byte[]{(byte) 0xFE, (byte) 0xFF, 0x00, 0x41, (byte) 0xD8, 0x3D, (byte) 0xDE, 0x00}))
                .isEqualTo("A😀");
        assertThat(PdfTextStrings.decode(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF, (byte) 0xC3, (byte) 0xA9})).isEqualTo("é");
        assertThat(PdfTextStrings.decode(new byte[0])).isEmpty();
    }

    @Test
    void linearizedFileIsReadThroughItsFinalXref() {
        TestPdf pdf = TestPdf.pages(1)
                .obj(30, "<< /Linearized 1 /L 1000 /O 3 /E 500 /N 1 /T 900 /H [1 2] >>");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"))) {
            assertThat(document.pageCount()).isEqualTo(1);
        }
    }

    @Test
    void encryptedDocumentIsRejectedClearly() {
        TestPdf pdf = TestPdf.pages(1).obj(9, "<< /Filter /Standard /V 1 /R 2 >>");
        assertThatThrownBy(() -> PdfReader.open(pdf.classic("/Root 1 0 R /Encrypt 9 0 R")))
                .isInstanceOf(EncryptedPdfNotSupportedException.class)
                .isInstanceOf(UnsupportedPdfFeatureException.class);
    }

    @Test
    void xrefStreamWithObjectStreamsIsReadWithAndWithoutPredictor() {
        for (boolean predictor : new boolean[]{false, true}) {
            TestPdf pdf = TestPdf.pages(2);
            byte[] bytes = pdf.xrefStream(1, predictor, 1, 2, 3, 5);
            assertThat(new String(bytes, StandardCharsets.ISO_8859_1)).contains("/Type /XRef").contains("/Type /ObjStm")
                    .doesNotContain("\nxref\n").doesNotContain("trailer");
            try (PdfReadDocument document = PdfReader.open(bytes)) {
                assertThat(document.xref().get(1).type()).isEqualTo(PdfXrefEntry.Type.COMPRESSED);
                assertThat(document.xref().get(4).type()).isEqualTo(PdfXrefEntry.Type.IN_USE);
                assertThat(document.pageCount()).isEqualTo(2);
                assertThat(document.catalog().dictionary().get("Type")).isEqualTo(PdfName.of("Catalog"));
                assertThat(document.page(1).mediaBox()).isEqualTo(new PdfRectangle(0, 0, 200, 300));
                assertThat(contentOf(document, 0)).isEqualTo("0 0 m 10 20 l S");
                assertThat(document.trailer().get("Root")).isNotNull();
            }
        }
    }

    @Test
    void xrefStreamFileWithoutAnyObjectStream() {
        try (PdfReadDocument document = PdfReader.open(TestPdf.pages(2).xrefStream(1, true))) {
            assertThat(document.pageCount()).isEqualTo(2);
            assertThat(document.xref().entries().values()).noneMatch(e -> e.type() == PdfXrefEntry.Type.COMPRESSED);
        }
    }

    @Test
    void hybridFileLooksUpCompressedObjectsThroughXRefStm() {
        TestPdf pdf = TestPdf.pages(1);
        byte[] bytes = pdf.hybrid(1, 50, 51, 1, 2);
        String text = new String(bytes, StandardCharsets.ISO_8859_1);
        assertThat(text).contains("/XRefStm").contains("\nxref\n");
        try (PdfReadDocument document = PdfReader.open(bytes)) {
            assertThat(document.xref().get(1).type()).isEqualTo(PdfXrefEntry.Type.COMPRESSED);
            assertThat(document.pageCount()).isEqualTo(1);
            assertThat(document.catalog().get("Pages")).isInstanceOf(PdfDictionary.class);
        }
    }

    @Test
    void incrementalUpdateLatestRevisionWins() {
        TestPdf base = TestPdf.pages(2).obj(20, "<< /Title (Old) /Author (Kept) >>");
        byte[] first = base.classic("/Root 1 0 R /Info 20 0 R");
        byte[] second = TestPdf.incrementalUpdate(first, Map.of(
                20, "<< /Title (New) >>",
                3, "<< /Type /Page /Parent 2 0 R /Contents 4 0 R /MediaBox [0 0 100 150] >>"), 1, "/Info 20 0 R");
        byte[] third = TestPdf.incrementalUpdate(second, Map.of(20, "<< /Title (Newest) >>"), 1, "/Info 20 0 R");
        try (PdfReadDocument document = PdfReader.open(first)) {
            assertThat(document.info().title()).isEqualTo("Old");
        }
        try (PdfReadDocument document = PdfReader.open(second)) {
            assertThat(document.revisionCount()).isEqualTo(2);
            assertThat(document.info().title()).isEqualTo("New");
            assertThat(document.info().author()).isNull();
            assertThat(document.page(0).mediaBox()).isEqualTo(new PdfRectangle(0, 0, 100, 150));
            assertThat(document.page(1).mediaBox()).isEqualTo(new PdfRectangle(0, 0, 200, 300));
        }
        try (PdfReadDocument document = PdfReader.open(third)) {
            assertThat(document.revisionCount()).isEqualTo(3);
            assertThat(document.info().title()).isEqualTo("Newest");
            assertThat(document.pageCount()).isEqualTo(2);
        }
    }

    @Test
    void incrementalUpdateMayDeleteAnObject() {
        TestPdf base = TestPdf.pages(1).obj(20, "<< /Title (Old) >>");
        byte[] first = base.classic("/Root 1 0 R /Info 20 0 R");
        // a newer free entry hides object 20 from the older revision
        String text = new String(first, StandardCharsets.ISO_8859_1);
        int at = text.lastIndexOf("startxref");
        long prev = Long.parseLong(text.substring(at + 10, text.indexOf('\n', at + 10)));
        String update = "xref\n20 1\n0000000000 00001 f \ntrailer\n<< /Size 21 /Root 1 0 R /Info 20 0 R /Prev " + prev
                + " >>\nstartxref\n" + (first.length) + "\n%%EOF\n";
        byte[] second = (text + update).getBytes(StandardCharsets.ISO_8859_1);
        try (PdfReadDocument document = PdfReader.open(second)) {
            assertThat(document.info().title()).isNull();
            assertThat(document.resolve(new vn.fisca.pdf.core.PdfIndirectReference(20, 1))).isEqualTo(PdfNull.INSTANCE);
        }
    }

    @Test
    void documentCloseReleasesTheSourceAndFurtherUseFailsClearly() {
        PdfReadDocument document = PdfReader.open(TestPdf.pages(1).classic("/Root 1 0 R"));
        PdfPageView page = document.page(0);
        document.close();
        document.close(); // idempotent
        assertThat(document.isClosed()).isTrue();
        assertThatThrownBy(document::pageCount).isInstanceOf(IllegalStateException.class).hasMessageContaining("closed");
        assertThatThrownBy(page::contentStreams).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(document::info).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void pageIndexOutOfRangeIsAnArgumentError() {
        try (PdfReadDocument document = PdfReader.open(TestPdf.pages(1).classic("/Root 1 0 R"))) {
            assertThatThrownBy(() -> document.page(1)).isInstanceOf(IndexOutOfBoundsException.class);
            assertThatThrownBy(() -> document.page(-1)).isInstanceOf(IndexOutOfBoundsException.class);
        }
    }

    @Test
    void pathAndInputStreamAndByteArrayAgree(@TempDir Path dir) throws IOException {
        byte[] bytes = TestPdf.pages(4).classic("/Root 1 0 R");
        Path file = dir.resolve("a.pdf");
        Files.write(file, bytes);
        try (PdfReadDocument fromPath = PdfReader.open(file);
             PdfReadDocument fromStream = PdfReader.open(new ByteArrayInputStream(bytes));
             PdfReadDocument fromBytes = PdfReader.open(bytes)) {
            assertThat(fromPath.pageCount()).isEqualTo(4);
            assertThat(fromStream.pageCount()).isEqualTo(4);
            assertThat(fromBytes.pageCount()).isEqualTo(4);
            assertThat(contentOf(fromPath, 3)).isEqualTo(contentOf(fromBytes, 3));
        }
    }

    @Test
    void opeingAPathDoesNotReadTheWholeFile(@TempDir Path dir) throws IOException {
        byte[] bigData = new byte[24 << 20];
        TestPdf pdf = TestPdf.pages(3).stream(100, "/Type /XObject", bigData);
        Path file = dir.resolve("big.pdf");
        Files.write(file, pdf.classic("/Root 1 0 R"));
        PathPdfSource source = new PathPdfSource(file);
        try (PdfReadDocument document = PdfReader.open(source, PdfReadLimits.defaults())) {
            assertThat(document.pageCount()).isEqualTo(3);
            assertThat(document.page(2).contentStreams()).hasSize(1);
            assertThat(source.length()).isGreaterThan(24L << 20);
            assertThat(source.bytesRead()).isLessThan(1 << 20);
        }
    }

    @Test
    void inputStreamBeyondMemoryThresholdIsSpooledToATempFileAndRemoved(@TempDir Path dir) throws IOException {
        TestPdf pdf = TestPdf.pages(2).stream(100, "/Type /XObject", new byte[10 << 20]);
        byte[] bytes = pdf.classic("/Root 1 0 R");
        long before = countSpoolFiles();
        try (PdfReadDocument document = PdfReader.open(new ByteArrayInputStream(bytes))) {
            assertThat(document.pageCount()).isEqualTo(2);
            assertThat(countSpoolFiles()).isEqualTo(before + 1);
        }
        assertThat(countSpoolFiles()).isEqualTo(before);
    }

    private static long countSpoolFiles() throws IOException {
        try (Stream<Path> files = Files.list(Path.of(System.getProperty("java.io.tmpdir")))) {
            return files.filter(path -> path.getFileName().toString().startsWith("fisca-pdf-")
                    && path.getFileName().toString().endsWith(".tmp")).count();
        }
    }

    @Test
    void failedOpenClosesTheSourceAndLeavesNoSpoolFile() throws IOException {
        long before = countSpoolFiles();
        byte[] notPdf = new byte[9 << 20];
        assertThatThrownBy(() -> PdfReader.open(new ByteArrayInputStream(notPdf))).isInstanceOf(MalformedPdfException.class);
        assertThat(countSpoolFiles()).isEqualTo(before);
    }

    @Test
    void maxFileBytesAppliesToEveryInput(@TempDir Path dir) throws IOException {
        byte[] bytes = TestPdf.pages(1).classic("/Root 1 0 R");
        PdfReadLimits tiny = PdfReadLimits.defaults().toBuilder().maxFileBytes(100).build();
        assertThatThrownBy(() -> PdfReader.open(bytes, tiny)).isInstanceOf(PdfReadLimitExceededException.class);
        assertThatThrownBy(() -> PdfReader.open(new ByteArrayInputStream(bytes), tiny)).isInstanceOf(PdfReadLimitExceededException.class);
        Path file = dir.resolve("a.pdf");
        Files.write(file, bytes);
        assertThatThrownBy(() -> PdfReader.open(file, tiny)).isInstanceOf(PdfReadLimitExceededException.class);
    }

    @Test
    void missingFileIsASourceException(@TempDir Path dir) {
        assertThatThrownBy(() -> PdfReader.open(dir.resolve("nope.pdf"))).isInstanceOf(PdfSourceException.class);
    }

    @Test
    void thousandPageDocumentWithNestedTree() {
        TestPdf pdf = TestPdf.create().obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
        StringBuilder rootKids = new StringBuilder();
        int next = 10;
        for (int group = 0; group < 10; group++) {
            int node = next++;
            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < 100; i++) {
                int page = next++;
                pdf.obj(page, "<< /Type /Page /Parent " + node + " 0 R >>");
                kids.append(page).append(" 0 R ");
            }
            pdf.obj(node, "<< /Type /Pages /Parent 2 0 R /Kids [" + kids + "] /Count 100 >>");
            rootKids.append(node).append(" 0 R ");
        }
        pdf.obj(2, "<< /Type /Pages /Kids [" + rootKids + "] /Count 1000 /MediaBox [0 0 300 400] >>");
        try (PdfReadDocument document = PdfReader.open(pdf.classic("/Root 1 0 R"))) {
            assertThat(document.pageCount()).isEqualTo(1000);
            assertThat(document.page(999).mediaBox().width()).isEqualTo(300);
            assertThat(document.xref().size()).isGreaterThan(1000);
        }
    }

    @Test
    void readOnlyOutputsCannotBeUsedToMutateTheDocument() {
        try (PdfReadDocument document = PdfReader.open(TestPdf.pages(1).classic("/Root 1 0 R"))) {
            PdfDictionary dictionary = document.catalog().dictionary();
            assertThatThrownBy(() -> dictionary.entries().put(PdfName.of("X"), PdfNull.INSTANCE))
                    .isInstanceOf(UnsupportedOperationException.class);
            PdfStream stream = document.page(0).contentStreams().get(0);
            byte[] copy = stream.data();
            copy[0] = 'Z';
            assertThat(stream.data()[0]).isNotEqualTo((byte) 'Z');
        }
    }

    @SuppressWarnings("unused")
    private static void ignore(OutputStream out) {
    }
}
