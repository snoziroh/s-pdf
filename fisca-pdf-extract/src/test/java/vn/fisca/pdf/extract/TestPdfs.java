package vn.fisca.pdf.extract;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;

/** Test inputs built with PDFBox and Fisca, and PDFBox as a text oracle (test scope only). */
final class TestPdfs {

    static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    static final Path FONTS = CORPUS.resolve("fonts");

    static final String VIETNAMESE = "Cộng hòa xã hội chủ nghĩa Việt Nam: chữ ký số được xác thực.";

    private TestPdfs() {
    }

    interface PageWriter {
        void write(PDDocument document, PDPage page, PDPageContentStream content) throws IOException;
    }

    static byte[] onePage(PDRectangle size, int rotation, PageWriter writer) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(size);
            page.setRotation(rotation);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                writer.write(document, page, content);
            }
            return save(document);
        }
    }

    static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    static PDType0Font noto(PDDocument document, String style) throws IOException {
        return PDType0Font.load(document, FONTS.resolve("NotoSans-" + style + ".ttf").toFile());
    }

    static PDType1Font helvetica() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }

    static void text(PDPageContentStream content, PDFont font, float size, float x, float y, String text)
            throws IOException {
        content.beginText();
        content.setFont(font, size);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    static void text(PDPageContentStream content, PDFont font, float size, Color color, float x, float y,
                     String text) throws IOException {
        content.setNonStrokingColor(color);
        text(content, font, size, x, y, text);
        content.setNonStrokingColor(Color.BLACK);
    }

    /** A form XObject holding one line of Helvetica text, to be drawn with {@code Do}. */
    static PDFormXObject form(PDDocument document, String text) throws IOException {
        org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream form =
                new org.apache.pdfbox.pdmodel.interactive.annotation.PDAppearanceStream(document);
        form.setBBox(new PDRectangle(0, 0, 300, 50));
        form.setResources(new PDResources());
        try (PDPageContentStream content = new PDPageContentStream(document, form)) {
            text(content, helvetica(), 12, 0, 10, text);
        }
        return form;
    }

    static byte[] office(String relative, String fileName) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(false)
                .downloadFonts(false).build();
        return renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(relative)), fileName)).build()).output();
    }

    static String pdfboxText(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setSortByPosition(true);
            return stripper.getText(document);
        }
    }

    /** Letters and digits only, NFC, for order-insensitive comparison of extracted text. */
    static String letters(String text) {
        StringBuilder out = new StringBuilder();
        Normalizer.normalize(text, Normalizer.Form.NFC).codePoints()
                .filter(Character::isLetterOrDigit)
                .forEach(out::appendCodePoint);
        return out.toString();
    }

    static COSName name(String value) {
        return COSName.getPDFName(value);
    }
}
