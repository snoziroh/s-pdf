package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

class DocxUnsupportedContentWarningE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    private static final String DOCUMENT_PART = "word/document.xml";

    @Test
    void floatingImageIsRenderedInlineWithWarning()
            throws Exception {
        byte[] source = rewriteDocumentXml(
                documentWithBodyImage(),
                xml -> xml
                        .replace("<wp:inline", "<wp:anchor")
                        .replace("</wp:inline>", "</wp:anchor>")
        );

        RenderResult result = render(source, "floating-image.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .FLOATING_IMAGE_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body paragraph 2", "1 floating image");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(imageCount(pdf.getPage(0))).isEqualTo(1);
            assertThat(text(pdf)).contains(
                    "Trước ảnh nổi",
                    "Sau ảnh nổi"
            );
        }
    }

    @Test
    void chartLikeDrawingIsReportedAndSurroundingTextKept()
            throws Exception {
        byte[] source = rewriteDocumentXml(
                documentWithPlaceholder("CHART_PLACEHOLDER"),
                xml -> replaceRun(
                        xml,
                        "CHART_PLACEHOLDER",
                        "<w:r><w:drawing>"
                                + "<wp:inline xmlns:wp=\"http://schemas."
                                + "openxmlformats.org/drawingml/2006/"
                                + "wordprocessingDrawing\">"
                                + "<wp:extent cx=\"914400\" cy=\"914400\"/>"
                                + "<a:graphic xmlns:a=\"http://schemas."
                                + "openxmlformats.org/drawingml/2006/main\">"
                                + "<a:graphicData uri=\"http://schemas."
                                + "openxmlformats.org/drawingml/2006/chart\"/>"
                                + "</a:graphic></wp:inline>"
                                + "</w:drawing></w:r>"
                )
        );

        RenderResult result = render(source, "chart-drawing.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .UNSUPPORTED_DRAWING_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body paragraph 1", "1 drawing object");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains(
                    "Đoạn trước",
                    "Đoạn sau"
            );
        }
    }

    @Test
    void trackedChangesAreShownAsAcceptedWithWarning()
            throws Exception {
        byte[] source = rewriteDocumentXml(
                documentWithPlaceholder("TRACK_PLACEHOLDER"),
                xml -> replaceRun(
                        xml,
                        "TRACK_PLACEHOLDER",
                        "<w:ins w:id=\"1\" w:author=\"Fisca\">"
                                + "<w:r><w:t xml:space=\"preserve\">"
                                + "Chữ được chèn </w:t></w:r></w:ins>"
                                + "<w:del w:id=\"2\" w:author=\"Fisca\">"
                                + "<w:r><w:delText>Chữ bị xóa</w:delText>"
                                + "</w:r></w:del>"
                                + "<w:moveFrom w:id=\"3\" w:author=\"Fisca\">"
                                + "<w:r><w:t>Chữ đã chuyển đi</w:t></w:r>"
                                + "</w:moveFrom>"
                )
        );

        RenderResult result = render(source, "tracked-changes.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .TRACKED_CHANGES_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body paragraph 1", "3 tracked change");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf))
                    .contains("Đoạn trước", "Chữ được chèn", "Đoạn sau")
                    .doesNotContain("Chữ bị xóa", "Chữ đã chuyển đi");
        }
    }

    @Test
    void footnoteReferenceIsReported()
            throws Exception {
        byte[] source = rewriteDocumentXml(
                documentWithPlaceholder("NOTE_PLACEHOLDER"),
                xml -> replaceRun(
                        xml,
                        "NOTE_PLACEHOLDER",
                        "<w:r><w:footnoteReference w:id=\"1\"/></w:r>"
                )
        );

        RenderResult result = render(source, "footnote.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector.NOTES_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body paragraph 1");
    }

    @Test
    void tableCellImageIsReportedAndCellTextKept()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFTable table = document.createTable(1, 2);

            XWPFParagraph imageParagraph =
                    table.getRow(0).getCell(0).getParagraphs().get(0);

            imageParagraph.createRun().setText("Ảnh trong ô");
            addPicture(imageParagraph.createRun());

            table.getRow(0).getCell(1).setText("Ô bên cạnh");

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "cell-image.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .TABLE_CELL_IMAGE_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("body table 1 row 1 cell 1", "1 image");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains(
                    "Ảnh trong ô",
                    "Ô bên cạnh"
            );
        }
    }

    @Test
    void headerImageIsReported()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Nội dung có logo đầu trang");

            CTSectPr section =
                    document.getDocument().getBody().isSetSectPr()
                            ? document.getDocument().getBody().getSectPr()
                            : document.getDocument().getBody().addNewSectPr();

            XWPFParagraph headerParagraph =
                    new XWPFHeaderFooterPolicy(document, section)
                            .createHeader(XWPFHeaderFooterPolicy.DEFAULT)
                            .createParagraph();

            headerParagraph.createRun().setText("Tiêu đề có logo");
            addPicture(headerParagraph.createRun());

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "header-image.docx");

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .HEADER_FOOTER_DRAWING_WARNING_CODE
                );

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(text(pdf)).contains(
                    "Tiêu đề có logo",
                    "Nội dung có logo đầu trang"
            );
        }
    }

    private byte[] documentWithBodyImage() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            document.createParagraph()
                    .createRun()
                    .setText("Trước ảnh nổi");

            addPicture(document.createParagraph().createRun());

            document.createParagraph()
                    .createRun()
                    .setText("Sau ảnh nổi");

            document.write(output);
            return output.toByteArray();
        }
    }

    /**
     * Creates a paragraph "Đoạn trước" + placeholder run + "Đoạn sau".
     */
    private byte[] documentWithPlaceholder(String placeholder)
            throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFParagraph paragraph = document.createParagraph();

            paragraph.createRun().setText("Đoạn trước ");
            paragraph.createRun().setText(placeholder);
            paragraph.createRun().setText(" Đoạn sau");

            document.write(output);
            return output.toByteArray();
        }
    }

    private void addPicture(XWPFRun run) throws Exception {
        try (ByteArrayInputStream input =
                     new ByteArrayInputStream(createPng())) {
            run.addPicture(
                    input,
                    Document.PICTURE_TYPE_PNG,
                    "test.png",
                    Units.toEMU(40.0),
                    Units.toEMU(20.0)
            );
        }
    }

    private byte[] createPng() throws IOException {
        BufferedImage image = new BufferedImage(
                2,
                1,
                BufferedImage.TYPE_INT_RGB
        );

        image.setRGB(0, 0, 0x1976D2);
        image.setRGB(1, 0, 0xD32F2F);

        try (ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(image, "png", output)).isTrue();
            return output.toByteArray();
        }
    }

    /**
     * Replaces the whole w:r element that contains the placeholder text.
     */
    private String replaceRun(
            String xml,
            String placeholder,
            String replacement
    ) {
        Pattern run = Pattern.compile(
                "<w:r>(?:(?!</w:r>).)*?"
                        + Pattern.quote(placeholder)
                        + "(?:(?!</w:r>).)*?</w:r>",
                Pattern.DOTALL
        );

        Matcher matcher = run.matcher(xml);

        assertThat(matcher.find())
                .as("placeholder run %s", placeholder)
                .isTrue();

        return matcher.replaceFirst(
                Matcher.quoteReplacement(replacement)
        );
    }

    private byte[] rewriteDocumentXml(
            byte[] docx,
            java.util.function.UnaryOperator<String> rewrite
    ) throws IOException {
        ByteArrayOutputStream output = new ByteArrayOutputStream();

        try (ZipInputStream input =
                     new ZipInputStream(new ByteArrayInputStream(docx));
             ZipOutputStream zip = new ZipOutputStream(output)) {
            ZipEntry entry;

            while ((entry = input.getNextEntry()) != null) {
                byte[] content = input.readAllBytes();

                if (entry.getName().equals(DOCUMENT_PART)) {
                    content = rewrite
                            .apply(new String(
                                    content,
                                    StandardCharsets.UTF_8
                            ))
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

    private int imageCount(PDPage page) throws IOException {
        PDResources resources = page.getResources();
        int count = 0;

        for (COSName name : resources.getXObjectNames()) {
            if (resources.getXObject(name)
                    instanceof PDImageXObject) {
                count++;
            }
        }

        return count;
    }
}
