package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * C20: the runtime preview workflow-module turns into the document that gets
 * signed. Values are written into the template the way
 * {@code DocxTemplateRenderer} writes them — long, Vietnamese, sometimes with
 * line breaks inside {@code w:t} — in body text, a table cell, the header and
 * the footer. Nothing may be lost, glued together or replaced by '?', and a
 * value long enough to push the rest of the document onto a new page must
 * do so rather than overflow.
 */
class DocxRuntimeValuesE2eTest {

    private static final String LONG_NAME =
            "Công ty Cổ phần Đầu tư và Phát triển Thương mại Quốc tế Hà Nội";
    private static final String ADDRESS =
            "Số 17 ngõ 68 đường Cầu Giấy, phường Quan Hoa, quận Cầu Giấy, thành phố Hà Nội";

    @Test
    void filledValuesAreDrawnWhereverThePlaceholdersWere() throws Exception {
        Map<String, String> values = new LinkedHashMap<>();
        values.put("ten_khach_hang", LONG_NAME);
        values.put("dia_chi", ADDRESS + "\n" + "Chi nhánh: Tầng 5, tòa nhà Diamond Flower");
        values.put("so_hop_dong", "HĐ-2026/0815/FCA");
        values.put("ma_so_thue", "0101234567-001");
        values.put("dieu_khoan", ("Bên A cam kết thanh toán đầy đủ và đúng hạn theo quy định của hợp đồng. ").repeat(80));

        byte[] template = template();
        byte[] filled = WorkflowTemplateVariants.fill(template, "input.docx", values);

        RenderResult plain = render(template);
        RenderResult result = render(filled);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE);

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String text = normalized(new PDFTextStripper().getText(pdf));

            assertThat(text).doesNotContain("{{", "}}", "?");
            assertThat(text).contains(
                    LONG_NAME,
                    ADDRESS + " Chi nhánh: Tầng 5, tòa nhà Diamond Flower",
                    "HĐ-2026/0815/FCA",
                    "0101234567-001",
                    "Bên A cam kết thanh toán đầy đủ");

            // The long clause pushes the signature block onto a later page.
            assertThat(pdf.getNumberOfPages()).isGreaterThan(plain.metadata().pageCount());

            // Header and footer values repeat on every page.
            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String pageText = normalized(stripper.getText(pdf));

                assertThat(pageText).as("page " + page).contains("Số hợp đồng: HĐ-2026/0815/FCA");
                assertThat(pageText).as("page " + page).contains("MST 0101234567-001");
            }

            PDFTextStripper last = new PDFTextStripper();
            last.setStartPage(pdf.getNumberOfPages());
            assertThat(normalized(last.getText(pdf))).contains("ĐẠI DIỆN BÊN A");
        }
    }

    private static String normalized(String text) {
        return text.replaceAll("[\\s\\p{Z}]+", " ");
    }

    private static byte[] template() throws IOException {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            CTSectPr section = document.getDocument().getBody().addNewSectPr();
            XWPFHeaderFooterPolicy policy = new XWPFHeaderFooterPolicy(document, section);
            policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT)
                    .createParagraph().createRun().setText("Số hợp đồng: {{so_hop_dong}}");
            policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT)
                    .createParagraph().createRun().setText("MST {{ma_so_thue}}");

            paragraph(document, "HỢP ĐỒNG CUNG CẤP DỊCH VỤ");
            // Word splits placeholders across runs; the fill must still find them.
            XWPFRun first = document.createParagraph().createRun();
            first.setText("Khách hàng: {{ten_");
            first.getParagraph().createRun().setText("khach_hang}}");

            XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("Địa chỉ");
            table.getRow(0).getCell(1).setText("{{dia_chi}}");
            table.getRow(1).getCell(0).setText("Mã số thuế");
            table.getRow(1).getCell(1).setText("{{ma_so_thue}}");

            paragraph(document, "{{dieu_khoan}}");
            paragraph(document, "ĐẠI DIỆN BÊN A");

            document.write(output);
            return output.toByteArray();
        }
    }

    private static void paragraph(XWPFDocument document, String text) {
        document.createParagraph().createRun().setText(text);
    }

    private static RenderResult render(byte[] source) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();

        return renderer.render(RenderRequest.builder(InputDocument.of(source, "input.docx")).build());
    }
}
