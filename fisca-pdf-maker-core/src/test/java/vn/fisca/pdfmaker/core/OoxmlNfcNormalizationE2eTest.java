package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Decomposed Vietnamese text (NFD) is composed before it is drawn.
 *
 * <p>Editors other than Word store "ộ" as three code points. Drawn as
 * stored, each mark becomes a glyph of its own, so the workflow's preview
 * analyzer searching a PDF for a composed {@code {{placeholder}}} finds
 * nothing. Assertions read the glyphs themselves, not the extracted string,
 * because a PDF reader may compose on its own and hide the difference.</p>
 */
class OoxmlNfcNormalizationE2eTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /** "Nguyễn Văn Bộ" with every tone mark and letter mark stored separately. */
    private static final String COMPOSED = "Nguyễn Văn Bộ";
    private static final String DECOMPOSED = Normalizer.normalize(COMPOSED, Normalizer.Form.NFD);

    @Test
    void composesDecomposedDocxText() throws Exception {
        assertThat(DECOMPOSED).isNotEqualTo(COMPOSED);

        RenderResult result = render(docx(
                "<w:p><w:r><w:t>" + DECOMPOSED + "</w:t></w:r></w:p>"
        ), "input.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(drawn(pdf)).isEqualTo(COMPOSED);
        }
    }

    @Test
    void composesALetterWordSplitAcrossTwoRuns() throws Exception {
        // Word may end a run anywhere, here between the base letter of "ễ" and its two marks.
        int split = DECOMPOSED.indexOf(0x0302);
        String head = DECOMPOSED.substring(0, split);
        String tail = DECOMPOSED.substring(split);

        assertThat(Character.getType(tail.charAt(0)))
                .isEqualTo((int) Character.NON_SPACING_MARK);

        RenderResult result = render(docx(
                "<w:p><w:r><w:t xml:space=\"preserve\">" + head + "</w:t></w:r>"
                        + "<w:r><w:t xml:space=\"preserve\">" + tail + "</w:t></w:r></w:p>"
        ), "input.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(drawn(pdf)).isEqualTo(COMPOSED);
        }
    }

    @Test
    void composesADecomposedPlaceholder() throws Exception {
        String placeholder = "{{người_ký}}";
        RenderResult result = render(docx(
                "<w:p><w:r><w:t>"
                        + Normalizer.normalize(placeholder, Normalizer.Form.NFD)
                        + "</w:t></w:r></w:p>"
        ), "input.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(drawn(pdf)).isEqualTo(placeholder);
            assertThat(new PDFTextStripper().getText(pdf)).contains(placeholder);
        }
    }

    @Test
    void composesDecomposedXlsxCellText() throws Exception {
        byte[] workbook;

        try (XSSFWorkbook book = new XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            book.createSheet("Ky").createRow(0).createCell(0).setCellValue(DECOMPOSED);
            book.write(bytes);
            workbook = bytes.toByteArray();
        }

        RenderResult result = render(workbook, "input.xlsx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(drawn(pdf)).isEqualTo(COMPOSED);
        }
    }

    /** The text as drawn: one entry per glyph, unchanged by the extractor. */
    private static String drawn(PDDocument pdf) throws IOException {
        StringBuilder text = new StringBuilder();
        List<TextPosition> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void processTextPosition(TextPosition position) {
                glyphs.add(position);
            }
        };
        stripper.getText(pdf);
        glyphs.forEach(glyph -> text.append(glyph.getUnicode()));
        return text.toString().strip();
    }

    private static RenderResult render(byte[] source, String name) throws Exception {
        DefaultDocumentRenderer renderer = new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        );

        return renderer.render(RenderRequest.builder(
                InputDocument.of(source, name)
        ).build());
    }

    private static byte[] docx(String body) throws IOException {
        String namespaces = " xmlns:w=\""
                + "http://schemas.openxmlformats.org/wordprocessingml/2006/main\"";
        String contentTypes = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">
                <Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>
                <Default Extension="xml" ContentType="application/xml"/>
                <Override PartName="/word/document.xml" ContentType="application/vnd.openxmlformats-officedocument.wordprocessingml.document.main+xml"/>
                </Types>""";
        String rootRels = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">
                <Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="word/document.xml"/>
                </Relationships>""";
        String document = """
                <?xml version="1.0" encoding="UTF-8" standalone="yes"?>
                <w:document%s><w:body>
                %s
                <w:sectPr><w:pgSz w:w="12240" w:h="15840"/>
                <w:pgMar w:top="1440" w:right="1440" w:bottom="1440" w:left="1440"
                         w:header="720" w:footer="720" w:gutter="0"/></w:sectPr>
                </w:body></w:document>""".formatted(namespaces, body);

        Map<String, byte[]> parts = new LinkedHashMap<>();
        parts.put("[Content_Types].xml", contentTypes.getBytes(StandardCharsets.UTF_8));
        parts.put("_rels/.rels", rootRels.getBytes(StandardCharsets.UTF_8));
        parts.put("word/document.xml", document.getBytes(StandardCharsets.UTF_8));

        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream zip = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> part : parts.entrySet()) {
                zip.putNextEntry(new ZipEntry(part.getKey()));
                zip.write(part.getValue());
                zip.closeEntry();
            }
        }

        return bytes.toByteArray();
    }
}
