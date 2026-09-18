package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The cell grid of {@code XLSX-TPL-002} must land where Excel's own PDF puts
 * it: the fixture holds a sheet Excel scales down to fit one page wide and a
 * sheet of 25 rows at 100%, so a wrong column width, row height or fit scale
 * shows up as drift across the page rather than as a single wrong line.
 *
 * <p>Placeholder positions are checked by {@link PlaceholderGeometryE2eTest};
 * this test is what says <em>why</em> they moved.</p>
 */
class XlsxPrintGeometryE2eTest {

    private static final Path FIXTURE =
            Path.of("..", "fixtures", "corpus", "xlsx", "XLSX-TPL-002");

    /**
     * Same tolerance as the placeholder test. Excel rounds every column and
     * row onto the device grid after scaling while we scale the whole page,
     * and it draws an outer border half a point lower than our stroke, so
     * lines are expected to sit up to about a point and a half apart.
     */
    private static final double TOLERANCE_POINTS = 2.0;

    @Test
    void cellGridMatchesExcel() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();

        byte[] rendered = renderer.render(RenderRequest.builder(InputDocument.of(
                Files.readAllBytes(FIXTURE.resolve("input.xlsx")), "input.xlsx")).build()).output();

        List<PdfGridLines.Page> ours = PdfGridLines.read(rendered).pages();
        List<PdfGridLines.Page> office = PdfGridLines.read(
                Files.readAllBytes(FIXTURE.resolve("reference.pdf"))).pages();

        assertThat(ours).hasSameSizeAs(office);

        for (int index = 0; index < ours.size(); index++) {
            int page = index + 1;
            compare("page " + page + " column", ours.get(index).verticals(),
                    office.get(index).verticals());
            compare("page " + page + " row", ours.get(index).horizontals(),
                    office.get(index).horizontals());
        }
    }

    private void compare(String what, List<Double> ours, List<Double> office) {
        assertThat(ours)
                .as(what + " count (ours " + format(ours) + ", Office " + format(office) + ")")
                .hasSameSizeAs(office);

        List<String> off = new ArrayList<>();

        for (int index = 0; index < ours.size(); index++) {
            double delta = ours.get(index) - office.get(index);

            if (Math.abs(delta) > TOLERANCE_POINTS) {
                off.add(String.format(java.util.Locale.ROOT, "%d: %.2f vs %.2f (%+.2f)",
                        index, ours.get(index), office.get(index), delta));
            }
        }

        assertThat(off).as(what + " lines further than " + TOLERANCE_POINTS + "pt from Office").isEmpty();
    }

    private String format(List<Double> positions) {
        return positions.stream()
                .map(position -> String.format(java.util.Locale.ROOT, "%.2f", position))
                .toList()
                .toString();
    }
}
