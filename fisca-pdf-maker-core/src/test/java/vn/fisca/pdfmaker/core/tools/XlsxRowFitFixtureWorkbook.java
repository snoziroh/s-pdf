package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.usermodel.VerticalAlignment;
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
 * Writes {@code fixtures/corpus/xlsx/XLSX-ROWFIT-001/input.xlsx}: rows without
 * {@code customHeight} whose stored {@code ht} is stale (about twice the text,
 * like sheet {@code EPAY} of a real workbook), rows whose {@code ht} is the fit
 * at 125% DPI (13.2pt a line of Times New Roman 10), and one custom-height row.
 * Every wrapped cell is broken into lines by hand, so the line count does not
 * depend on where a word wraps. Locked by {@code XlsxRowHeightFitE2eTest}.
 *
 * <pre>
 * mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
 * java -cp fisca-pdf-maker-core/target/test-classes;... vn.fisca.pdfmaker.core.tools.XlsxRowFitFixtureWorkbook \
 *     fixtures/corpus/xlsx/XLSX-ROWFIT-001/input.xlsx
 * tools\export-office-reference.ps1 -Path fixtures\corpus\xlsx\XLSX-ROWFIT-001 -FixtureLayout
 * </pre>
 */
public final class XlsxRowFitFixtureWorkbook {

    /** Lines of text, stored {@code ht}, customHeight, and the note shown in column C. */
    private record Row(int lines, double storedHeight, boolean custom, String note) {
    }

    private static final Row[] ROWS = {
            new Row(1, 52.8, false, "one line, stale ht of four lines"),
            new Row(3, 79.2, false, "three lines, stale ht of six lines"),
            new Row(2, 26.4, false, "two lines, ht saved at 125% DPI"),
            new Row(4, 105.6, false, "four lines, stale ht of eight lines"),
            new Row(2, 66.0, true, "two lines, custom height kept"),
            new Row(5, 66.0, false, "five lines, ht saved at 125% DPI"),
            new Row(6, 158.4, false, "six lines, stale ht of twelve lines"),
            new Row(1, 13.2, false, "one line, ht saved at 125% DPI"),
            new Row(3, 92.4, false, "three lines, stale ht of seven lines"),
            new Row(2, 52.8, false, "two lines, stale ht of four lines"),
            new Row(4, 52.8, false, "four lines, ht saved at 125% DPI"),
            new Row(3, 39.6, false, "three lines, ht saved at 125% DPI")
    };

    private XlsxRowFitFixtureWorkbook() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: XlsxRowFitFixtureWorkbook <target.xlsx>");
            System.exit(2);
        }

        Path target = Path.of(args[0]);
        Files.createDirectories(target.toAbsolutePath().getParent());

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            // The Normal style sets the default row height and column widths.
            XSSFFont normal = workbook.getStylesSource().getFontAt(0);
            normal.setFontName("Times New Roman");
            normal.setFontHeight(10);

            rowsSheet(workbook);

            try (OutputStream output = Files.newOutputStream(target)) {
                workbook.write(output);
            }
        }

        System.out.println("wrote " + target);
    }

    private static void rowsSheet(XSSFWorkbook workbook) {
        XSSFFont regular = font(workbook, false);
        XSSFCellStyle header = bordered(workbook, font(workbook, true));
        header.setAlignment(HorizontalAlignment.CENTER);
        header.setVerticalAlignment(VerticalAlignment.CENTER);
        XSSFCellStyle wrapped = bordered(workbook, regular);
        wrapped.setWrapText(true);
        XSSFCellStyle plain = bordered(workbook, regular);

        XSSFSheet sheet = workbook.createSheet("Rows");
        sheet.setColumnWidth(0, 6 * 256);
        sheet.setColumnWidth(1, 40 * 256);
        sheet.setColumnWidth(2, 38 * 256);
        sheet.getPrintSetup().setPaperSize(PrintSetup.A4_PAPERSIZE);

        XSSFRow titles = sheet.createRow(0);
        titles.setHeightInPoints(24f);
        String[] names = {"No", "Description", "Stored height"};

        for (int column = 0; column < names.length; column++) {
            XSSFCell cell = titles.createCell(column);
            cell.setCellValue(names[column]);
            cell.setCellStyle(header);
        }

        for (int index = 0; index < ROWS.length; index++) {
            Row spec = ROWS[index];
            XSSFRow row = sheet.createRow(index + 1);
            StringBuilder text = new StringBuilder();

            for (int line = 1; line <= spec.lines(); line++) {
                if (line > 1) {
                    text.append('\n');
                }
                text.append("Item ").append(index + 1).append(", line ").append(line);
            }

            XSSFCell number = row.createCell(0);
            number.setCellValue(index + 1);
            number.setCellStyle(plain);
            XSSFCell description = row.createCell(1);
            description.setCellValue(text.toString());
            description.setCellStyle(wrapped);
            XSSFCell note = row.createCell(2);
            note.setCellValue(spec.note());
            note.setCellStyle(plain);

            // Written directly: setHeightInPoints would also set customHeight.
            row.getCTRow().setHt(spec.storedHeight());

            if (spec.custom()) {
                row.getCTRow().setCustomHeight(true);
            }
        }
    }

    private static XSSFFont font(XSSFWorkbook workbook, boolean bold) {
        XSSFFont font = workbook.createFont();
        font.setFontName("Times New Roman");
        font.setFontHeightInPoints((short) 10);
        font.setBold(bold);

        return font;
    }

    private static XSSFCellStyle bordered(XSSFWorkbook workbook, XSSFFont font) {
        XSSFCellStyle style = workbook.createCellStyle();
        style.setFont(font);
        style.setVerticalAlignment(VerticalAlignment.TOP);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);

        return style;
    }
}
