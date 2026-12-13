package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Characters the run's font lacks are drawn with the first installed font that has them, as Word does: symbols with
 * Segoe UI Symbol or DejaVu Sans, Chinese and Japanese with a CJK font. Scripts that need shaping or right-to-left
 * ordering are never drawn letter by letter; they stay reported as missing.
 */
class GlyphFallbackScriptsE2eTest {

    private static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts");
    /** Debian's fonts-wqy-zenhei: a real TrueType collection with Chinese and Japanese glyphs. */
    private static final Path WQY = Path.of("/usr/share/fonts/truetype/wqy");

    @Test
    void symbolsUseTheBundledFallbackAndRightToLeftScriptsStayMissing() throws Exception {
        FontLibrary library = FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO),
                FontCatalog.empty().addBundledFonts(), null, null, Clock.systemUTC());
        RenderResult result = render(new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS),
                docx("Liberation Serif", "Hộp ☐ mũi tên → và مرحبا"));

        String text = text(result);
        assertThat(text).contains("Hộp ☐ mũi tên → và");
        assertThat(text).doesNotContain("مرحبا");
        assertThat(fontNames(result)).anyMatch(name -> name.contains("DejaVuSans"));
        assertThat(result.warnings()).extracting(RenderWarning::code).contains(DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE);
    }

    @Test
    void chineseAndJapaneseTextIsDrawnWithAnInstalledCollectionFont() throws Exception {
        assumeTrue(Files.isRegularFile(WQY.resolve("wqy-zenhei.ttc")), "fonts-wqy-zenhei is not installed");
        FontLibrary library = FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO), FontCatalog.empty(),
                () -> FontCatalog.scan(List.of(WQY)), null, Clock.systemUTC());

        RenderResult result = render(new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS),
                docx("SimSun", "Hợp đồng 合同 契約書 số 12"));

        String text = text(result);
        assertThat(text).contains("Hợp đồng 合同 契約書 số 12");
        assertThat(fontNames(result)).anyMatch(name -> name.contains("WenQuanYi"));
        assertThat(fontNames(result)).anyMatch(name -> name.contains("NotoSans"));
    }

    @Test
    void pptxRunsUseTheFallbackForCharactersTheirFontLacks() throws Exception {
        assumeTrue(Files.isRegularFile(WQY.resolve("wqy-zenhei.ttc")), "fonts-wqy-zenhei is not installed");
        FontLibrary library = FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO), FontCatalog.empty(),
                () -> FontCatalog.scan(List.of(WQY)), null, Clock.systemUTC());
        byte[] source;

        try (var show = new org.apache.poi.xslf.usermodel.XMLSlideShow(); var output = new ByteArrayOutputStream()) {
            var box = show.createSlide().createTextBox();
            box.setAnchor(new java.awt.geom.Rectangle2D.Double(40, 40, 500, 80));
            box.setText("Báo cáo 报告 第1季度").setFontFamily("Arial");
            show.write(output);
            source = output.toByteArray();
        }

        RenderResult result = new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS)
                .render(RenderRequest.builder(InputDocument.of(source, "scripts.pptx")).build());

        assertThat(text(result)).contains("Báo cáo 报告 第1季度");
        assertThat(fontNames(result)).anyMatch(name -> name.contains("WenQuanYi"));
    }

    @Test
    void xlsxCellsUseTheFallbackForCharactersTheirFontLacks() throws Exception {
        assumeTrue(Files.isRegularFile(WQY.resolve("wqy-zenhei.ttc")), "fonts-wqy-zenhei is not installed");
        FontLibrary library = FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO), FontCatalog.empty(),
                () -> FontCatalog.scan(List.of(WQY)), null, Clock.systemUTC());
        byte[] source;

        try (var book = new org.apache.poi.xssf.usermodel.XSSFWorkbook(); var output = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Bảng");
            sheet.setColumnWidth(0, 40 * 256);
            sheet.createRow(0).createCell(0).setCellValue("Doanh thu 收入 tháng 3");
            book.write(output);
            source = output.toByteArray();
        }

        RenderResult result = new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS)
                .render(RenderRequest.builder(InputDocument.of(source, "scripts.xlsx")).build());

        assertThat(text(result)).contains("Doanh thu 收入 tháng 3");
        assertThat(fontNames(result)).anyMatch(name -> name.contains("WenQuanYi"));
        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE);
    }

    private static RenderResult render(DefaultDocumentRenderer renderer, byte[] source) throws Exception {
        return renderer.render(RenderRequest.builder(InputDocument.of(source, "scripts.docx")).build());
    }

    private static byte[] docx(String family, String value) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            XWPFRun run = document.createParagraph().createRun();
            run.setFontFamily(family);
            run.setText(value);
            document.write(output);
            return output.toByteArray();
        }
    }

    private static String text(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new PDFTextStripper().getText(pdf);
        }
    }

    private static Set<String> fontNames(RenderResult result) throws IOException {
        Set<String> names = new HashSet<>();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            for (PDPage page : pdf.getPages()) {
                for (var name : page.getResources().getFontNames()) {
                    names.add(page.getResources().getFont(name).getName());
                }
            }
        }

        return names;
    }
}
