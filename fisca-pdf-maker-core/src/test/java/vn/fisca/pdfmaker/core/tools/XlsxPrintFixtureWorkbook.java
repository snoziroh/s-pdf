package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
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
 * Writes {@code fixtures/corpus/xlsx/XLSX-TPL-002/input.xlsx}: a synthetic
 * template whose placeholders sit where Excel's print rules are easiest to get
 * wrong — a sheet scaled by fit-to-page, a sheet at 100% whose rows have to
 * stay in step over a whole page, and cells aligned right, centred and italic.
 *
 * <p>The workbook holds no real data, so unlike the other {@code *-TPL-*}
 * fixtures it can be regenerated from source:</p>
 *
 * <pre>
 * mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
 * java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.XlsxPrintFixtureWorkbook \
 *     fixtures/corpus/xlsx/XLSX-TPL-002/input.xlsx
 * tools\export-office-reference.ps1 -Path fixtures\corpus\xlsx\XLSX-TPL-002 -FixtureLayout
 * </pre>
 */
public final class XlsxPrintFixtureWorkbook {

    /** Character widths of the fit-to-page sheet; wider than A4 on purpose. */
    private static final double[] QUOTE_COLUMNS = {
            4.6640625, 38.77734375, 15.44140625, 15.44140625, 15.44140625, 42.33203125
    };

    /** Row heights of the fit-to-page sheet, in points. */
    private static final double[] QUOTE_ROWS = {
            13.8, 34.05, 22.95, 15.6, 30.0, 34.05, 34.05, 34.05, 15.6, 34.05,
            34.05, 34.05, 12.0, 25.5, 31.95, 21.0, 19.95, 19.95, 24.75, 40.0
    };

    /** Character widths of the unscaled sheet. */
    private static final double[] PLAIN_COLUMNS = {10.0, 20.0, 30.0};

    /** Row heights of the unscaled sheet: 600pt of rows on one A4 page. */
    private static final double[] PLAIN_ROWS = {
            12.0, 15.6, 20.0, 25.5, 30.0, 34.05, 40.0, 12.0, 15.6, 20.0,
            25.5, 30.0, 34.05, 40.0, 12.0, 15.6, 20.0, 25.5, 30.0, 34.05,
            40.0, 12.0, 15.6, 20.0, 25.5
    };

    private XlsxPrintFixtureWorkbook() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length != 1) {
            System.err.println("usage: XlsxPrintFixtureWorkbook <target.xlsx>");
            System.exit(2);
        }

        Path target = Path.of(args[0]);
        Files.createDirectories(target.toAbsolutePath().getParent());

        try (XSSFWorkbook workbook = new XSSFWorkbook()) {
            quoteSheet(workbook);
            plainSheet(workbook);

            try (OutputStream output = Files.newOutputStream(target)) {
                workbook.write(output);
            }
        }

        System.out.println("wrote " + target);
    }

    /**
     * Twice as wide as A4, so Excel has to scale it down to one page wide —
     * and does so at a whole percent.
     */
    private static void quoteSheet(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("quote");
        XSSFFont serif = font(workbook, false);
        XSSFFont serifItalic = font(workbook, true);

        XSSFCellStyle left = bordered(workbook, serif, HorizontalAlignment.LEFT);
        XSSFCellStyle centre = bordered(workbook, serif, HorizontalAlignment.CENTER);
        XSSFCellStyle right = bordered(workbook, serif, HorizontalAlignment.RIGHT);
        XSSFCellStyle rightItalic = bordered(workbook, serifItalic, HorizontalAlignment.RIGHT);

        for (int column = 0; column < QUOTE_COLUMNS.length; column++) {
            sheet.setColumnWidth(column, (int) Math.round(QUOTE_COLUMNS[column] * 256));
        }

        for (int index = 0; index < QUOTE_ROWS.length; index++) {
            XSSFRow row = sheet.createRow(index);
            row.setHeightInPoints((float) QUOTE_ROWS[index]);

            for (int column = 0; column < QUOTE_COLUMNS.length; column++) {
                XSSFCell cell = row.createCell(column);
                cell.setCellStyle(left);
                cell.setCellValue("r" + (index + 1) + "c" + (column + 1));
            }
        }

        text(sheet, 1, 1, left, "Khach hang: {{ten_khach_hang}}");
        text(sheet, 2, 5, rightItalic, "Ngay {{ngay}} thang {{thang}} nam {{nam}}");
        text(sheet, 9, 3, centre, "{{so_tien}}");
        text(sheet, 18, 5, right, "{{nguoi_dai_dien_phap_luat}}");
        text(sheet, 19, 0, left, "{{ghi_chu}}");

        PrintSetup setup = printSetup(sheet);
        sheet.setFitToPage(true);
        setup.setFitWidth((short) 1);
        setup.setFitHeight((short) 0);
    }

    /**
     * A page of rows at 100%: every row height that Excel rounds differently,
     * so a wrong row rule shows up as drift at the bottom of the page.
     */
    private static void plainSheet(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("plain");
        XSSFFont serif = font(workbook, false);
        XSSFCellStyle left = bordered(workbook, serif, HorizontalAlignment.LEFT);
        XSSFCellStyle centre = bordered(workbook, serif, HorizontalAlignment.CENTER);
        XSSFCellStyle right = bordered(workbook, serif, HorizontalAlignment.RIGHT);

        for (int column = 0; column < PLAIN_COLUMNS.length; column++) {
            sheet.setColumnWidth(column, (int) Math.round(PLAIN_COLUMNS[column] * 256));
        }

        for (int index = 0; index < PLAIN_ROWS.length; index++) {
            XSSFRow row = sheet.createRow(index);
            row.setHeightInPoints((float) PLAIN_ROWS[index]);

            for (int column = 0; column < PLAIN_COLUMNS.length; column++) {
                XSSFCell cell = row.createCell(column);
                cell.setCellStyle(left);
                cell.setCellValue("r" + (index + 1) + "c" + (column + 1));
            }
        }

        text(sheet, 0, 1, left, "{{ma_hop_dong}}");
        text(sheet, 12, 2, centre, "{{dia_chi}}");
        text(sheet, PLAIN_ROWS.length - 1, 2, right, "{{chuc_vu}}");

        printSetup(sheet);
    }

    private static PrintSetup printSetup(XSSFSheet sheet) {
        PrintSetup setup = sheet.getPrintSetup();
        setup.setPaperSize(PrintSetup.A4_PAPERSIZE);
        setup.setScale((short) 100);
        sheet.setMargin(PageMargin.LEFT, 0.25);
        sheet.setMargin(PageMargin.RIGHT, 0.25);
        sheet.setMargin(PageMargin.TOP, 0.25);
        sheet.setMargin(PageMargin.BOTTOM, 0.25);

        return setup;
    }

    private static XSSFFont font(XSSFWorkbook workbook, boolean italic) {
        XSSFFont font = workbook.createFont();
        font.setFontName("Times New Roman");
        font.setFontHeightInPoints((short) 12);
        font.setItalic(italic);

        return font;
    }

    private static XSSFCellStyle bordered(
            XSSFWorkbook workbook,
            XSSFFont font,
            HorizontalAlignment alignment
    ) {
        XSSFCellStyle style = workbook.createCellStyle();
        style.setFont(font);
        style.setAlignment(alignment);
        style.setVerticalAlignment(VerticalAlignment.CENTER);
        style.setBorderTop(BorderStyle.THIN);
        style.setBorderBottom(BorderStyle.THIN);
        style.setBorderLeft(BorderStyle.THIN);
        style.setBorderRight(BorderStyle.THIN);

        return style;
    }

    private static void text(
            XSSFSheet sheet,
            int row,
            int column,
            XSSFCellStyle style,
            String value
    ) {
        XSSFCell cell = sheet.getRow(row).getCell(column);
        cell.setCellStyle(style);
        cell.setCellValue(value);
    }
}
