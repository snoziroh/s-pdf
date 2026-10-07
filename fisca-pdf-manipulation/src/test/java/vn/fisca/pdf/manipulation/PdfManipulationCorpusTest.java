package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.reader.PdfPageView;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Real inputs from every writer (Fisca, the optional PDFBox backend, the frozen baselines, modern PDFBox files with
 * object/xref streams, hand-built hybrid and incrementally updated files) put through every operation and compared
 * page-for-page with PDFBox: text, boxes, rotation, annotations and a 96 DPI bitmap with zero differing pixels.
 */
class PdfManipulationCorpusTest {

    private static Map<String, byte[]> inputs;

    static synchronized Map<String, byte[]> inputs() throws Exception {
        if (inputs != null) {
            return inputs;
        }
        Map<String, byte[]> map = new LinkedHashMap<>();
        map.put("fisca docx", Fixtures.office(PdfBackendType.FISCA, "docx/DOCX-BASE-001/input.docx", "a.docx"));
        map.put("fisca docx template", Fixtures.office(PdfBackendType.FISCA, "docx/DOCX-TPL-001/input.docx", "b.docx"));
        map.put("fisca xlsx", Fixtures.office(PdfBackendType.FISCA, "xlsx/XLSX-BASE-001/input.xlsx", "a.xlsx"));
        map.put("fisca xlsx template", Fixtures.office(PdfBackendType.FISCA, "xlsx/XLSX-TPL-001/input.xlsx", "b.xlsx"));
        map.put("fisca pptx", Fixtures.office(PdfBackendType.FISCA, "pptx/PPTX-BASE-001/input.pptx", "a.pptx"));
        map.put("pdfbox-backend docx", Fixtures.office(PdfBackendType.PDFBOX, "docx/DOCX-BASE-001/input.docx", "a.docx"));
        map.put("pdfbox-backend xlsx", Fixtures.office(PdfBackendType.PDFBOX, "xlsx/XLSX-BASE-001/input.xlsx", "a.xlsx"));
        map.put("pdfbox-backend pptx", Fixtures.office(PdfBackendType.PDFBOX, "pptx/PPTX-BASE-001/input.pptx", "a.pptx"));
        map.put("frozen docx composite", Fixtures.frozen("docx/composite.pdf"));
        map.put("frozen xlsx multipage", Fixtures.frozen("xlsx/xlsx-multipage.pdf"));
        map.put("frozen xlsx images", Fixtures.frozen("xlsx/xlsx-images.pdf"));
        map.put("frozen pptx multislide", Fixtures.frozen("pptx/pptx-multislide.pdf"));
        map.put("frozen pptx images", Fixtures.frozen("pptx/pptx-images.pdf"));
        map.put("pdfbox features (object streams)", Fixtures.pdfboxFeatures(true));
        map.put("pdfbox features (classic)", Fixtures.pdfboxFeatures(false));
        map.put("hand-built classic", classicLines());
        map.put("hand-built xref stream + object stream", xrefStream());
        map.put("hand-built hybrid", hybrid());
        map.put("hand-built incremental", incremental());
        inputs = map;
        return map;
    }

    static byte[] classicLines() {
        return TestPdf.pages(5).classic("/Root 1 0 R");
    }

    static byte[] xrefStream() {
        return TestPdf.pages(5).xrefStream(1, true, 3, 5, 7);
    }

    static byte[] hybrid() {
        TestPdf pdf = TestPdf.pages(5);
        return pdf.hybrid(1, pdf.maxObject() + 1, pdf.maxObject() + 2, 3, 5);
    }

    /** Page 1's content is replaced and a new page content added in a second revision. */
    static byte[] incremental() {
        byte[] base = TestPdf.pages(5).classic("/Root 1 0 R");
        String newContent = "0 0 m 150 250 l S";
        return TestPdf.incrementalUpdate(base, Map.of(
                4, "<< /Length " + newContent.length() + " >>\nstream\n" + newContent + "\nendstream"), 1, "");
    }

    static Stream<String> names() throws Exception {
        return inputs().keySet().stream();
    }

    private static int pageCount(byte[] pdf) {
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            return document.pageCount();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("names")
    void extractingEveryPageReproducesTheDocument(String name) throws Exception {
        byte[] source = inputs().get(name);
        int count = pageCount(source);
        try (PdfReadDocument document = PdfReader.open(source)) {
            List<Integer> all = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                all.add(i);
            }
            byte[] out = Pdfs.run(o -> PdfManipulation.extract(document, all, o));
            Oracle.assertParity(name, List.of(source), Oracle.all(0, count), out);
            assertSelfConsistent(out, count);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("names")
    void reorderingAndDuplicatingKeepEachPageVisuallyIdentical(String name) throws Exception {
        byte[] source = inputs().get(name);
        int count = pageCount(source);
        try (PdfReadDocument document = PdfReader.open(source)) {
            List<Integer> reversed = new ArrayList<>();
            int[] expected = new int[count];
            for (int i = 0; i < count; i++) {
                reversed.add(count - 1 - i);
                expected[i] = count - 1 - i;
            }
            byte[] out = Pdfs.run(o -> PdfManipulation.reorder(document, reversed, o));
            Oracle.assertParity(name + " reversed", List.of(source), Oracle.of(0, expected), out);

            byte[] duplicated = Pdfs.run(o -> PdfManipulation.duplicate(document, 0, 1, o));
            int[] withCopy = new int[count + 1];
            withCopy[0] = 0;
            for (int i = 0; i < count; i++) {
                withCopy[i + 1] = i;
            }
            Oracle.assertParity(name + " duplicated", List.of(source), Oracle.of(0, withCopy), duplicated);

            if (count > 2) {
                byte[] subset = Pdfs.run(o -> PdfManipulation.extract(document, List.of(count - 1, 1, count - 1), o));
                Oracle.assertParity(name + " subset", List.of(source), Oracle.of(0, count - 1, 1, count - 1), subset);
                byte[] deleted = Pdfs.run(o -> PdfManipulation.delete(document, List.of(0, count - 1), o));
                int[] kept = new int[count - 2];
                for (int i = 0; i < kept.length; i++) {
                    kept[i] = i + 1;
                }
                Oracle.assertParity(name + " deleted", List.of(source), Oracle.of(0, kept), deleted);
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("names")
    void splitEveryPageThenMergeBackIsTheSameDocument(String name) throws Exception {
        byte[] source = inputs().get(name);
        int count = pageCount(source);
        List<byte[]> parts = new ArrayList<>();
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfManipulation.splitEvery(document, 1, (part, range) -> new ByteArrayOutputStream() {
                @Override
                public void close() throws IOException {
                    super.close();
                    parts.add(toByteArray());
                }
            });
        }
        assertThat(parts).hasSize(count);
        List<PdfReadDocument> opened = new ArrayList<>();
        try {
            for (byte[] part : parts) {
                assertThat(pageCount(part)).isEqualTo(1);
                opened.add(PdfReader.open(part));
            }
            byte[] merged = Pdfs.run(o -> PdfManipulation.merge(opened, o));
            Oracle.assertParity(name + " split->merge", List.of(source), Oracle.all(0, count), merged);
            assertSelfConsistent(merged, count);
        } finally {
            opened.forEach(PdfReadDocument::close);
        }
    }

    /** Fisca re-reads its own output: counts, geometry and content streams are present. */
    private static void assertSelfConsistent(byte[] out, int count) {
        try (PdfReadDocument result = PdfReader.open(out)) {
            assertThat(result.pageCount()).isEqualTo(count);
            assertThat(result.revisionCount()).as("a clean single-revision rewrite").isEqualTo(1);
            for (PdfPageView page : result.pages()) {
                assertThat(page.mediaBox().width()).isPositive();
                assertThat(page.dictionary().get("Parent")).isEqualTo(result.catalog().dictionary().get("Pages"));
                result.resolve(page.dictionary().get("Contents"));
            }
        }
    }

    @Test
    void mergingTheOfficeFormatsKeepsAllDocxPagesThenXlsxThenPptx() throws Exception {
        for (boolean fisca : new boolean[]{true, false}) {
            String prefix = fisca ? "fisca " : "pdfbox-backend ";
            byte[] docx = inputs().get(prefix + "docx");
            byte[] xlsx = inputs().get(prefix + "xlsx");
            byte[] pptx = inputs().get(prefix + "pptx");
            try (PdfReadDocument a = PdfReader.open(docx); PdfReadDocument b = PdfReader.open(xlsx);
                 PdfReadDocument c = PdfReader.open(pptx)) {
                byte[] merged = Pdfs.run(o -> PdfManipulation.merge(List.of(a, b, c), o));
                List<Oracle.Expect> expected = new ArrayList<>(Oracle.all(0, a.pageCount()));
                expected.addAll(Oracle.all(1, b.pageCount()));
                expected.addAll(Oracle.all(2, c.pageCount()));
                Oracle.assertParity(prefix + "docx+xlsx+pptx", List.of(docx, xlsx, pptx), expected, merged);
            }
        }
    }

    @Test
    void mergingFrozenBaselinesFromDifferentWritersAndEras() throws Exception {
        List<String> names = List.of("frozen docx composite", "frozen xlsx multipage", "frozen pptx multislide",
                "pdfbox features (object streams)", "hand-built xref stream + object stream", "hand-built hybrid",
                "hand-built incremental", "fisca pptx");
        List<byte[]> pdfs = new ArrayList<>();
        List<PdfReadDocument> documents = new ArrayList<>();
        List<Oracle.Expect> expected = new ArrayList<>();
        try {
            for (int i = 0; i < names.size(); i++) {
                byte[] pdf = inputs().get(names.get(i));
                pdfs.add(pdf);
                PdfReadDocument document = PdfReader.open(pdf);
                documents.add(document);
                expected.addAll(Oracle.all(i, document.pageCount()));
            }
            byte[] merged = Pdfs.run(o -> PdfManipulation.merge(documents, o));
            Oracle.assertParity("mixed merge", pdfs, expected, merged);
        } finally {
            documents.forEach(PdfReadDocument::close);
        }
    }

    @Test
    void theIncrementalInputOutputReflectsTheLatestRevisionOnly() throws Exception {
        byte[] source = incremental();
        try (PdfReadDocument document = PdfReader.open(source)) {
            assertThat(document.revisionCount()).isEqualTo(2);
            byte[] out = Pdfs.run(o -> PdfManipulation.merge(List.of(document), o));
            assertThat(Pdfs.contents(out).get(0)).isEqualTo("0 0 m 150 250 l S");
            assertThat(new String(out, java.nio.charset.StandardCharsets.ISO_8859_1)).doesNotContain("0 0 m 10 20 l S");
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.revisionCount()).isEqualTo(1);
            }
        }
    }

    @Test
    void annotationsTransparencyAndImagesArePresentInTheFeatureFixtureOutput() throws Exception {
        byte[] source = inputs().get("pdfbox features (object streams)");
        try (PdfReadDocument document = PdfReader.open(source)) {
            byte[] out = Pdfs.run(o -> PdfManipulation.extract(document, List.of(2, 1), o));
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Link"))).isEqualTo(2);
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Image"))).isEqualTo(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "ExtGState"))).isEqualTo(1);
                assertThat(result.page(0).dictionary().get("Group")).isNotNull();
            }
            Oracle.assertParity("features 3,2", List.of(source), Oracle.of(0, 2, 1), out);
            // the GoTo link to page 1 was not extracted: no destination may point at a missing page
            try (org.apache.pdfbox.pdmodel.PDDocument oracle = org.apache.pdfbox.Loader.loadPDF(out)) {
                assertThat(Oracle.annotations(oracle.getPage(0))).hasSize(2);
            }
        }
    }
}
