package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class XlsxBaselineE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersVisibleSheetsInOrderWithPrintSetup() throws Exception {
        RenderResult result = renderBaseline();

        assertThat(result.outputFormat()).isEqualTo(OutputFormat.PDF);
        assertThat(result.metadata().inputFormat())
                .isEqualTo(DocumentFormat.XLSX);
        assertThat(result.metadata().pageCount()).isEqualTo(3);
        assertThat(result.warnings()).isEmpty();
        assertThat(result.output()).startsWith("%PDF-".getBytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);

            for (int page = 0; page < 2; page++) {
                assertThat(pdf.getPage(page).getMediaBox().getWidth())
                        .isCloseTo(595.28f, within(0.01f));
                assertThat(pdf.getPage(page).getMediaBox().getHeight())
                        .isCloseTo(841.89f, within(0.01f));
            }

            assertThat(pdf.getPage(2).getMediaBox().getWidth())
                    .isCloseTo(841.89f, within(0.01f));
            assertThat(pdf.getPage(2).getMediaBox().getHeight())
                    .isCloseTo(595.28f, within(0.01f));

            String dataPageOne = pageText(pdf, 1);
            assertThat(dataPageOne).contains(
                    "Bảng dữ liệu cơ sở",
                    "Mã", "Tên", "Ngày", "Số lượng", "Đúng/Sai", "Lỗi",
                    "0001", "Mẫu thử một", "2026-01-15", "1,234.50",
                    "TRUE", "#N/A",
                    "0002",
                    "Mẫu thử hai với nội dung dài để kiểm tra xuống dòng "
                            + "trong ô",
                    "2026-02-28", "-0.50", "FALSE",
                    "0003", "Mẫu thử ba", "2026-12-31", "0.00"
            );
            assertThat(dataPageOne).doesNotContain("0004", "Mẫu thử bốn");
            assertThat(occurrences(dataPageOne, "Bảng dữ liệu cơ sở"))
                    .isEqualTo(1);

            String dataPageTwo = pageText(pdf, 2);
            assertThat(dataPageTwo).contains(
                    "Bảng dữ liệu cơ sở",
                    "Mã", "Số lượng",
                    "0004", "Mẫu thử bốn", "2027-03-01", "9,876,543.21",
                    "0005", "Mẫu thử năm", "2027-06-30", "0.05"
            );
            assertThat(dataPageTwo).doesNotContain("0001", "0003");
            assertThat(dataPageTwo.indexOf("Mã"))
                    .isLessThan(dataPageTwo.indexOf("0004"));
            assertThat(occurrences(dataPageTwo, "Bảng dữ liệu cơ sở"))
                    .isEqualTo(1);

            String referencePage = pageText(pdf, 3);

            for (int column = 1; column <= 10; column++) {
                String suffix = String.format("%02d", column);
                assertThat(referencePage).contains(
                        "Cot" + suffix,
                        "R2C" + suffix,
                        "R3C" + suffix,
                        "R4C" + suffix
                );
            }

            assertThat(allText(pdf)).doesNotContain(
                    "Trang tính ẩn không được in."
            );
        }
    }

    @Test
    void manualBreakStartsSecondPageAtRowTwelveBelowRepeatedHeader()
            throws Exception {
        RenderResult result = renderBaseline();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf, 2);
            float headerBaseline = firstBaseline(glyphs, "M");
            float firstDataBaseline = firstBaseline(glyphs, "0");

            // Row 12 directly follows the repeated 18 pt header row 2.
            assertThat(firstDataBaseline - headerBaseline)
                    .isBetween(15.0f, 25.0f);
        }
    }

    @Test
    void fitsReferenceSheetOnOneLandscapePageInsideMargins()
            throws Exception {
        RenderResult result = renderBaseline();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = glyphs(pdf, 3);
            float pageWidth = pdf.getPage(2).getMediaBox().getWidth();

            assertThat(glyphs).isNotEmpty();
            assertThat(glyphs).allSatisfy(glyph -> {
                assertThat(glyph.getX()).isGreaterThanOrEqualTo(50.0f);
                assertThat(glyph.getX() + glyph.getWidth())
                        .isLessThanOrEqualTo(pageWidth - 50.0f);
            });

            // Fit-to-page shrinks the 11 pt cell font on the page.
            float largestFont = glyphs.stream()
                    .map(TextPosition::getXScale)
                    .max(Float::compare)
                    .orElseThrow();
            assertThat(largestFont).isLessThan(10.0f);
        }
    }

    @Test
    void producesStableStructureForSameInput() throws Exception {
        RenderResult first = renderBaseline();
        RenderResult second = renderBaseline();

        assertThat(second.metadata().pageCount())
                .isEqualTo(first.metadata().pageCount());

        try (PDDocument firstPdf = Loader.loadPDF(first.output());
             PDDocument secondPdf = Loader.loadPDF(second.output())) {
            assertThat(allText(secondPdf)).isEqualTo(allText(firstPdf));
        }
    }

    private static RenderResult renderBaseline() throws Exception {
        byte[] source = Files.readAllBytes(CORPUS.resolve(
                "xlsx/XLSX-BASE-001/input.xlsx"
        ));
        DefaultDocumentRenderer renderer = new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        );

        return renderer.render(RenderRequest.builder(
                InputDocument.of(source, "workbook-without-extension.bin")
        ).build());
    }

    private static String pageText(PDDocument pdf, int page)
            throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf).replaceAll("\\s+", " ");
    }

    private static String allText(PDDocument pdf) throws IOException {
        return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
    }

    private static List<TextPosition> glyphs(PDDocument pdf, int page)
            throws IOException {
        List<TextPosition> glyphs = new java.util.ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(
                    String text,
                    List<TextPosition> positions
            ) {
                glyphs.addAll(positions);
            }
        };
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        stripper.getText(pdf);
        return glyphs;
    }

    private static float firstBaseline(
            List<TextPosition> glyphs,
            String unicode
    ) {
        return glyphs.stream()
                .filter(glyph -> glyph.getUnicode().equals(unicode))
                .map(TextPosition::getYDirAdj)
                .min(Float::compare)
                .orElseThrow();
    }

    private static int occurrences(String text, String value) {
        int count = 0;

        for (int index = text.indexOf(value);
             index >= 0;
             index = text.indexOf(value, index + value.length())) {
            count++;
        }

        return count;
    }
}
