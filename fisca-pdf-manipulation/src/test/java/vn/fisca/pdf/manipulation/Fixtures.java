package vn.fisca.pdf.manipulation;

import org.apache.pdfbox.pdfwriter.compress.CompressParameters;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentInformation;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

/** Inputs for the manipulation tests: Fisca output, PDFBox-backend output, frozen baselines and modern PDFBox files. */
final class Fixtures {

    static final Path FIXTURES = Path.of("..", "fixtures");
    static final Path CORPUS = FIXTURES.resolve("corpus");
    static final Path BASELINE = FIXTURES.resolve("backend-baseline");

    private Fixtures() {
    }

    static byte[] office(PdfBackendType backend, String fixture, String fileName) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(backend).systemFonts(false).downloadFonts(false).build();
        return renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(fixture)), fileName)).build()).output();
    }

    static byte[] frozen(String relative) throws IOException {
        return Files.readAllBytes(BASELINE.resolve(relative));
    }

    /**
     * A four-page PDFBox file exercising what must survive a raw copy: text in a standard font, a DCT (JPEG) image,
     * constant-alpha transparency with a /Group, a URI link and an internal GoTo link, an inline image, rotation, a
     * CropBox and a /UserUnit. {@code compressed} gives object streams plus a cross-reference stream.
     */
    static byte[] pdfboxFeatures(boolean compressed) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDDocumentInformation info = document.getDocumentInformation();
            info.setTitle("Features");
            info.setAuthor("Fisca test");
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDPage first = new PDPage(PDRectangle.A4);
            PDPage second = new PDPage(PDRectangle.LETTER);
            second.setRotation(90);
            second.setCropBox(new PDRectangle(20, 20, 400, 500));
            PDPage third = new PDPage(new PDRectangle(300, 200));
            third.setRotation(270);
            third.getCOSObject().setFloat(COSName.getPDFName("UserUnit"), 2f);
            PDPage fourth = new PDPage(PDRectangle.A5);
            document.addPage(first);
            document.addPage(second);
            document.addPage(third);
            document.addPage(fourth);

            try (PDPageContentStream content = new PDPageContentStream(document, first)) {
                text(content, font, "Page one: Xin chao", 72, 700);
                content.setNonStrokingColor(Color.RED);
                content.addRect(72, 500, 200, 100);
                content.fill();
            }
            BufferedImage picture = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = picture.createGraphics();
            g.setPaint(new java.awt.GradientPaint(0, 0, Color.BLUE, 64, 64, Color.YELLOW));
            g.fillRect(0, 0, 64, 64);
            g.dispose();
            PDImageXObject jpeg = JPEGFactory.createFromImage(document, picture);
            try (PDPageContentStream content = new PDPageContentStream(document, second)) {
                text(content, font, "Page two: JPEG image", 72, 700);
                content.drawImage(jpeg, 100, 300, 128, 128);
            }
            PDExtendedGraphicsState alpha = new PDExtendedGraphicsState();
            alpha.setNonStrokingAlphaConstant(0.4f);
            try (PDPageContentStream content = new PDPageContentStream(document, third)) {
                content.setGraphicsStateParameters(alpha);
                content.setNonStrokingColor(Color.GREEN);
                content.addRect(20, 20, 200, 120);
                content.fill();
                content.setNonStrokingColor(Color.BLUE);
                content.addRect(100, 60, 160, 100);
                content.fill();
                text(content, font, "Page three: alpha", 30, 170);
            }
            third.getCOSObject().setItem(COSName.GROUP, transparencyGroup());
            PDAnnotationLink uri = new PDAnnotationLink();
            uri.setRectangle(new PDRectangle(30, 160, 150, 30));
            PDActionURI action = new PDActionURI();
            action.setURI("https://example.com/fisca");
            uri.setAction(action);
            PDAnnotationLink internal = new PDAnnotationLink();
            internal.setRectangle(new PDRectangle(30, 10, 100, 20));
            PDActionGoTo goTo = new PDActionGoTo();
            PDPageFitDestination destination = new PDPageFitDestination();
            destination.setPage(first);
            goTo.setDestination(destination);
            internal.setAction(goTo);
            third.getAnnotations().add(uri);
            third.getAnnotations().add(internal);
            try (PDPageContentStream content = new PDPageContentStream(document, fourth)) {
                text(content, font, "Page four: inline image", 40, 500);
                content.appendRawCommands("q 80 0 0 80 100 300 cm BI /W 2 /H 2 /CS /G /BPC 8 /F /AHx ID 00FFFF00> EI Q\n");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out, compressed ? CompressParameters.DEFAULT_COMPRESSION : CompressParameters.NO_COMPRESSION);
            return out.toByteArray();
        }
    }

    private static org.apache.pdfbox.cos.COSDictionary transparencyGroup() {
        org.apache.pdfbox.cos.COSDictionary group = new org.apache.pdfbox.cos.COSDictionary();
        group.setItem(COSName.S, COSName.TRANSPARENCY);
        group.setItem(COSName.CS, COSName.DEVICERGB);
        return group;
    }

    private static void text(PDPageContentStream content, PDType1Font font, String text, float x, float y)
            throws IOException {
        content.setNonStrokingColor(Color.BLACK);
        content.beginText();
        content.setFont(font, 14);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    /** A PDFBox file of {@code pages} pages each reading "Label n" plus a distinct rectangle. */
    static byte[] pdfboxLabelled(String label, int pages) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage(PDRectangle.A6);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    text(content, font, label + " " + (i + 1), 20, 380);
                    content.setNonStrokingColor(new Color((i * 40) % 256, 80, 160));
                    content.addRect(20, 100, 30 + i * 12, 60);
                    content.fill();
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }
}
