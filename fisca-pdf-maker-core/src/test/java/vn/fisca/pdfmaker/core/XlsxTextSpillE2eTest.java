package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Unwrapped text that overflows its cell across a column page break is
 * printed on both pages, as Excel does: on the next column band's page it is
 * drawn at the same place in sheet coordinates, clipped to the empty cells it
 * runs into. Before, the part past the break was lost — the invoice numbers
 * of sheet {@code EPAY} in a real workbook printed as {@code C26TAB 00}.
 *
 * <p>{@code XLSX-SPILL-001} is synthetic (see
 * {@code XlsxSpillFixtureWorkbook}): left, general, right and centred text
 * around a manual break after column C, with and without filled cells in the
 * way.</p>
 */
class XlsxTextSpillE2eTest {

    private static final Path FIXTURE =
            Path.of("..", "fixtures", "corpus", "xlsx", "XLSX-SPILL-001");

    private static final double TOLERANCE_POINTS = 2.0;

    private static final List<String> TEXTS = List.of(
            "Alpha spills",
            "Bravo spills",
            "Charlie starts",
            "Delta is",
            "Echo is",
            "Foxtrot has",
            "Golf is");

    @Test
    void textPastAColumnBreakPrintsOnTheNextPageLikeExcel() throws Exception {
        byte[] ours = render(Files.readAllBytes(FIXTURE.resolve("input.xlsx")));
        byte[] office = Files.readAllBytes(FIXTURE.resolve("reference.pdf"));

        Map<String, Double> ourStarts = starts(ours);
        Map<String, Double> officeStarts = starts(office);

        assertThat(ourStarts.keySet()).as("pages each text is drawn on").isEqualTo(officeStarts.keySet());

        List<String> off = new ArrayList<>();
        officeStarts.forEach((key, x) -> {
            double ourX = ourStarts.get(key);

            if (Math.abs(ourX - x) > TOLERANCE_POINTS) {
                off.add(String.format(Locale.ROOT, "%s: %.2f vs %.2f", key, ourX, x));
            }
        });

        assertThat(off).as("texts further than %spt from Excel", TOLERANCE_POINTS).isEmpty();
        assertThat(TextCoverage.compare(ours, office).missingCharacters()).as("Excel characters missing").isZero();
        assertThat(TextCoverage.compare(office, ours).missingCharacters()).as("characters Excel does not have")
                .isZero();
    }

    private static byte[] render(byte[] workbook) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();

        return renderer.render(RenderRequest.builder(InputDocument.of(workbook, "input.xlsx")).build())
                .output();
    }

    /** Where each probe text starts, keyed by page and text, in content stream order. */
    private static Map<String, Double> starts(byte[] pdf) throws IOException {
        Map<String, Double> starts = new TreeMap<>();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    for (String probe : TEXTS) {
                        if (text.startsWith(probe)) {
                            starts.put("page " + getCurrentPageNo() + " " + probe,
                                    (double) positions.get(0).getXDirAdj());
                        }
                    }
                }
            };
            stripper.getText(document);
        }

        return starts;
    }
}
