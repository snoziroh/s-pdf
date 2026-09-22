package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Writes {@code fixtures/corpus/xlsx/XLSX-SPILL-001/input.xlsx}: unwrapped
 * text that overflows its cell across a manual column break, like the invoice
 * numbers of column {@code HD} in sheet {@code EPAY} of a real workbook. Excel
 * prints the part past the break at the left of the next column band's page.
 * Columns A–C print on page 1, D–F on page 2. Locked by
 * {@code XlsxTextSpillE2eTest}.
 *
 * <pre>
 * mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
 * java -cp fisca-pdf-maker-core/target/test-classes;... vn.fisca.pdfmaker.core.tools.XlsxSpillFixtureWorkbook \
 *     fixtures/corpus/xlsx/XLSX-SPILL-001/input.xlsx
 * tools\export-office-reference.ps1 -Path fixtures\corpus\xlsx\XLSX-SPILL-001 -FixtureLayout
 * </pre>
 */
public final class XlsxSpillFixtureWorkbook {

    /** Text placed in column {@code column}, and the other cells of the row that are filled. */
    private record Row(int column, HorizontalAlignment alignment, String text, int... filled) {
    }

    private static final Row[] ROWS = {
            // left aligned in the last column of page 1, empty cells after the break
            new Row(2, HorizontalAlignment.LEFT, "Alpha spills over the break into D and E"),
            // same, but E is filled: the continuation stops at the end of D
            new Row(2, HorizontalAlignment.LEFT, "Bravo spills over the break and stops at E", 4),
            // two columns before the break, through empty C into page 2
            new Row(1, HorizontalAlignment.LEFT, "Charlie starts in B and runs through C into page two"),
            // right aligned in the first column of page 2, back into C on page 1
            new Row(3, HorizontalAlignment.RIGHT, "Delta is right aligned and spills back", 1),
            // centred on the break, spilling both ways
            new Row(2, HorizontalAlignment.CENTER, "Echo is centred on the last column of page one"),
            // general alignment is left for text
            new Row(2, HorizontalAlignment.GENERAL, "Foxtrot has general alignment and spills too"),
            // D is filled: nothing spills past the break
            new Row(2, HorizontalAlignment.LEFT, "Golf is cut at the break by a filled D", 3)
    };

    private XlsxSpillFixtureWorkbook() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: XlsxSpillFixtureWorkbook <target.xlsx>");
            System.exit(2);
        }

        Path target = Path.of(args[0]);
        Files.createDirectories(target.toAbsolutePath().getParent());

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            // The Normal style sets the default row height and column widths.
            XSSFFont normal = workbook.getStylesSource().getFontAt(0);
            normal.setFontName("Times New Roman");
            normal.setFontHeight(10);

            spillSheet(workbook);

            try (OutputStream output = Files.newOutputStream(target)) {
                workbook.write(output);
            }
        }

        System.out.println("wrote " + target);
    }

    private static void spillSheet(XSSFWorkbook workbook) {
        XSSFFont font = workbook.createFont();
        font.setFontName("Times New Roman");
        font.setFontHeightInPoints((short) 10);

        XSSFSheet sheet = workbook.createSheet("Spill");
        sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);

        for (int column = 0; column < 6; column++) {
            sheet.setColumnWidth(column, 14 * 256);
        }

        // Page 1 holds A-C, page 2 D-F, whatever the widths.
        sheet.setColumnBreak(2);

        for (int index = 0; index < ROWS.length; index++) {
            Row spec = ROWS[index];
            XSSFRow row = sheet.createRow(index * 2);

            XSSFCellStyle style = workbook.createCellStyle();
            style.setFont(font);
            style.setAlignment(spec.alignment());

            XSSFCell cell = row.createCell(spec.column());
            cell.setCellValue(spec.text());
            cell.setCellStyle(style);

            for (int column : spec.filled()) {
                row.createCell(column).setCellValue("x" + (index + 1));
            }

            // Both pages have something of their own on every probe row.
            if (spec.column() != 0) {
                row.createCell(0).setCellValue(index + 1);
            }
            row.createCell(5).setCellValue("end " + (index + 1));
        }
    }
}
