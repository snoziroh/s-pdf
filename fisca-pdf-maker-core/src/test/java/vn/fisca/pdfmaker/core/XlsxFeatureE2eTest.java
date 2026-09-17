package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.pdfbox.util.Matrix;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.FillPatternType;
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
import vn.fisca.pdfmaker.api.exception.RenderException;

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
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class XlsxFeatureE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void usesCachedFormulaValuesAndWarnsWhenCacheIsMissing()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Tinh");
            XSSFRow row = sheet.createRow(0);
            row.createCell(0).setCellValue("Tổng");

            XSSFCell cached = row.createCell(1);
            cached.setCellFormula("40+2");
            cached.getCTCell().setV("42");

            XSSFCell missing = sheet.createRow(1).createCell(1);
            missing.setCellFormula("SUM(B1:B1)");

            if (missing.getCTCell().isSetV()) {
                missing.getCTCell().unsetV();
            }
        });

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(XlsxRenderer.FORMULA_CACHE_WARNING_CODE);
        assertThat(result.warnings().get(0).message()).contains("Tinh!B2");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);
            assertThat(text(pdf)).contains("Tổng", "42");
        }

        assertThatThrownBy(() -> render(
                source,
                RenderOptions.builder().failOnWarnings(true).build()
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining(
                        XlsxRenderer.FORMULA_CACHE_WARNING_CODE
                );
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
            assertThat(pdf.getNumberOfPages()).isEqualTo(2);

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
