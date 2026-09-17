package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Placeholder boxes — what workflow-module places signatures on — must land
 * on the same page and within {@link #TOLERANCE_POINTS} of Office's own PDF.
 *
 * <p>Fixtures {@code fixtures/corpus/docx/DOCX-TPL-*} and
 * {@code fixtures/corpus/xlsx/XLSX-TPL-*} are anonymized real templates
 * ({@code tools/OoxmlAnonymizer}) with {@code reference.pdf} exported by Word
 * or Excel from the same anonymized file. Rendering uses the packaged
 * fonts only, as on a server without Microsoft fonts or internet.</p>
 */
class PlaceholderGeometryE2eTest {

    static final double TOLERANCE_POINTS = 2.0;

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /**
     * Placeholders known to miss the tolerance. The test fails when the set changes either way, so a
     * layout fix must remove its entries and a regression cannot hide among them.
     */
    private static final Map<String, Set<String>> KNOWN_OFFSETS = Map.of(
            // Page 2: a REF field showing a whole bookmarked cell is laid out ~3pt shorter than Word's row.
            // Page 3: one line of the long contract breaks differently, pushing the signature block ~21pt.
            "DOCX-TPL-005", Set.of(
                    "ten_khach_hang#0", "mst#2", "dia_chi#1", "ten_ca_nhan#0", "cccd_ca_nhan#0", "dia_chi#2",
                    "chuc_vu#1", "nguoi_dai_dien_phap_luat#1"),
            // fitToPage: Excel prints this quote at ~79%, we print ~86%, so offsets grow down the page (10-47pt).
            "XLSX-TPL-001", Set.of(
                    "ten_khach_hang#0", "ngay#0", "thang#0", "nam#0", "nguoi_dai_dien_phap_luat#0"));

    private static DocumentRenderer renderer;

    @BeforeAll
    static void createRenderer() throws Exception {
        renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(java.util.List.of())
                .build();
    }

    static Stream<Path> templates() throws IOException {
        try (Stream<Path> docx = Files.list(CORPUS.resolve("docx"));
             Stream<Path> xlsx = Files.list(CORPUS.resolve("xlsx"))) {
            return Stream.concat(docx, xlsx)
                    .filter(path -> path.getFileName().toString().matches("(DOCX|XLSX)-TPL-.*"))
                    .sorted()
                    .toList()
                    .stream();
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("templates")
    void placeholdersMatchOfficePageAndPosition(Path fixture) throws Exception {
        String input = fixture.getFileName().toString().startsWith("XLSX") ? "input.xlsx" : "input.docx";
        byte[] rendered = renderer.render(RenderRequest.builder(InputDocument.of(
                Files.readAllBytes(fixture.resolve(input)), input)).build()).output();
        OfficeReferenceComparison comparison = OfficeReferenceComparison.compare(
                rendered, Files.readAllBytes(fixture.resolve("reference.pdf")));
        String report = OfficeReferenceComparison.header(TOLERANCE_POINTS) + "\n"
                + comparison.summary(fixture.getFileName().toString(), TOLERANCE_POINTS)
                + "\n" + comparison.placeholders();

        assertThat(comparison.placeholders()).as(report).isNotEmpty();
        assertThat(comparison.pages()).as(report).isEqualTo(comparison.referencePages());
        assertThat(comparison.missing()).as(report).isEmpty();
        assertThat(comparison.unexpected()).as(report).isEmpty();
        assertThat(comparison.placeholdersOnWrongPage()).as(report).isZero();
        assertThat(comparison.placeholders().stream()
                .filter(delta -> delta.distance() > TOLERANCE_POINTS)
                .map(OfficeReferenceComparison.Delta::key))
                .as(report)
                .containsExactlyInAnyOrderElementsOf(
                        KNOWN_OFFSETS.getOrDefault(fixture.getFileName().toString(), Set.of()));
    }
}
