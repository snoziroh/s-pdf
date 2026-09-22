package vn.fisca.pdfmaker.core;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Rows without {@code customHeight} whose stored {@code ht} is stale — a whole
 * line or more away from the height of their text — print at the height Excel
 * fits them to; rows within a line of it keep {@code ht} (DECISION-007, see
 * ENGINEERING_NOTES.md).
 *
 * <p>{@code XLSX-ROWFIT-001} is synthetic: Times New Roman 10, every wrapped
 * cell broken into lines by hand so the line count does not hang on where a
 * word wraps. Its reference was exported at 200% system DPI (see its
 * {@code office-environment.txt}), where Excel prints every row about 3%
 * taller than the 19/09 references the print grid is calibrated on. The
 * comparison therefore scales our rows by the custom-height header row,
 * which both sides print from the same stored height.</p>
 */
class XlsxRowHeightFitE2eTest {

    private static final Path FIXTURE =
            Path.of("..", "fixtures", "corpus", "xlsx", "XLSX-ROWFIT-001");

    private static final double TOLERANCE_POINTS = 2.0;

    /** Row height Excel prints for a stored height: see XlsxRenderer.printedRowHeight. */
    private static double printed(double storedPoints) {
        return Math.floor(storedPoints * 8.072) * 72.0 / 600.0;
    }

    /** Times New Roman 10 at 192 DPI: 25 + 6 pixels of glyph and 4 of padding. */
    private static final double LINE = 35 * 72.0 / 192.0;

    @Test
    void staleRowsPrintAtTheHeightExcelFitsThemTo() throws Exception {
        List<Double> ours = rows(render(Files.readAllBytes(FIXTURE.resolve("input.xlsx"))));
        List<Double> office = PdfGridLines.read(Files.readAllBytes(FIXTURE.resolve("reference.pdf")))
                .pages().get(0).horizontals();

        assertThat(ours).as("row rules (ours %s, Office %s)", ours, office).hasSameSizeAs(office);

        double scale = (office.get(1) - office.get(0)) / (ours.get(1) - ours.get(0));
        List<String> off = new ArrayList<>();

        for (int index = 1; index < ours.size(); index++) {
            double position = (ours.get(index) - ours.get(0)) * scale;
            double reference = office.get(index) - office.get(0);

            if (Math.abs(position - reference) > TOLERANCE_POINTS) {
                off.add(String.format(Locale.ROOT, "%d: %.2f vs %.2f", index, position, reference));
            }
        }

        assertThat(off).as("row rules further than %spt from Office after scaling by %.4f",
                TOLERANCE_POINTS, scale).isEmpty();
    }

    @Test
    void onlyRowsAWholeLineOffTheirTextAreRefit() throws Exception {
        List<Double> rules = rows(render(workbook(
                // three lines (39.375pt): 12.6pt off stays, 13.2pt off is refit
                new Row(3, 52.0, false),
                new Row(3, 52.6, false),
                // a stale custom height is the author's choice and stays
                new Row(1, 60.0, true),
                // no wrap: one line, however long the text
                new Row(1, 40.0, false))));

        assertThat(rules).hasSize(5);
        assertThat(rules.get(1) - rules.get(0)).isCloseTo(printed(52.0), within(0.01));
        assertThat(rules.get(2) - rules.get(1)).isCloseTo(printed(3 * LINE), within(0.01));
        assertThat(rules.get(3) - rules.get(2)).isCloseTo(printed(60.0), within(0.01));
        assertThat(rules.get(4) - rules.get(3)).isCloseTo(printed(LINE), within(0.01));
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

    private static List<Double> rows(byte[] pdf) throws Exception {
        return PdfGridLines.read(pdf).pages().get(0).horizontals();
    }

    private record Row(int lines, double storedHeight, boolean custom) {
    }

    private static byte[] workbook(Row... rows) throws Exception {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            XSSFFont font = workbook.createFont();
            font.setFontName("Times New Roman");
            font.setFontHeightInPoints((short) 10);

            CellStyle wrapped = workbook.createCellStyle();
            wrapped.setFont(font);
            wrapped.setWrapText(true);
            wrapped.setBorderTop(BorderStyle.THIN);
            wrapped.setBorderBottom(BorderStyle.THIN);

            CellStyle unwrapped = workbook.createCellStyle();
            unwrapped.cloneStyleFrom(wrapped);
            unwrapped.setWrapText(false);

            XSSFSheet sheet = workbook.createSheet("Rows");
            sheet.setColumnWidth(0, 30 * 256);

            for (int index = 0; index < rows.length; index++) {
                Row spec = rows[index];
                XSSFRow row = sheet.createRow(index);
                var cell = row.createCell(0);

                if (spec.lines() > 1) {
                    cell.setCellValue(String.join("\n", java.util.Collections.nCopies(spec.lines(), "Line")));
                    cell.setCellStyle(wrapped);
                } else {
                    cell.setCellValue("One line\nshown on one line");
                    cell.setCellStyle(unwrapped);
                }

                row.getCTRow().setHt(spec.storedHeight());

                if (spec.custom()) {
                    row.getCTRow().setCustomHeight(true);
                }
            }

            workbook.write(out);
            return out.toByteArray();
        }
    }
}
