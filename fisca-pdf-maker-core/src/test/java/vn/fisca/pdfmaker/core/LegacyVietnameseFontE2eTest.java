package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Documents typed in pre-Unicode Vietnamese fonts (.VnTime with TCVN3, VNI-Times with VNI) store the bytes the old font
 * draws. The PDF must show the Vietnamese text, drawn in the matching Unicode family, not the Latin-1 letters those
 * bytes are elsewhere.
 */
class LegacyVietnameseFontE2eTest {

    private static final String TCVN3 = "Céng hoµ x· héi chñ nghÜa ViÖt Nam";
    private static final String VNI = "Ñoäc laäp - Töï do - Haïnh phuùc";

    @TempDir
    Path temp;

    @Test
    void docxRunsInLegacyFontsAreDrawnAsUnicode() throws Exception {
        String text = text(docx(), "legacy.docx");

        assertThat(text).contains("Cộng hoà xã hội chủ nghĩa Việt Nam")
                .contains("Độc lập - Tự do - Hạnh phúc")
                .contains("CỘNG HOÀ XÃ HỘI")
                .contains("Văn bản đã chuyển sang Unicode");
    }

    @Test
    void xlsxCellsInLegacyFontsAreDrawnAsUnicode() throws Exception {
        String text = text(xlsx(), "legacy.xlsx");

        assertThat(text).contains("Cộng hoà xã hội chủ nghĩa Việt Nam").contains("Độc lập - Tự do - Hạnh phúc");
    }

    @Test
    void pptxRunsInLegacyFontsAreDrawnAsUnicode() throws Exception {
        String text = text(pptx(), "legacy.pptx");

        assertThat(text).contains("Cộng hoà xã hội chủ nghĩa Việt Nam").contains("Độc lập - Tự do - Hạnh phúc");
    }

    private String text(byte[] document, String name) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .fontDirectories(List.of())
                .fontCacheDirectory(temp.resolve("cache"))
                .build();
        byte[] pdf = renderer.render(RenderRequest.builder(InputDocument.of(document, name)).build()).output();

        try (PDDocument loaded = Loader.loadPDF(pdf)) {
            String fonts = loaded.getPage(0).getResources().getFontNames().toString();
            assertThat(fonts).isNotEmpty();
            return new PDFTextStripper().getText(loaded);
        }
    }

    private static byte[] docx() throws IOException {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            run(document, ".VnTime", TCVN3);
            run(document, "VNI-Times", VNI);
            run(document, ".VnTimeH", "céng hoµ x· héi");
            // Converted earlier with the old font name left in place: kept as it is.
            run(document, ".VnTime", "Văn bản đã chuyển sang Unicode");
            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static void run(XWPFDocument document, String family, String text) {
        XWPFRun run = document.createParagraph().createRun();
        run.setFontFamily(family);
        run.setText(text);
    }

    private static byte[] xlsx() throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var sheet = workbook.createSheet("Sheet1");
            sheet.setColumnWidth(0, 16_000);
            cell(workbook, sheet.createRow(0).createCell(0), ".VnTime", TCVN3);
            cell(workbook, sheet.createRow(1).createCell(0), "VNI-Times", VNI);
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static void cell(XSSFWorkbook workbook, XSSFCell cell, String family, String text) {
        XSSFFont font = workbook.createFont();
        font.setFontName(family);
        XSSFCellStyle style = workbook.createCellStyle();
        style.setFont(font);
        cell.setCellValue(text);
        cell.setCellStyle(style);
    }

    private static byte[] pptx() throws IOException {
        try (XMLSlideShow slides = new XMLSlideShow();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XSLFTextBox box = slides.createSlide().createTextBox();
            box.setAnchor(new Rectangle2D.Double(40, 40, 640, 160));
            XSLFTextRun first = box.addNewTextParagraph().addNewTextRun();
            first.setText(TCVN3);
            first.setFontFamily(".VnTime");
            XSLFTextRun second = box.addNewTextParagraph().addNewTextRun();
            second.setText(VNI);
            second.setFontFamily("VNI-Times");
            slides.write(bytes);
            return bytes.toByteArray();
        }
    }
}
