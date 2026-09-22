package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintSetup;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFRichTextString;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import javax.imageio.ImageIO;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class XlsxFeatureE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    /**
     * A worksheet carries a paper size only once someone chose one. OOXML
     * then defaults the attribute to Letter, but Excel prints on the paper
     * the current printer holds. Measured against Excel on A4: a 60-row
     * sheet with no page setup printed rows 0..49, which Letter cannot fit.
     */
    @Test
    void printsOnA4UntilTheSheetNamesItsPaper() throws Exception {
        byte[] silent = workbook(workbook -> rows(workbook.createSheet("Im")));

        try (PDDocument pdf = Loader.loadPDF(render(silent).output())) {
            PDRectangle page = pdf.getPage(0).getMediaBox();

            assertThat(page.getWidth()).isCloseTo(595.28f, within(0.1f));
            assertThat(page.getHeight()).isCloseTo(841.89f, within(0.1f));
            assertThat(firstPageText(pdf)).contains("ROW49").doesNotContain("ROW50");
        }

        byte[] letter = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Thu");
            rows(sheet);
            sheet.getPrintSetup().setPaperSize(PrintSetup.LETTER_PAPERSIZE);
        });

        try (PDDocument pdf = Loader.loadPDF(render(letter).output())) {
            PDRectangle page = pdf.getPage(0).getMediaBox();

            assertThat(page.getWidth()).isCloseTo(612.0f, within(0.1f));
            assertThat(page.getHeight()).isCloseTo(792.0f, within(0.1f));
        }
    }

    /**
     * Excel prints headers and footers inside the page margins and never
     * moves the cells for them: measured against Excel, five header lines, a
     * 72pt header font and a header margin wider than the top margin all
     * left the first row where a sheet without a header put it.
     */
    @Test
    void headersAndFootersDoNotMoveCells() throws Exception {
        byte[] plain = workbook(workbook -> rows(workbook.createSheet("Tron")));
        byte[] decorated = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("CoDauTrang");
            rows(sheet);
            sheet.getHeader().setCenter("&72D1\nD2\nD3\nD4\nD5");
            sheet.getFooter().setCenter("C1\nC2\nC3\nC4\nC5");
            sheet.setMargin(PageMargin.HEADER, 0.9);
            sheet.setMargin(PageMargin.FOOTER, 0.9);
        });

        RenderResult result = render(decorated);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .contains(XlsxRenderer.HEADER_FOOTER_WARNING_CODE);
        assertThat(firstRowTop(render(plain).output()))
                .isCloseTo(firstRowTop(result.output()), within(0.01));
    }

    private static String firstPageText(PDDocument pdf) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(1);
        stripper.setEndPage(1);
        return stripper.getText(pdf).replaceAll("\s+", " ");
    }

    private static void rows(XSSFSheet sheet) {
        for (int row = 0; row < 60; row++) {
            sheet.createRow(row).createCell(0).setCellValue("ROW" + row);
        }
    }

    /** Top of the first cell printed on page one. */
    private static double firstRowTop(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            List<Double> tops = new ArrayList<>();

            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void writeString(String text, List<TextPosition> positions) {
                    if (!positions.isEmpty() && text.trim().startsWith("ROW")) {
                        tops.add((double) positions.get(0).getYDirAdj());
                    }
                }
            };

            stripper.setSortByPosition(true);
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            stripper.getText(document);

            return tops.get(0);
        }
    }

    @Test
    void warnsForUnsupportedWorksheetFeaturesWithoutDroppingText()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("BaoCao");
            sheet.getHeader().setCenter("Tiêu đề in");

            XSSFFont bold = workbook.createFont();
            bold.setBold(true);
            XSSFRichTextString rich =
                    new XSSFRichTextString("Chữ đậm và thường");
            rich.applyFont(0, 7, bold);
            sheet.createRow(0).createCell(0).setCellValue(rich);

            sheet.createDrawingPatriarch().createSimpleShape(
                    new XSSFClientAnchor(0, 0, 0, 0, 2, 2, 4, 4)
            );
        });

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactlyInAnyOrder(
                        XlsxRenderer.DRAWING_WARNING_CODE,
                        XlsxRenderer.HEADER_FOOTER_WARNING_CODE,
                        XlsxRenderer.RICH_TEXT_WARNING_CODE
                );

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains("Chữ đậm và thường");
        }
    }

    @Test
    void drawsPicturesAtTheirAnchorCellWithoutAWarning()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("BaoGia");
            sheet.setColumnWidth(0, 20 * 256);
            sheet.createRow(0).createCell(0).setCellValue("CÔNG TY");
            sheet.createRow(3).createCell(2).setCellValue("Bảng báo giá");

            int picture = workbook.addPicture(png(), XSSFWorkbook.PICTURE_TYPE_PNG);
            // From column B plus 10 pt to column C, rows 1-3: logo beside the company name.
            XSSFClientAnchor anchor = new XSSFClientAnchor(127_000, 0, 0, 0, 1, 0, 2, 3);
            sheet.createDrawingPatriarch().createPicture(anchor, picture);
        });

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .doesNotContain(XlsxRenderer.DRAWING_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<Matrix> images = imagePlacements(pdf.getPage(0));
            TextPosition company = new PDFTextStripper() {
                private TextPosition found;

                @Override
                protected void processTextPosition(TextPosition text) {
                    if (found == null && text.getUnicode().equals("C")) {
                        found = text;
                    }
                }

                TextPosition find() throws IOException {
                    getText(pdf);
                    return found;
                }
            }.find();

            assertThat(images).hasSize(1);
            Matrix image = images.getFirst();
            float scale = company.getFontSizeInPt() / DEFAULT_FONT_SIZE_POINTS;
            // Column A is 20 characters wide; its exact size depends on the font's digit width.
            float offset = image.getTranslateX() - (company.getXDirAdj() - 2.0f * scale);

            assertThat(offset).isBetween(20 * 4.0f * scale, 20 * 8.0f * scale + 10.0f * scale);
            assertThat(image.getScaleX()).isGreaterThan(0.0f);
            assertThat(image.getScaleY()).isGreaterThan(0.0f);
        }
    }

    @Test
    void accountingFormatPushesNumbersRightDespiteLeftAlignment()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("SoLieu");
            sheet.setColumnWidth(0, 30 * 256);

            XSSFCellStyle accounting = workbook.createCellStyle();
            accounting.setAlignment(HorizontalAlignment.LEFT);
            accounting.setDataFormat(workbook.createDataFormat()
                    .getFormat("_(* #,##0_);_(* \\(#,##0\\);_(* \"-\"_);_(@_)"));

            XSSFCell amount = sheet.createRow(0).createCell(0);
            amount.setCellValue(1_150_000);
            amount.setCellStyle(accounting);

            sheet.createRow(1).createCell(0).setCellValue("Nhãn bên trái");
        });

        RenderResult result = render(source);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = new ArrayList<>();
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    glyphs.add(text);
                }
            }.getText(pdf);

            TextPosition label = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("N"))
                    .findFirst()
                    .orElseThrow();
            TextPosition firstDigit = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("1"))
                    .findFirst()
                    .orElseThrow();
            float columnWidth = (30 * 7 + 5) * 0.75f;

            // Left-aligned text sits at the padding; the number ends near the right edge instead.
            assertThat(firstDigit.getXDirAdj() - label.getXDirAdj())
                    .isGreaterThan(columnWidth / 2.0f);
        }
    }

    private static final float DEFAULT_FONT_SIZE_POINTS = 11.0f;

    private static byte[] png() {
        try {
            BufferedImage image = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            ImageIO.write(image, "png", bytes);
            return bytes.toByteArray();
        } catch (IOException exception) {
            throw new UncheckedIOException(exception);
        }
    }

    private static List<Matrix> imagePlacements(PDPage page) throws IOException {
        List<Matrix> placements = new ArrayList<>();

        PDFGraphicsStreamEngine engine = new PDFGraphicsStreamEngine(page) {
            @Override
            public void drawImage(PDImage image) {
                placements.add(getGraphicsState().getCurrentTransformationMatrix().clone());
            }

            @Override
            public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
            }

            @Override
            public void clip(int windingRule) {
            }

            @Override
            public void moveTo(float x, float y) {
            }

            @Override
            public void lineTo(float x, float y) {
            }

            @Override
            public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
            }

            @Override
            public Point2D getCurrentPoint() {
                return new Point2D.Float();
            }

            @Override
            public void closePath() {
            }

            @Override
            public void endPath() {
            }

            @Override
            public void strokePath() {
            }

            @Override
            public void fillPath(int windingRule) {
            }

            @Override
            public void fillAndStrokePath(int windingRule) {
            }

            @Override
            public void shadingFill(COSName shadingName) {
            }
        };
        engine.processPage(page);

        return placements;
    }

    @Test
    void mergedCellsHiddenRowsAndSparseRowsDoNotDuplicateOrLeakContent()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("ThuaThot");

            XSSFCellStyle filled = workbook.createCellStyle();
            filled.setFillForegroundColor(new XSSFColor(
                    new byte[]{(byte) 0xDD, (byte) 0xEE, (byte) 0xFF}
            ));
            filled.setFillPattern(FillPatternType.SOLID_FOREGROUND);

            XSSFCell title = sheet.createRow(0).createCell(0);
            title.setCellValue("Tiêu đề gộp");
            title.setCellStyle(filled);
            sheet.getRow(0).createCell(1).setCellValue("Ẩn trong vùng gộp");
            sheet.addMergedRegion(new CellRangeAddress(0, 0, 0, 3));

            XSSFRow hidden = sheet.createRow(1);
            hidden.createCell(0).setCellValue("Dòng ẩn");
            hidden.setZeroHeight(true);

            XSSFRow hiddenColumnRow = sheet.createRow(2);
            hiddenColumnRow.createCell(0).setCellValue("Hiện");
            hiddenColumnRow.createCell(5).setCellValue("Cột ẩn");
            sheet.setColumnHidden(5, true);

            sheet.createRow(60_000).createCell(0).setCellValue("Cuối xa");
        });

        RenderResult result = render(source);

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            // Like Excel, the blank pages up to row 60 001 print too
            // (XlsxPageGridE2eTest): 50 rows of 14.52pt a page.
            assertThat(pdf.getNumberOfPages()).isEqualTo(1200);

            PDFTextStripper lastPage = new PDFTextStripper();
            lastPage.setStartPage(pdf.getNumberOfPages());
            assertThat(lastPage.getText(pdf).strip()).isEqualTo("Cuối xa");

            String all = text(pdf);
            assertThat(all).contains("Tiêu đề gộp", "Hiện", "Cuối xa");
            assertThat(all).doesNotContain(
                    "Ẩn trong vùng gộp",
                    "Dòng ẩn",
                    "Cột ẩn"
            );
            assertThat(all.indexOf("Tiêu đề gộp"))
                    .isEqualTo(all.lastIndexOf("Tiêu đề gộp"));
        }
    }

    @Test
    void reportsCharactersWithoutGlyphs() throws Exception {
        byte[] source = workbook(workbook -> workbook.createSheet("Glyph")
                .createRow(0)
                .createCell(0)
                .setCellValue("Xin chào 😀"));

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(XlsxRenderer.MISSING_GLYPH_WARNING_CODE);
        assertThat(result.warnings().get(0).message()).contains("U+1F600");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains("Xin chào ?");
        }
    }

    /**
     * A real quotation ended a rich-text cell with eight tabs and failed with
     * "No glyph for U+0009". Excel draws a tab with no advance: Y of "X\tY"
     * lands where Y of "XY" does.
     */
    @Test
    void tabsInCellTextTakeNoRoom() throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Tab");
            sheet.setColumnWidth(0, 40 * 256);

            XSSFFont times = workbook.createFont();
            times.setFontName("Times New Roman");
            XSSFCellStyle style = workbook.createCellStyle();
            style.setFont(times);

            String[] values = {"X\tY", "XY", "Kính gửi\t\t\t\t\t\t\t\t"};

            for (int index = 0; index < values.length; index++) {
                XSSFCell cell = sheet.createRow(index).createCell(0);
                cell.setCellValue(values[index]);
                cell.setCellStyle(style);
            }
        });

        RenderResult result = render(source);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<TextPosition> glyphs = new ArrayList<>();
            new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    glyphs.add(text);
                }
            }.getText(pdf);

            List<TextPosition> ys = glyphs.stream()
                    .filter(glyph -> glyph.getUnicode().equals("Y"))
                    .toList();

            assertThat(ys).hasSize(2);
            assertThat(ys.get(0).getXDirAdj())
                    .isCloseTo(ys.get(1).getXDirAdj(), within(0.01f));
            assertThat(glyphs)
                    .extracting(TextPosition::getUnicode)
                    .doesNotContain("\t", "?");
            assertThat(text(pdf)).contains("Kính gửi");
        }
    }

    /**
     * BACK THẬT THÁNG 4,5.xlsx as Excel prints it: the built-in short date
     * reads "6/4/2026" (POI's m/d/yy gave "6/4/26"), and the zero section of
     * an accounting format, {@code _(* "-"??_)}, prints a bare dash (POI
     * turned the {@code ??} into "- 0").
     */
    @Test
    void shortDatesAndAccountingZerosPrintAsExcelDoes() throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("So");
            sheet.setColumnWidth(0, 20 * 256);
            XSSFCellStyle date = workbook.createCellStyle();
            date.setDataFormat((short) 14);
            XSSFCellStyle accounting = workbook.createCellStyle();
            accounting.setDataFormat(workbook.createDataFormat()
                    .getFormat("_(* #,##0_);_(* \\(#,##0\\);_(* \"-\"??_);_(@_)"));

            XSSFCell day = sheet.createRow(0).createCell(0);
            day.setCellValue(46177);
            day.setCellStyle(date);
            XSSFCell zero = sheet.createRow(1).createCell(0);
            zero.setCellValue(0);
            zero.setCellStyle(accounting);
            XSSFCell amount = sheet.createRow(2).createCell(0);
            amount.setCellValue(700000);
            amount.setCellStyle(accounting);
        });

        RenderResult result = render(source);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            // text() joins the three rows with single spaces.
            assertThat(text(pdf)).contains("6/4/2026 - 700,000");
        }

        assertThat(XlsxRenderer.excelFormat(0, "0.00;-0.00;\"-\"??", 1.0))
                .isEqualTo("0.00;-0.00;\"-\"??");
    }

    /**
     * A column the sheet leaves at its default is 8 digits plus 5 pixels,
     * rounded up to a multiple of 8 pixels (ECMA-376): 64 pixels, 9.140625
     * characters, for Calibri 11. Excel printed such columns of BACK THẬT
     * THÁNG 4,5.xlsx 426 device units wide; 8.66 characters gave 407.
     */
    @Test
    void defaultColumnWidthRoundsToEightPixels() {
        assertThat(XlsxRenderer.defaultColumnCharacters(8, 47.0f)).isEqualTo(9.140625);
        // Times New Roman 12 has 8 pixel digits: 69 pixels round to 72.
        assertThat(XlsxRenderer.defaultColumnCharacters(8, 50.0f)).isEqualTo(9.0);
    }

    @Test
    void workbookWithoutPrintableContentStillProducesValidPdf()
            throws Exception {
        byte[] source = workbook(workbook -> workbook.createSheet("Rong"));

        RenderResult result = render(source);

        assertThat(result.metadata().pageCount()).isEqualTo(1);
        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(XlsxRenderer.NO_CONTENT_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
        }
    }

    private static byte[] workbook(Consumer<XSSFWorkbook> author)
            throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            author.accept(workbook);
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static RenderResult render(byte[] source) throws Exception {
        return render(source, RenderOptions.defaults());
    }

    private static RenderResult render(
            byte[] source,
            RenderOptions options
    ) throws Exception {
        DefaultDocumentRenderer renderer = new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        );

        return renderer.render(RenderRequest.builder(
                        InputDocument.of(source, "input.xlsx")
                )
                .options(options)
                .build());
    }

    private static String text(PDDocument pdf) throws IOException {
        return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
    }
}
