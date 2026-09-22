package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Excel prints the whole page grid of a sheet up to its last page with
 * content, blank pages included, and drops only the blank pages after it. A
 * blank page in the middle moves every later page — and any placeholder on
 * it — one page on. The total row of sheet {@code EPAY} in a real workbook
 * made Excel print a blank page for the column band it has no cell in.
 *
 * <p>{@code XLSX-PAGEGRID-001} is synthetic (see
 * {@code XlsxPageGridFixtureWorkbook}).</p>
 */
class XlsxPageGridE2eTest {

    private static final Path FIXTURE =
            Path.of("..", "fixtures", "corpus", "xlsx", "XLSX-PAGEGRID-001");

    @Test
    void blankPagesPrintUntilTheLastPageWithContent() throws Exception {
        List<List<String>> ours = pageWords(render(Files.readAllBytes(FIXTURE.resolve("input.xlsx"))));
        List<List<String>> office = pageWords(Files.readAllBytes(FIXTURE.resolve("reference.pdf")));

        assertThat(ours).as("words of each page").isEqualTo(office);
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

    private static List<List<String>> pageWords(byte[] pdf) throws IOException {
        List<List<String>> pages = new ArrayList<>();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);

            for (int page = 1; page <= document.getNumberOfPages(); page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                pages.add(Arrays.stream(stripper.getText(document).split("\\s+"))
                        .filter(word -> !word.isEmpty())
                        .toList());
            }
        }

        return pages;
    }
}
