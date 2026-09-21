package vn.fisca.pdfmaker.core;

import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.wp.usermodel.HeaderFooterType;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class WorkflowTemplateVariantsTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    private static final Map<String, String> VALUES = Map.of(
            "ten_khach_hang", "Công ty Đức Hòa",
            "ngay", "15",
            "ma_hop_dong", "HĐ-01",
            "mst", "0101234567");

    @Test
    void highlightsExactlyThePlaceholderCharactersEvenWhenWordSplitThem() throws Exception {
        byte[] docx = docx();

        byte[] highlighted = WorkflowTemplateVariants.highlight(docx, "t.docx");

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(highlighted))) {
            XWPFParagraph body = document.getParagraphs().getFirst();

            assertThat(body.getText()).isEqualTo("Kính gửi {{ten_khach_hang}}, ngày {{ngay}}.");
            assertThat(highlightMask(body))
                    .isEqualTo("_".repeat(9) + "^".repeat(18) + "_".repeat(7) + "^".repeat(8) + "_");
            assertThat(highlightMask(document.getHeaderList().getFirst().getParagraphs().getFirst()))
                    .isEqualTo("_".repeat(3) + "^".repeat(15));
            assertThat(highlightMask(document.getTables().getFirst().getRow(0).getCell(0).getParagraphs().getFirst()))
                    .isEqualTo("^".repeat(7));
            assertThat(body.getRuns().getFirst().isBold()).as("split runs keep the run format").isTrue();
        }

        assertThat(WorkflowTemplateVariants.codes(highlighted, "t.docx"))
                .containsExactlyInAnyOrderElementsOf(WorkflowTemplateVariants.codes(docx, "t.docx"));
    }

    @Test
    void fillsPlaceholdersSplitAcrossRunsInBodyHeaderAndTables() throws Exception {
        byte[] docx = docx();

        assertThat(WorkflowTemplateVariants.codes(docx, "t.docx"))
                .containsExactlyInAnyOrder("ten_khach_hang", "ngay", "ma_hop_dong", "mst");

        byte[] filled = WorkflowTemplateVariants.fill(docx, "t.docx", VALUES);

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(filled))) {
            assertThat(document.getParagraphs().getFirst().getText()).isEqualTo("Kính gửi Công ty Đức Hòa, ngày 15.");
            assertThat(document.getHeaderList().getFirst().getText().strip()).isEqualTo("Số HĐ-01");
            assertThat(document.getTables().getFirst().getRow(0).getCell(0).getText()).isEqualTo("0101234567");
        }

        assertThat(WorkflowTemplateVariants.codes(filled, "t.docx")).isEmpty();
    }

    @Test
    void highlightsAndFillsXlsxCells() throws Exception {
        byte[] xlsx;

        try (XSSFWorkbook workbook = new XSSFWorkbook(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var row = workbook.createSheet("A").createRow(0);
            row.createCell(0).setCellValue("Kính gửi {{ten_khach_hang}}");
            row.createCell(1).setCellValue("Không có biến");
            workbook.write(bytes);
            xlsx = bytes.toByteArray();
        }

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                WorkflowTemplateVariants.highlight(xlsx, "t.xlsx")))) {
            CellStyle placeholder = workbook.getSheetAt(0).getRow(0).getCell(0).getCellStyle();
            CellStyle plain = workbook.getSheetAt(0).getRow(0).getCell(1).getCellStyle();

            assertThat(placeholder.getFillPattern()).isEqualTo(FillPatternType.SOLID_FOREGROUND);
            assertThat(placeholder.getFillForegroundColor()).isEqualTo(IndexedColors.YELLOW.getIndex());
            assertThat(plain.getFillPattern()).isEqualTo(FillPatternType.NO_FILL);
        }

        try (XSSFWorkbook workbook = new XSSFWorkbook(new ByteArrayInputStream(
                WorkflowTemplateVariants.fill(xlsx, "t.xlsx", VALUES)))) {
            assertThat(workbook.getSheetAt(0).getRow(0).getCell(0).getStringCellValue())
                    .isEqualTo("Kính gửi Công ty Đức Hòa");
        }
    }

    @ParameterizedTest
    @ValueSource(strings = {"docx/DOCX-TPL-001", "docx/DOCX-TPL-002", "docx/DOCX-TPL-003", "docx/DOCX-TPL-004",
            "docx/DOCX-TPL-005", "xlsx/XLSX-TPL-001", "xlsx/XLSX-TPL-002"})
    void variantsOfEveryTemplateFixtureStayRenderable(String fixture) throws Exception {
        String name = fixture.startsWith("docx") ? "input.docx" : "input.xlsx";
        byte[] template = Files.readAllBytes(CORPUS.resolve(fixture).resolve(name));
        List<String> codes = WorkflowTemplateVariants.codes(template, name);

        byte[] highlighted = WorkflowTemplateVariants.highlight(template, name);
        byte[] filled = WorkflowTemplateVariants.fill(template, name, WorkflowTemplateVariants.sampleValues(codes));

        assertThat(codes).isNotEmpty();
        assertThat(WorkflowTemplateVariants.codes(highlighted, name)).containsExactlyElementsOf(codes);
        assertThat(WorkflowTemplateVariants.codes(filled, name)).isEmpty();
        assertThat(PlaceholderBoxes.read(render(highlighted, name))).isNotEmpty();
        assertThat(PlaceholderBoxes.read(render(filled, name))).isEmpty();
    }

    private static byte[] render(byte[] document, String name) throws Exception {
        return FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).bundledFonts(true).build()
                .render(RenderRequest.builder(InputDocument.of(document, name)).build()).output();
    }

    /** Word splits a placeholder over runs when it is typed or formatted in pieces. */
    private static byte[] docx() throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XWPFParagraph paragraph = document.createParagraph();
            XWPFRun first = paragraph.createRun();
            first.setBold(true);
            first.setText("Kính gửi {{ten_");
            paragraph.createRun().setText("khach");
            paragraph.createRun().setText("_hang}}, ngày {{ngay}}.");
            document.createHeader(HeaderFooterType.DEFAULT)
                    .createParagraph().createRun().setText("Số {{ma_hop_dong}}");
            document.createTable(1, 1).getRow(0).getCell(0).getParagraphs().getFirst()
                    .createRun().setText("{{mst}}");
            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** One character per character of the paragraph: {@code ^} highlighted, {@code _} not. */
    private static String highlightMask(XWPFParagraph paragraph) {
        StringBuilder mask = new StringBuilder();

        for (XWPFRun run : paragraph.getRuns()) {
            String text = run.text();
            mask.append((run.isHighlighted() ? "^" : "_").repeat(text.length()));
        }

        return mask.toString();
    }
}
