package vn.fisca.pdf.reader;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.TimeZone;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Real PDFs from three writers (Fisca, PDFBox, the frozen baseline), each compared against PDFBox as the oracle. */
class PdfReaderCorpusTest {

    private static final Path FIXTURES = Path.of("..", "fixtures");
    private static final Path CORPUS = FIXTURES.resolve("corpus");

    private static byte[] render(PdfBackendType backend, String fixture, String fileName) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(backend).systemFonts(false).downloadFonts(false).build();
        return renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(fixture)), fileName)).build()).output();
    }

    /** What every reader of a real page must be able to do, whichever writer produced the file. */
    private static void assertFullyReadable(String name, byte[] pdf, int expectedPages) {
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertThat(document.pageCount()).as(name).isEqualTo(expectedPages);
            assertThat(document.catalog().dictionary().get("Pages")).as(name).isNotNull();
            int withContent = 0;
            for (PdfPageView page : document.pages()) {
                assertThat(page.mediaBox().width()).as(name + " width").isPositive();
                assertThat(page.mediaBox().height()).as(name + " height").isPositive();
                assertThat(page.resources()).as(name + " resources").isNotNull();
                for (PdfStream stream : page.contentStreams()) {
                    byte[] decoded = document.decode(stream);
                    assertThat(decoded.length).isPositive();
                    withContent++;
                }
            }
            assertThat(withContent).as(name + " pages with content").isPositive();
        }
    }

    static Stream<Arguments> officeFixtures() {
        return Stream.of(
                Arguments.of("docx/DOCX-BASE-001/input.docx", "report.docx"),
                Arguments.of("docx/DOCX-TPL-001/input.docx", "template.docx"),
                Arguments.of("docx/DOCX-JUSTIFY-001/input.docx", "justify.docx"),
                Arguments.of("xlsx/XLSX-BASE-001/input.xlsx", "workbook.xlsx"),
                Arguments.of("xlsx/XLSX-TPL-001/input.xlsx", "template.xlsx"),
                Arguments.of("pptx/PPTX-BASE-001/input.pptx", "slides.pptx"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("officeFixtures")
    void fiscaGeneratedPdfsAreReadAndAgreeWithPdfbox(String fixture, String fileName) throws Exception {
        byte[] pdf = render(PdfBackendType.FISCA, fixture, fileName);
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertThat(document.version()).isEqualTo(new PdfVersion(1, 7));
            assertThat(document.revisionCount()).isEqualTo(1);
            assertFullyReadable("fisca " + fixture, pdf, document.pageCount());
            assertThat(document.pageCount()).isPositive();
        }
        PdfBoxOracle.assertAgrees("fisca " + fixture, pdf);
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("officeFixtures")
    void pdfboxBackendGeneratedPdfsAreReadAndAgreeWithPdfbox(String fixture, String fileName) throws Exception {
        byte[] pdf = render(PdfBackendType.PDFBOX, fixture, fileName);
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertFullyReadable("pdfbox " + fixture, pdf, document.pageCount());
        }
        PdfBoxOracle.assertAgrees("pdfbox " + fixture, pdf);
    }

    static Stream<Path> frozenBaselinePdfs() throws Exception {
        try (Stream<Path> files = Files.walk(FIXTURES)) {
            List<Path> pdfs = files.filter(path -> path.toString().endsWith(".pdf")).sorted().toList();
            assertThat(pdfs).hasSizeGreaterThan(40);
            return pdfs.stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("frozenBaselinePdfs")
    void frozenBaselineAndReferencePdfsAgreeWithPdfbox(Path file) throws Exception {
        byte[] pdf = Files.readAllBytes(file);
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            assertFullyReadable(file.toString(), pdf, document.pageCount());
        }
        PdfBoxOracle.assertAgrees(file.toString(), pdf);
    }

    private static byte[] pdfboxDocument(CompressParameters compression) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDDocumentInformation info = document.getDocumentInformation();
            info.setTitle("Tiêu đề — Thử nghiệm");
            info.setAuthor("Fisca");
            info.setSubject("Reader");
            info.setKeywords("pdf, reader");
            info.setCreator("test");
            info.setProducer("PDFBox");
            Calendar created = new GregorianCalendar(TimeZone.getTimeZone("GMT+07:00"));
            created.clear();
            created.set(2026, Calendar.MARCH, 4, 5, 6, 7);
            info.setCreationDate(created);
            PDRectangle[] sizes = {PDRectangle.A4, PDRectangle.LETTER, new PDRectangle(300, 100)};
            int[] rotations = {0, 90, 270};
            for (int i = 0; i < 3; i++) {
                PDPage page = new PDPage(sizes[i]);
                page.setRotation(rotations[i]);
                if (i == 1) {
                    page.setCropBox(new PDRectangle(10, 10, 200, 300));
                }
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(50, 100);
                    content.showText("Page " + i);
                    content.endText();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out, compression);
            return out.toByteArray();
        }
    }

    @Test
    void pdfboxClassicAndCompressedSavesAreBothReadable() throws Exception {
        byte[] classic = pdfboxDocument(CompressParameters.NO_COMPRESSION);
        byte[] compressed = pdfboxDocument(CompressParameters.DEFAULT_COMPRESSION);
        assertThat(new String(classic, StandardCharsets.ISO_8859_1)).contains("\nxref\n");
        String modern = new String(compressed, StandardCharsets.ISO_8859_1);
        assertThat(modern).contains("/Type /XRef").contains("/ObjStm").doesNotContain("\nxref\n");
        for (byte[] pdf : List.of(classic, compressed)) {
            try (PdfReadDocument document = PdfReader.open(pdf)) {
                assertThat(document.pageCount()).isEqualTo(3);
                assertThat(document.page(0).mediaBox().width()).isCloseTo(595.27, org.assertj.core.api.Assertions.within(0.01));
                assertThat(document.page(0).mediaBox().height()).isCloseTo(841.89, org.assertj.core.api.Assertions.within(0.01));
                assertThat(document.page(1).rotation()).isEqualTo(90);
                assertThat(document.page(1).cropBox()).isEqualTo(new vn.fisca.pdf.core.PdfRectangle(10, 10, 210, 310));
                assertThat(document.page(2).rotation()).isEqualTo(270);
                assertThat(document.info().title()).isEqualTo("Tiêu đề — Thử nghiệm");
                assertThat(document.info().creationDate()).hasValueSatisfying(date ->
                        assertThat(date.toInstant().toString()).isEqualTo("2026-03-03T22:06:07Z"));
                assertThat(new String(document.decode(document.page(2).contentStreams().get(0)), StandardCharsets.ISO_8859_1))
                        .contains("(Page 2) Tj");
            }
            PdfBoxOracle.assertAgrees("pdfbox native", pdf);
        }
        try (PdfReadDocument document = PdfReader.open(compressed)) {
            assertThat(document.xref().entries().values())
                    .anyMatch(entry -> entry.type() == PdfXrefEntry.Type.COMPRESSED);
        }
    }

    @Test
    void pdfboxIncrementalSaveIsReadAsTwoRevisionsWithTheNewestTitle() throws Exception {
        byte[] original = pdfboxDocument(CompressParameters.NO_COMPRESSION);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PDDocument document = org.apache.pdfbox.Loader.loadPDF(new RandomAccessReadBuffer(original))) {
            document.getDocumentInformation().setTitle("Revised title");
            document.getDocumentInformation().getCOSObject().setNeedToBeUpdated(true);
            document.getDocumentCatalog().getCOSObject().setNeedToBeUpdated(true);
            document.saveIncremental(out);
        }
        byte[] updated = out.toByteArray();
        try (PdfReadDocument document = PdfReader.open(updated)) {
            assertThat(document.revisionCount()).isGreaterThanOrEqualTo(2);
            assertThat(document.info().title()).isEqualTo("Revised title");
            assertThat(document.pageCount()).isEqualTo(3);
        }
        PdfBoxOracle.assertAgrees("pdfbox incremental", updated);
    }
}
