package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Every one of these must fail as a {@link PdfReadException}: never a raw JDK exception, never a hang. */
class PdfReaderMalformedTest {

    private static String good() {
        return new String(TestPdf.pages(2).obj(20, "<< /Title (T) >>").classic("/Root 1 0 R /Info 20 0 R"),
                StandardCharsets.ISO_8859_1);
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static byte[] replaceOffsetOf(String text, int objectNumber, String newOffset) {
        int table = text.lastIndexOf("\nxref\n");
        // entries are 20 bytes each; subsections: "0 1" head, then runs. Find the line for the object by its position.
        String[] lines = text.substring(table + 1).split("\n");
        StringBuilder rebuilt = new StringBuilder(text.substring(0, table + 1));
        int number = -1;
        int remaining = 0;
        for (String line : lines) {
            if (remaining == 0 && line.matches("\\d+ \\d+")) {
                String[] parts = line.split(" ");
                number = Integer.parseInt(parts[0]);
                remaining = Integer.parseInt(parts[1]);
            } else if (remaining > 0) {
                if (number == objectNumber) {
                    line = newOffset + line.substring(10);
                }
                number++;
                remaining--;
            }
            rebuilt.append(line).append('\n');
        }
        String result = rebuilt.toString();
        return bytes(result.substring(0, result.length() - 1));
    }

    static Map<String, byte[]> cases() {
        Map<String, byte[]> cases = new LinkedHashMap<>();
        String good = good();
        cases.put("empty file", new byte[0]);
        cases.put("tiny file", bytes("%PDF"));
        cases.put("bad header magic", bytes(good.replace("%PDF-1.7", "%PDX-1.7")));
        cases.put("bad header version", bytes(good.replace("%PDF-1.7", "%PDF-1.x")));
        cases.put("truncated header", bytes("%PDF-1"));
        cases.put("not a pdf at all", bytes("hello world, this is not a PDF file at all, but it is long enough"));
        cases.put("missing startxref", bytes(good.replace("startxref", "startxrex")));
        cases.put("startxref without number", bytes(good.substring(0, good.lastIndexOf("startxref") + 10) + "abc\n%%EOF"));
        cases.put("startxref outside file", bytes(good.substring(0, good.lastIndexOf("startxref")) + "startxref\n99999999\n%%EOF\n"));
        cases.put("startxref points at junk", bytes(good.substring(0, good.lastIndexOf("startxref")) + "startxref\n20\n%%EOF\n"));
        cases.put("truncated xref", bytes(good.substring(0, good.lastIndexOf("\nxref\n") + 40)));
        cases.put("xref offset beyond file", replaceOffsetOf(good, 3, "9999999999"));
        cases.put("xref offset to wrong object", swapOffsets(good));
        cases.put("xref generation mismatch", bytes(good.replaceFirst("(\\d{10}) 00000 n", "$1 00001 n")));
        cases.put("xref entry garbage", bytes(good.replaceFirst("\\d{10} 00000 n", "abcdefghij 00000 n")));
        cases.put("xref subsection count huge", bytes(good.replace("\n0 1\n", "\n0 99999999999\n")));
        cases.put("xref subsection overflow", bytes(good.replace("\n0 1\n", "\n9223372036854775807 9223372036854775807\n")));
        cases.put("missing trailer keyword", bytes(good.replace("trailer", "trailex")));
        cases.put("trailer without Root", bytes(good.replace("/Root 1 0 R", "")));
        cases.put("trailer without Size", bytes(good.replaceFirst("/Size \\d+", "")));
        cases.put("trailer Root not a reference", bytes(good.replace("/Root 1 0 R", "/Root 1")));
        cases.put("Prev loops to itself", bytes(selfPrev(good)));
        cases.put("Prev beyond file", bytes(good.replace("/Root 1 0 R /Info", "/Root 1 0 R /Prev 99999999 /Info")));
        cases.put("Prev negative", bytes(good.replace("/Root 1 0 R /Info", "/Root 1 0 R /Prev -5 /Info")));
        cases.put("Prev to garbage", bytes(good.replace("/Root 1 0 R /Info", "/Root 1 0 R /Prev 30 /Info")));
        cases.put("XRefStm to garbage", bytes(good.replace("/Root 1 0 R /Info", "/Root 1 0 R /XRefStm 30 /Info")));
        cases.put("Root not a dictionary", bytes(good.replace("<< /Type /Catalog /Pages 2 0 R >>", "[1 2 3]")));
        cases.put("Root is not a catalog", bytes(good.replace("/Type /Catalog", "/Type /Pages")));
        cases.put("catalog without Pages", bytes(good.replace("/Pages 2 0 R", "")));
        cases.put("Pages points to nothing", bytes(good.replace("/Pages 2 0 R", "/Pages 77 0 R")));
        cases.put("Pages tree cycle (self)", bytes(good.replace("/Kids [3 0 R 5 0 R ]", "/Kids [2 0 R]")));
        cases.put("Pages tree cycle (via child)", bytes(good.replace("/Parent 2 0 R /Contents 4 0 R",
                "/Kids [2 0 R] /Type /Pages /Parent 2 0 R /Contents 4 0 R").replace("/Type /Page /Kids", "/Kids")));
        cases.put("Pages duplicate node", bytes(good.replace("/Kids [3 0 R 5 0 R ]", "/Kids [3 0 R 3 0 R]")));
        cases.put("Kids invalid reference", bytes(good.replace("/Kids [3 0 R 5 0 R ]", "/Kids [3 0 R 88 0 R]")));
        cases.put("Kids not an array", bytes(good.replace("/Kids [3 0 R 5 0 R ]", "/Kids 5")));
        cases.put("page with bad MediaBox", bytes(good.replace("/MediaBox [0 0 200 300]", "/MediaBox [0 0 200]")));
        cases.put("page with non numeric MediaBox", bytes(good.replace("/MediaBox [0 0 200 300]", "/MediaBox [0 0 /A 300]")));
        cases.put("page with bad Rotate", bytes(good.replace("/Rotate 90", "/Rotate 45")));
        cases.put("page Contents is a number", bytes(good.replaceFirst("/Contents 4 0 R", "/Contents 7")));
        cases.put("page Contents array of non-streams", bytes(good.replaceFirst("/Contents 4 0 R", "/Contents [1 0 R]")));
        cases.put("unterminated string in object", bytes(good.replace("/Title (T)", "/Title (T")));
        cases.put("unterminated dictionary", bytes(good.replace("/Parent 2 0 R /Contents 4 0 R >>", "/Parent 2 0 R /Contents 4 0 R")));
        cases.put("object missing endobj", bytes(good.replaceFirst("endobj", "endob")));
        cases.put("dictionary key not a name", bytes(good.replace("/Type /Catalog", "1 /Catalog")));
        cases.put("stream length too short", bytes(good.replaceFirst("/Length (\\d+)", "/Length 3")));
        cases.put("stream length beyond EOF", bytes(good.replaceFirst("/Length (\\d+)", "/Length 90000000")));
        cases.put("stream length negative", bytes(good.replaceFirst("/Length (\\d+)", "/Length -4")));
        cases.put("stream length indirect to nothing", bytes(good.replaceFirst("/Length (\\d+)", "/Length 77 0 R")));
        cases.put("deeply nested arrays", bytes(good.replace("/Title (T)", "/Title " + "[".repeat(20_000))));
        cases.put("deeply nested dictionaries", bytes(good.replace("/Title (T)", "/Title " + "<< /A ".repeat(20_000))));
        cases.put("deep page tree", deepPageTree(150));
        cases.put("object stream bad First", withBadObjectStream("/First ", "/First 9"));
        cases.put("object stream bad N", withBadObjectStream("/N 4", "/N 40"));
        cases.put("object stream wrong Type", withBadObjectStream("/Type /ObjStm", "/Type /ObjStx"));
        cases.put("xref stream bad W", withBadXrefStream("/W [1 4 2]", "/W [1 4]"));
        cases.put("xref stream huge W", withBadXrefStream("/W [1 4 2]", "/W [1 40 2]"));
        cases.put("xref stream Index too big", withBadXrefStream("/Size ", "/Index [0 9999999] /Size "));
        cases.put("xref stream wrong Type", withBadXrefStream("/Type /XRef", "/Type /XRex"));
        cases.put("xref stream missing Size", withBadXrefStream("/Size ", "/Sizz "));
        return cases;
    }

    static java.util.stream.Stream<org.junit.jupiter.params.provider.Arguments> caseStream() {
        return cases().entrySet().stream().map(e -> org.junit.jupiter.params.provider.Arguments.of(e.getKey(), e.getValue()));
    }

    private static byte[] swapOffsets(String good) {
        // exchange the offsets of objects 1 and 2 so the object headers disagree with the xref
        String table = good.substring(good.lastIndexOf("\nxref\n"));
        String[] lines = table.split("\n");
        int firstEntry = -1;
        for (int i = 0; i < lines.length; i++) {
            if (lines[i].matches("\\d{10} 00000 n ?")) {
                firstEntry = i;
                break;
            }
        }
        String one = lines[firstEntry];
        String two = lines[firstEntry + 1];
        lines[firstEntry] = two.substring(0, 10) + one.substring(10);
        lines[firstEntry + 1] = one.substring(0, 10) + two.substring(10);
        return bytes(good.substring(0, good.lastIndexOf("\nxref\n")) + String.join("\n", lines));
    }

    private static String selfPrev(String good) {
        int at = good.lastIndexOf("startxref");
        String offset = good.substring(at + 10, good.indexOf('\n', at + 10));
        return good.replace("/Root 1 0 R /Info", "/Root 1 0 R /Prev " + offset + " /Info");
    }

    private static byte[] deepPageTree(int depth) {
        TestPdf pdf = TestPdf.create().obj(1, "<< /Type /Catalog /Pages 10 0 R >>");
        for (int i = 0; i < depth; i++) {
            int node = 10 + i;
            pdf.obj(node, i == depth - 1 ? "<< /Type /Pages /Kids [] /Count 0 >>"
                    : "<< /Type /Pages /Kids [" + (node + 1) + " 0 R] /Count 1 >>");
        }
        return pdf.classic("/Root 1 0 R");
    }

    private static byte[] withBadObjectStream(String from, String to) {
        String text = new String(TestPdf.pages(2).xrefStream(1, false, 1, 2, 3, 5), StandardCharsets.ISO_8859_1);
        assertThat(text).contains(from);
        return bytes(text.replaceFirst(java.util.regex.Pattern.quote(from), to));
    }

    private static byte[] withBadXrefStream(String from, String to) {
        String text = new String(TestPdf.pages(2).xrefStream(1, false, 1, 2, 3, 5), StandardCharsets.ISO_8859_1);
        int xrefObject = text.lastIndexOf("/Type /XRef");
        int start = text.lastIndexOf("obj\n", xrefObject);
        String head = text.substring(0, start);
        String tail = text.substring(start);
        assertThat(tail).contains(from);
        return bytes(head + tail.replaceFirst(java.util.regex.Pattern.quote(from), to));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("caseStream")
    void failsAsControlledReadException(String name, byte[] input) {
        assertThatThrownBy(() -> ReadExercise.everything(input, ReadExercise.tightLimits()))
                .as(name)
                .isInstanceOf(PdfReadException.class);
    }

    @Test
    void theUnmodifiedBaseDocumentIsFineSoTheCasesAboveAreRealMutations() {
        ReadExercise.everything(bytes(good()), ReadExercise.tightLimits());
        ReadExercise.everything(TestPdf.pages(2).xrefStream(1, false, 1, 2, 3, 5), ReadExercise.tightLimits());
    }

    @Test
    void aFreeEntryNumberedOneTooHighIsAcceptedAsPillowWritesIt() {
        // Pillow's PDF writer heads the free list with "0000000000 65536 f"; other readers accept it, so must we.
        String pillow = good().replaceFirst("0000000000 65535 f", "0000000000 65536 f");
        assertThat(pillow).contains("65536 f");
        ReadExercise.everything(bytes(pillow), ReadExercise.tightLimits());
        try (PdfReadDocument document = PdfReader.open(bytes(pillow))) {
            assertThat(document.pageCount()).isEqualTo(2);
        }
        String inUse = good().replaceFirst("(\\d{10}) 00000 n", "$1 65536 n");
        assertThatThrownBy(() -> ReadExercise.everything(bytes(inUse), ReadExercise.tightLimits()))
                .isInstanceOf(PdfReadException.class);
    }

    @Test
    void hugeArrayIsStoppedByTheArrayLimit() {
        String big = "[" + "1 ".repeat(5_000) + "]";
        byte[] bytes = TestPdf.pages(1).obj(30, big).classic("/Root 1 0 R");
        PdfReadLimits tight = ReadExercise.tightLimits().toBuilder().maxArrayEntries(1_000).build();
        try (PdfReadDocument document = PdfReader.open(bytes, tight)) {
            assertThatThrownBy(() -> document.resolve(new vn.fisca.pdf.core.PdfIndirectReference(30, 0)))
                    .isInstanceOf(PdfReadLimitExceededException.class);
        }
    }

    @Test
    void tooManyPagesAndTooManyXrefSectionsAreLimitErrors() {
        byte[] pages = TestPdf.pages(10).classic("/Root 1 0 R");
        PdfReadLimits few = ReadExercise.tightLimits().toBuilder().maxPages(5).build();
        try (PdfReadDocument document = PdfReader.open(pages, few)) {
            assertThatThrownBy(document::pageCount).isInstanceOf(PdfReadLimitExceededException.class);
        }
        byte[] base = TestPdf.pages(1).classic("/Root 1 0 R");
        byte[] updated = base;
        for (int i = 0; i < 4; i++) {
            updated = TestPdf.incrementalUpdate(updated, Map.of(7, "<< /N " + i + " >>"), 1, "");
        }
        PdfReadLimits sections = ReadExercise.tightLimits().toBuilder().maxXrefSections(3).build();
        byte[] finalBytes = updated;
        assertThatThrownBy(() -> PdfReader.open(finalBytes, sections)).isInstanceOf(PdfReadLimitExceededException.class);
        try (PdfReadDocument document = PdfReader.open(finalBytes)) {
            assertThat(document.revisionCount()).isEqualTo(5);
        }
    }

    @Test
    void objectNumberLimitAppliesToReferencesAndXref() {
        byte[] bytes = TestPdf.pages(1).classic("/Root 1 0 R");
        PdfReadLimits tiny = ReadExercise.tightLimits().toBuilder().maxObjects(3).build();
        assertThatThrownBy(() -> ReadExercise.everything(bytes, tiny)).isInstanceOf(PdfReadException.class);
    }
}
