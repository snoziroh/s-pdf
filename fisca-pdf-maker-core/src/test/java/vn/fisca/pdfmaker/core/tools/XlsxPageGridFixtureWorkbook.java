package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes {@code fixtures/corpus/xlsx/XLSX-PAGEGRID-001/input.xlsx}: sheets
 * whose page grid (manual breaks after columns C and F, and after rows) has
 * blank pages, like the total row of sheet {@code EPAY} in a real workbook
 * that has cells in only one column band. Excel prints the blank pages before
 * the last page with content and drops the ones after it. Locked by
 * {@code XlsxPageGridE2eTest}.
 *
 * <pre>
 * mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
 * java -cp fisca-pdf-maker-core/target/test-classes;... vn.fisca.pdfmaker.core.tools.XlsxPageGridFixtureWorkbook \
 *     fixtures/corpus/xlsx/XLSX-PAGEGRID-001/input.xlsx
 * tools\export-office-reference.ps1 -Path fixtures\corpus\xlsx\XLSX-PAGEGRID-001 -FixtureLayout
 * </pre>
 */
public final class XlsxPageGridFixtureWorkbook {

    private XlsxPageGridFixtureWorkbook() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: XlsxPageGridFixtureWorkbook <target.xlsx>");
            System.exit(2);
        }

        Path target = Path.of(args[0]);
        Files.createDirectories(target.toAbsolutePath().getParent());

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            // Down, then over: A-C rows 0-3, A-C row 4 (blank), D-F rows 0-3,
            // D-F row 4 (the total), G-I rows 0-3, G-I row 4 (blank, dropped).
            sheet(workbook, "TotalInSecondBand", new int[]{3}, 4, 4);
            // Blank pages in two bands before the last content page, and two
            // trailing blank pages after it.
            sheet(workbook, "TrailingBlanks", new int[]{3, 4}, 5, 1);

            try (OutputStream output = Files.newOutputStream(target)) {
                workbook.write(output);
            }
        }

        System.out.println("wrote " + target);
    }

    /**
     * Rows 0-3 have text in every column A-I; {@code valueRow} has a single
     * number in {@code valueColumn}.
     */
    private static void sheet(
            XSSFWorkbook workbook,
            String name,
            int[] rowBreaks,
            int valueRow,
            int valueColumn
    ) {
        XSSFSheet sheet = workbook.createSheet(name);
        sheet.setColumnBreak(2);
        sheet.setColumnBreak(5);

        for (int rowBreak : rowBreaks) {
            sheet.setRowBreak(rowBreak);
        }

        for (int r = 0; r < 4; r++) {
            XSSFRow row = sheet.createRow(r);

            for (int c = 0; c < 9; c++) {
                row.createCell(c).setCellValue((char) ('A' + c) + String.valueOf(r + 1));
            }
        }

        sheet.createRow(valueRow).createCell(valueColumn).setCellValue(12345);
    }
}
