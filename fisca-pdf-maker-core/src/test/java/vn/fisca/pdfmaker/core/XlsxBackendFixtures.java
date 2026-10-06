package vn.fisca.pdfmaker.core;

import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintOrientation;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Small workbooks, one per spreadsheet feature the backend migration has to keep, built with POI only. The
 * workbooks in {@code fixtures/backend-baseline/xlsx} were written from these builders and rendered by the
 * renderer that drew straight through PDFBox; the committed files, not these builders, are the oracle input.
 */
final class XlsxBackendFixtures {

    private XlsxBackendFixtures() {
    }

    /** Fixture name to builder, in a stable order. */
    static Map<String, Consumer<XSSFWorkbook>> all() {
        Map<String, Consumer<XSSFWorkbook>> all = new LinkedHashMap<>();
        all.put("xlsx-simple", XlsxBackendFixtures::simple);
        all.put("xlsx-formatting", XlsxBackendFixtures::formatting);
        all.put("xlsx-vietnamese", XlsxBackendFixtures::vietnamese);
        all.put("xlsx-merged", XlsxBackendFixtures::merged);
        all.put("xlsx-borders", XlsxBackendFixtures::borders);
        all.put("xlsx-background", XlsxBackendFixtures::background);
        all.put("xlsx-wrapped", XlsxBackendFixtures::wrapped);
        all.put("xlsx-multipage", XlsxBackendFixtures::multipage);
        all.put("xlsx-multisheet", XlsxBackendFixtures::multisheet);
        all.put("xlsx-images", XlsxBackendFixtures::images);
        all.put("xlsx-orientation", XlsxBackendFixtures::orientation);
        all.put("xlsx-paper", XlsxBackendFixtures::paper);
        return all;
    }

    static byte[] bytes(Consumer<XSSFWorkbook> author) {
        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            author.accept(workbook);
            workbook.write(bytes);
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    /** Plain text, numbers and formulas with a stored result. */
    static void simple(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Simple");
        sheet.setColumnWidth(0, 18 * 256);
        sheet.setColumnWidth(1, 12 * 256);
        text(sheet, 0, 0, "Item");
        text(sheet, 0, 1, "Amount");
        for (int row = 1; row <= 12; row++) {
            text(sheet, row, 0, "Line " + row);
            sheet.getRow(row).createCell(1).setCellValue(row * 1250.5);
        }
        XSSFCell total = sheet.createRow(13).createCell(1);
        total.setCellFormula("SUM(B2:B13)");
        workbook.getCreationHelper().createFormulaEvaluator().evaluateFormulaCell(total);
        text(sheet, 13, 0, "Total");
        sheet.createRow(15).createCell(0).setCellValue(true);
        sheet.getRow(15).createCell(1).setCellErrorValue((byte) 7);
    }

    /** Number, date, time, percentage, currency and negative formats; font family, size, style and colour. */
    static void formatting(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Formats");
        sheet.setColumnWidth(0, 24 * 256);
        sheet.setColumnWidth(1, 22 * 256);
        sheet.setColumnWidth(2, 22 * 256);
        String[] formats = {"0", "0.00", "#,##0.00", "0.0%", "$#,##0.00", "#,##0;[Red]-#,##0", "yyyy-mm-dd",
                "h:mm:ss", "d-mmm-yy", "@"};
        double[] values = {42, 3.14159, 1234567.891, 0.256, 98765.4, -1234.5, 46177, 0.75, 46177.5, 7};
        for (int row = 0; row < formats.length; row++) {
            text(sheet, row, 0, "Format " + formats[row]);
            XSSFCell cell = sheet.getRow(row).createCell(1);
            cell.setCellValue(values[row]);
            XSSFCellStyle style = workbook.createCellStyle();
            style.setDataFormat(workbook.createDataFormat().getFormat(formats[row]));
            cell.setCellStyle(style);
        }
        String[] families = {"Calibri", "Arial", "Times New Roman", "Courier New", "Noto Sans"};
        for (int index = 0; index < families.length; index++) {
            int row = 12 + index;
            XSSFCell cell = text(sheet, row, 0, families[index] + " " + (8 + index * 2) + "pt");
            XSSFFont font = workbook.createFont();
            font.setFontName(families[index]);
            font.setFontHeightInPoints((short) (8 + index * 2));
            font.setBold(index % 2 == 1);
            font.setItalic(index % 3 == 2);
            font.setColor(new XSSFColor(new byte[]{(byte) (40 * index), (byte) 60, (byte) 160}));
            XSSFCellStyle style = workbook.createCellStyle();
            style.setFont(font);
            cell.setCellStyle(style);
        }
        XSSFCell underline = text(sheet, 18, 0, "Underline and strike");
        XSSFFont decorated = workbook.createFont();
        decorated.setUnderline(XSSFFont.U_SINGLE);
        decorated.setStrikeout(true);
        XSSFCellStyle style = workbook.createCellStyle();
        style.setFont(decorated);
        underline.setCellStyle(style);
        XSSFCell italicRight = text(sheet, 19, 1, "Italic right");
        XSSFFont italic = workbook.createFont();
        italic.setFontName("Times New Roman");
        italic.setItalic(true);
        italic.setFontHeightInPoints((short) 12);
        XSSFCellStyle right = workbook.createCellStyle();
        right.setFont(italic);
        right.setAlignment(HorizontalAlignment.RIGHT);
        italicRight.setCellStyle(right);
    }

    /** ASCII, Vietnamese in NFC and NFD, and mixed text, with bold and italic faces and wrapping. */
    static void vietnamese(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Tiếng Việt");
        sheet.setColumnWidth(0, 30 * 256);
        sheet.setColumnWidth(1, 30 * 256);
        String[] lines = {
                "Cộng hòa xã hội chủ nghĩa Việt Nam",
                "Độc lập - Tự do - Hạnh phúc",
                "Số tiền bằng chữ: Một triệu hai trăm nghìn đồng",
                "Mixed ASCII và tiếng Việt: Hợp đồng số 001/2026",
                "Họ và tên người đại diện: Nguyễn Thị Ánh Tuyết",
                "Địa chỉ: 123 Đường Lê Lợi, Quận 1, TP. Hồ Chí Minh",
                "NFD decomposed: Ộ ế ữ dđ",
        };
        for (int row = 0; row < lines.length; row++) {
            XSSFCell cell = text(sheet, row, 0, lines[row]);
            XSSFFont font = workbook.createFont();
            font.setFontName(row % 2 == 0 ? "Arial" : "Times New Roman");
            font.setBold(row % 3 == 0);
            font.setItalic(row % 3 == 1);
            font.setFontHeightInPoints((short) (10 + row));
            XSSFCellStyle style = workbook.createCellStyle();
            style.setFont(font);
            style.setWrapText(row >= 4);
            cell.setCellStyle(style);
            text(sheet, row, 1, "{{ky_ten_" + row + "}}");
        }
    }

    /** Horizontal, vertical and large merges with borders, fill and alignment. */
    static void merged(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Merged");
        for (int column = 0; column < 8; column++) {
            sheet.setColumnWidth(column, 11 * 256);
        }
        XSSFCellStyle title = workbook.createCellStyle();
        title.setAlignment(HorizontalAlignment.CENTER);
        title.setVerticalAlignment(VerticalAlignment.CENTER);
        title.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xDD, (byte) 0xEB, (byte) 0xF7}));
        title.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        outline(title, BorderStyle.MEDIUM);
        text(sheet, 0, 0, "Horizontal title merge").setCellStyle(title);
        sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 7));
        fillRegion(sheet, 0, 0, 0, 7, title);

        XSSFCellStyle vertical = workbook.createCellStyle();
        vertical.setAlignment(HorizontalAlignment.LEFT);
        vertical.setVerticalAlignment(VerticalAlignment.TOP);
        vertical.setWrapText(true);
        outline(vertical, BorderStyle.THIN);
        text(sheet, 2, 0, "Vertical merge spanning four rows").setCellStyle(vertical);
        sheet.addMergedRegion(new CellRangeAddress(2, 5, 0, 1));
        fillRegion(sheet, 2, 5, 0, 1, vertical);

        XSSFCellStyle large = workbook.createCellStyle();
        large.setAlignment(HorizontalAlignment.RIGHT);
        large.setVerticalAlignment(VerticalAlignment.BOTTOM);
        large.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xFF, (byte) 0xF2, (byte) 0xCC}));
        large.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        outline(large, BorderStyle.THICK);
        text(sheet, 7, 2, "Large merged block").setCellStyle(large);
        sheet.addMergedRegion(new CellRangeAddress(7, 12, 2, 6));
        fillRegion(sheet, 7, 12, 2, 6, large);
        text(sheet, 14, 0, "After the merges");
    }

    /** Every border style, with colours, on cells and on blank cells. */
    static void borders(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Borders");
        sheet.setColumnWidth(0, 22 * 256);
        sheet.setColumnWidth(1, 14 * 256);
        sheet.setColumnWidth(2, 14 * 256);
        BorderStyle[] styles = BorderStyle.values();
        int row = 0;
        for (BorderStyle border : styles) {
            if (border == BorderStyle.NONE) {
                continue;
            }
            XSSFCell cell = text(sheet, row, 0, border.name());
            XSSFCellStyle style = workbook.createCellStyle();
            outline(style, border);
            XSSFColor color = new XSSFColor(new byte[]{(byte) (row * 13), (byte) 90, (byte) (255 - row * 11)});
            style.setTopBorderColor(color);
            style.setBottomBorderColor(color);
            style.setLeftBorderColor(color);
            style.setRightBorderColor(color);
            cell.setCellStyle(style);
            XSSFCell blank = sheet.getRow(row).createCell(1);
            blank.setCellStyle(style);
            row++;
        }
        sheet.setPrintGridlines(true);
    }

    /** Solid fills: white, black, custom RGB, with contrasting text; a pattern fill takes the warning path. */
    static void background(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Background");
        sheet.setColumnWidth(0, 16 * 256);
        sheet.setColumnWidth(1, 16 * 256);
        int[][] colours = {{255, 255, 255}, {0, 0, 0}, {255, 0, 0}, {18, 52, 86}, {200, 220, 40}, {127, 127, 127}};
        for (int row = 0; row < colours.length; row++) {
            XSSFCellStyle style = workbook.createCellStyle();
            style.setFillForegroundColor(new XSSFColor(new byte[]{
                    (byte) colours[row][0], (byte) colours[row][1], (byte) colours[row][2]}));
            style.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            XSSFFont font = workbook.createFont();
            boolean dark = colours[row][0] + colours[row][1] + colours[row][2] < 300;
            font.setColor(new XSSFColor(dark ? new byte[]{-1, -1, -1} : new byte[]{0, 0, 0}));
            style.setFont(font);
            text(sheet, row, 0, "RGB " + colours[row][0] + "," + colours[row][1] + "," + colours[row][2])
                    .setCellStyle(style);
            sheet.getRow(row).createCell(1).setCellStyle(style);
        }
        XSSFCellStyle pattern = workbook.createCellStyle();
        pattern.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0x90, (byte) 0xC0, (byte) 0x70}));
        pattern.setFillPattern(FillPatternType.THIN_HORZ_BANDS);
        text(sheet, 7, 0, "Pattern fill").setCellStyle(pattern);
    }

    /** Wrap, multi-line text, shrink to fit, indent, and the horizontal by vertical alignment grid; rotation warns. */
    static void wrapped(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Wrapped");
        for (int column = 0; column < 4; column++) {
            sheet.setColumnWidth(column, 16 * 256);
        }
        String longText = "The quick brown fox jumps over the lazy dog while reading a very long Vietnamese "
                + "sentence: Việt Nam có nhiều thắng cảnh đẹp.";
        XSSFCellStyle wrap = workbook.createCellStyle();
        wrap.setWrapText(true);
        text(sheet, 0, 0, longText).setCellStyle(wrap);
        text(sheet, 0, 1, "Line one\nLine two\r\nLine three").setCellStyle(wrap);
        sheet.getRow(0).setHeightInPoints(80);
        XSSFCellStyle shrink = workbook.createCellStyle();
        shrink.setShrinkToFit(true);
        text(sheet, 2, 0, "Shrink this text to fit the cell").setCellStyle(shrink);
        XSSFCellStyle indent = workbook.createCellStyle();
        indent.setIndention((short) 2);
        text(sheet, 2, 1, "Indented").setCellStyle(indent);
        XSSFCellStyle rotated = workbook.createCellStyle();
        rotated.setRotation((short) 90);
        text(sheet, 2, 2, "Rotated").setCellStyle(rotated);
        HorizontalAlignment[] horizontal = {HorizontalAlignment.LEFT, HorizontalAlignment.CENTER,
                HorizontalAlignment.RIGHT};
        VerticalAlignment[] vertical = {VerticalAlignment.TOP, VerticalAlignment.CENTER, VerticalAlignment.BOTTOM};
        for (int row = 0; row < 3; row++) {
            sheet.createRow(4 + row).setHeightInPoints(36);
            for (int column = 0; column < 3; column++) {
                XSSFCellStyle style = workbook.createCellStyle();
                style.setAlignment(horizontal[column]);
                style.setVerticalAlignment(vertical[row]);
                outline(style, BorderStyle.HAIR);
                text(sheet, 4 + row, column, horizontal[column].name().charAt(0) + "/" + vertical[row].name().charAt(0))
                        .setCellStyle(style);
            }
        }
    }

    /** Many pages: print titles, manual breaks, over-then-down order and a column band. */
    static void multipage(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Multipage");
        for (int column = 0; column < 14; column++) {
            sheet.setColumnWidth(column, 14 * 256);
        }
        XSSFCellStyle header = workbook.createCellStyle();
        XSSFFont bold = workbook.createFont();
        bold.setBold(true);
        header.setFont(bold);
        header.setFillForegroundColor(new XSSFColor(new byte[]{(byte) 0xD9, (byte) 0xD9, (byte) 0xD9}));
        header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
        for (int row = 0; row < 120; row++) {
            for (int column = 0; column < 14; column++) {
                XSSFCell cell = sheet.getRow(row) == null
                        ? sheet.createRow(row).createCell(column)
                        : sheet.getRow(row).createCell(column);
                if (row == 0) {
                    cell.setCellValue("Col " + column);
                    cell.setCellStyle(header);
                } else if (column == 0) {
                    cell.setCellValue("Row " + row);
                    cell.setCellStyle(header);
                } else {
                    cell.setCellValue(row * 100.25 + column);
                }
            }
        }
        sheet.setRepeatingRows(CellRangeAddress.valueOf("1:1"));
        sheet.setRepeatingColumns(CellRangeAddress.valueOf("A:A"));
        sheet.setRowBreak(39);
        sheet.setColumnBreak(6);
        sheet.getPrintSetup().setLeftToRight(true);
    }

    /** Several sheets: a hidden and a very hidden one that print nothing, a print area, and differing paper. */
    static void multisheet(XSSFWorkbook workbook) {
        XSSFSheet first = workbook.createSheet("First");
        for (int row = 0; row < 10; row++) {
            text(first, row, 0, "First sheet row " + row);
        }
        XSSFSheet hidden = workbook.createSheet("Hidden");
        text(hidden, 0, 0, "must not print");
        XSSFSheet area = workbook.createSheet("Area");
        for (int row = 0; row < 20; row++) {
            area.createRow(row);
            for (int column = 0; column < 6; column++) {
                area.getRow(row).createCell(column).setCellValue("R" + row + "C" + column);
            }
        }
        workbook.setPrintArea(workbook.getSheetIndex(area), 1, 3, 2, 8);
        XSSFSheet third = workbook.createSheet("Third");
        third.getPrintSetup().setLandscape(true);
        third.getPrintSetup().setPaperSize((short) 1);
        text(third, 0, 0, "Third sheet on Letter landscape");
        XSSFSheet veryHidden = workbook.createSheet("VeryHidden");
        text(veryHidden, 0, 0, "must not print either");
        workbook.setSheetHidden(workbook.getSheetIndex(hidden), true);
        workbook.setSheetVisibility(workbook.getSheetIndex(veryHidden),
                org.apache.poi.ss.usermodel.SheetVisibility.VERY_HIDDEN);
    }

    /** An RGBA PNG, a JPEG, the same picture twice, and a picture anchored with an offset. */
    static void images(XSSFWorkbook workbook) {
        XSSFSheet sheet = workbook.createSheet("Images");
        sheet.setColumnWidth(0, 20 * 256);
        sheet.setColumnWidth(1, 20 * 256);
        sheet.setColumnWidth(2, 20 * 256);
        text(sheet, 0, 0, "PNG with alpha");
        text(sheet, 0, 1, "JPEG");
        text(sheet, 0, 2, "PNG again");
        int png = workbook.addPicture(png(), XSSFWorkbook.PICTURE_TYPE_PNG);
        int jpeg = workbook.addPicture(jpeg(), XSSFWorkbook.PICTURE_TYPE_JPEG);
        var drawing = sheet.createDrawingPatriarch();
        drawing.createPicture(new XSSFClientAnchor(0, 0, 0, 0, 0, 1, 1, 8), png);
        drawing.createPicture(new XSSFClientAnchor(127_000, 63_500, 0, 0, 1, 1, 2, 8), jpeg);
        drawing.createPicture(new XSSFClientAnchor(0, 0, 0, 0, 2, 1, 3, 8), png);
        // Pictures print only inside the used range, which is set by cells, so the sheet needs content below them.
        text(sheet, 10, 0, "End of pictures");
    }

    /** Landscape, margins, centring, a stored scale and fit to page. */
    static void orientation(XSSFWorkbook workbook) {
        XSSFSheet scaled = workbook.createSheet("Landscape");
        for (int row = 0; row < 70; row++) {
            for (int column = 0; column < 12; column++) {
                if (scaled.getRow(row) == null) {
                    scaled.createRow(row);
                }
                scaled.getRow(row).createCell(column).setCellValue("L" + row + "-" + column);
            }
        }
        scaled.getPrintSetup().setOrientation(PrintOrientation.LANDSCAPE);
        scaled.getPrintSetup().setPaperSize((short) 9);
        scaled.getPrintSetup().setScale((short) 75);
        scaled.setMargin(PageMargin.LEFT, 0.4);
        scaled.setMargin(PageMargin.RIGHT, 0.6);
        scaled.setMargin(PageMargin.TOP, 0.5);
        scaled.setMargin(PageMargin.BOTTOM, 0.9);
        XSSFSheet fit = workbook.createSheet("FitToPage");
        for (int row = 0; row < 80; row++) {
            fit.createRow(row);
            for (int column = 0; column < 20; column++) {
                fit.getRow(row).createCell(column).setCellValue("F" + row + "-" + column);
            }
        }
        fit.setFitToPage(true);
        fit.getPrintSetup().setFitWidth((short) 1);
        fit.getPrintSetup().setFitHeight((short) 1);
        fit.setHorizontallyCenter(true);
        fit.setVerticallyCenter(true);
        XSSFSheet portrait = workbook.createSheet("Portrait");
        text(portrait, 0, 0, "Portrait with generous margins");
        portrait.getPrintSetup().setPaperSize((short) 1);
        portrait.setMargin(PageMargin.LEFT, 1.5);
        portrait.setMargin(PageMargin.TOP, 1.5);
    }

    /** Paper codes: A3, Legal, A5, and a code the renderer does not know (warns, A4). */
    static void paper(XSSFWorkbook workbook) {
        short[] codes = {8, 5, 11, 99};
        for (int index = 0; index < codes.length; index++) {
            XSSFSheet sheet = workbook.createSheet("Paper" + codes[index]);
            text(sheet, 0, 0, "Paper code " + codes[index]);
            text(sheet, 1, 0, "Second row");
            sheet.getPrintSetup().setPaperSize(codes[index]);
        }
    }

    private static XSSFCell text(XSSFSheet sheet, int row, int column, String value) {
        var sheetRow = sheet.getRow(row) == null ? sheet.createRow(row) : sheet.getRow(row);
        XSSFCell cell = sheetRow.getCell(column) == null ? sheetRow.createCell(column) : sheetRow.getCell(column);
        cell.setCellValue(value);
        return cell;
    }

    private static void outline(XSSFCellStyle style, BorderStyle border) {
        style.setBorderTop(border);
        style.setBorderBottom(border);
        style.setBorderLeft(border);
        style.setBorderRight(border);
    }

    private static void fillRegion(XSSFSheet sheet, int firstRow, int lastRow, int firstColumn, int lastColumn,
                                   XSSFCellStyle style) {
        for (int row = firstRow; row <= lastRow; row++) {
            var sheetRow = sheet.getRow(row) == null ? sheet.createRow(row) : sheet.getRow(row);
            for (int column = firstColumn; column <= lastColumn; column++) {
                XSSFCell cell = sheetRow.getCell(column) == null ? sheetRow.createCell(column) : sheetRow.getCell(column);
                cell.setCellStyle(style);
            }
        }
    }

    static byte[] png() {
        BufferedImage image = new BufferedImage(120, 80, BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics = image.createGraphics();
        try {
            for (int x = 0; x < 120; x++) {
                graphics.setColor(new Color(x * 2, 80, 255 - x * 2, x < 20 ? 90 : 255));
                graphics.fillRect(x, 0, 1, 80);
            }
            graphics.setColor(new Color(255, 255, 255, 0));
            graphics.fillRect(60, 30, 30, 30);
            graphics.setColor(Color.BLACK);
            graphics.drawLine(0, 0, 119, 79);
        } finally {
            graphics.dispose();
        }
        return encode(image, "png");
    }

    static byte[] jpeg() {
        BufferedImage image = new BufferedImage(100, 100, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(new Color(250, 200, 40));
            graphics.fillRect(0, 0, 100, 100);
            graphics.setColor(new Color(20, 90, 200));
            graphics.fillOval(10, 10, 80, 80);
        } finally {
            graphics.dispose();
        }
        return encode(image, "jpg");
    }

    private static byte[] encode(BufferedImage image, String format) {
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            ImageIO.write(image, format, bytes);
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }
}
