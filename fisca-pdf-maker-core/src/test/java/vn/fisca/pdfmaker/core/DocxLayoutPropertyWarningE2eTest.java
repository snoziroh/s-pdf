package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.function.UnaryOperator;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Section and paragraph layout properties the renderer does not apply are
 * reported instead of silently changing the page, while all text stays.
 */
class DocxLayoutPropertyWarningE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");

    private static final String SECTION_END = "</w:body>";

    @Test
    void reportsColumnsPageBordersLineNumbersAndVerticalSection() throws Exception {
        RenderResult result = render(document(xml -> xml.replace(SECTION_END, """
                <w:sectPr>
                  <w:pgSz w:w="11906" w:h="16838"/>
                  <w:pgMar w:top="1134" w:right="1134" w:bottom="1134" w:left="1134"
                           w:header="720" w:footer="720" w:gutter="0"/>
                  <w:pgBorders w:offsetFrom="page">
                    <w:top w:val="single" w:sz="4" w:space="24" w:color="auto"/>
                  </w:pgBorders>
                  <w:lnNumType w:countBy="1"/>
                  <w:cols w:num="2" w:space="720" w:equalWidth="0">
                    <w:col w:w="3000" w:space="720"/>
                    <w:col w:w="5918"/>
                  </w:cols>
                  <w:textDirection w:val="tbRl"/>
                </w:sectPr>
                """ + SECTION_END)));

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactlyInAnyOrder(
                        DocxUnsupportedFeatureDetector.COLUMNS_WARNING_CODE,
                        DocxUnsupportedFeatureDetector.PAGE_BORDERS_WARNING_CODE,
                        DocxUnsupportedFeatureDetector.LINE_NUMBERS_WARNING_CODE,
                        DocxUnsupportedFeatureDetector.VERTICAL_TEXT_WARNING_CODE
                );
        assertThat(result.warnings())
                .extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("DOCX section 1 has 2 text columns"));
        assertThat(text(result)).contains("Đoạn một của hợp đồng", "Ô bảng dọc");
    }

    @Test
    void reportsFramedParagraphAndVerticalTableCell() throws Exception {
        RenderResult result = render(document(xml -> xml
                .replaceFirst("<w:p>", "<w:p><w:pPr><w:framePr w:dropCap=\"drop\" w:lines=\"3\"/></w:pPr>")
                .replace("<w:tcPr>", "<w:tcPr><w:textDirection w:val=\"btLr\"/>")));

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactlyInAnyOrder(
                        DocxUnsupportedFeatureDetector.FRAME_WARNING_CODE,
                        DocxUnsupportedFeatureDetector.VERTICAL_TEXT_WARNING_CODE
                );
        assertThat(result.warnings())
                .extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("body paragraph 1")
                        && message.contains("drop cap"))
                .anyMatch(message -> message.contains("body table 1 row 1 cell 1")
                        && message.contains("vertical text"));
        assertThat(text(result)).contains("Đoạn một của hợp đồng", "Ô bảng dọc");
    }

    @Test
    void ignoresSingleColumnDisabledLineNumbersAndHorizontalText() throws Exception {
        RenderResult result = render(document(xml -> xml
                .replace("<w:tcPr>", "<w:tcPr><w:textDirection w:val=\"lrTb\"/>")
                .replace(SECTION_END, """
                        <w:sectPr>
                          <w:pgBorders/>
                          <w:lnNumType w:countBy="0"/>
                          <w:cols w:num="1"/>
                          <w:textDirection w:val="lrTb"/>
                        </w:sectPr>
                        """ + SECTION_END)));

        assertThat(result.warnings()).isEmpty();
    }

    private static byte[] document(UnaryOperator<String> documentXml) throws IOException {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("Đoạn một của hợp đồng");
            XWPFTable table = document.createTable(1, 1);
            table.getRow(0).getCell(0).getCTTc().addNewTcPr();
            table.getRow(0).getCell(0).setText("Ô bảng dọc");
            document.write(output);
            source = output.toByteArray();
        }

        // Expand an empty <w:tcPr/> so tests can insert cell properties into it.
        return rewrite(source, xml -> documentXml.apply(xml.replaceAll("<w:tcPr\\s*/>", "<w:tcPr></w:tcPr>")));
    }

    private static byte[] rewrite(byte[] source, UnaryOperator<String> documentXml) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(source));
             ZipOutputStream out = new ZipOutputStream(output)) {
            ZipEntry entry;

            while ((entry = in.getNextEntry()) != null) {
                byte[] content = in.readAllBytes();

                if (entry.getName().equals("word/document.xml")) {
                    content = documentXml.apply(new String(content, StandardCharsets.UTF_8))
                            .getBytes(StandardCharsets.UTF_8);
                }

                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(content);
                out.closeEntry();
            }
        }

        return output.toByteArray();
    }

    private static RenderResult render(byte[] source) throws Exception {
        return new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS))
                .render(RenderRequest.builder(InputDocument.of(source, "layout.docx")).build());
    }

    private static String text(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
        }
    }
}
