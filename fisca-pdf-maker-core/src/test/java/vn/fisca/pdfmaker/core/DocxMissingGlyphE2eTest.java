package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DocxMissingGlyphE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void replacesCharactersWithoutGlyphsInsteadOfFailing()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Xin chào 😀 kết thúc");

            XWPFTable table = document.createTable(1, 1);
            table.getRow(0).getCell(0).setText("Ô có chữ 并 lạ");

            CTSectPr section =
                    document.getDocument().getBody().isSetSectPr()
                            ? document.getDocument().getBody().getSectPr()
                            : document.getDocument().getBody().addNewSectPr();

            new XWPFHeaderFooterPolicy(document, section)
                    .createHeader(XWPFHeaderFooterPolicy.DEFAULT)
                    .createParagraph()
                    .createRun()
                    .setText("Đầu trang 😀");

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "missing-glyphs.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DefaultDocumentRenderer.MISSING_GLYPH_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("2 character(s)", "U+5E76", "U+1F600");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(1);

            assertThat(text(pdf)).contains(
                    "Đầu trang ?",
                    "Xin chào ? kết thúc",
                    "Ô có chữ ? lạ"
            );
        }
    }

    @Test
    void rendersNonBreakingHyphenAndCarriageReturn()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("SPECIAL_PLACEHOLDER");

            document.write(output);
            source = output.toByteArray();
        }

        source = rewriteDocumentXml(
                source,
                "<w:t>SPECIAL_PLACEHOLDER</w:t>",
                "<w:t>Mã</w:t><w:noBreakHyphen/><w:t>01</w:t>"
                        + "<w:cr/><w:t>Dòng mới</w:t>"
        );

        RenderResult result = render(source, "special-run-content.docx");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String raw = new PDFTextStripper().getText(pdf);

            assertThat(raw).contains("Mã-01");
            assertThat(raw.indexOf("Dòng mới"))
                    .isGreaterThan(raw.indexOf("Mã-01"));
            assertThat(raw.substring(
                    raw.indexOf("Mã-01"),
                    raw.indexOf("Dòng mới")
            )).contains("\n");
        }
    }

    private byte[] rewriteDocumentXml(
            byte[] docx,
            String target,
            String replacement
    ) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (ZipInputStream input =
                     new ZipInputStream(new ByteArrayInputStream(docx));
             ZipOutputStream zip = new ZipOutputStream(output)) {
            ZipEntry entry;

            while ((entry = input.getNextEntry()) != null) {
                byte[] content = input.readAllBytes();

                if (entry.getName().equals("word/document.xml")) {
                    String xml = new String(
                            content,
                            StandardCharsets.UTF_8
                    );

                    assertThat(xml).contains(target);

                    content = xml.replace(target, replacement)
                            .getBytes(StandardCharsets.UTF_8);
                }

                zip.putNextEntry(new ZipEntry(entry.getName()));
                zip.write(content);
                zip.closeEntry();
            }
        }

        return output.toByteArray();
    }

    private RenderResult render(
            byte[] source,
            String fileName
    ) throws Exception {
        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve("fonts/NotoSans-Regular.ttf")
        );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(source, fileName)
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        return result;
    }

    private String text(PDDocument pdf) throws IOException {
        return new PDFTextStripper()
                .getText(pdf)
                .replaceAll("\\s+", " ")
                .trim();
    }
}
