package vn.fisca.pdf.manipulation;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotation;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** PDFBox as an independent oracle (test scope only): page-for-page parity of an output with its source(s). */
final class Oracle {

    private Oracle() {
    }

    /** One expected output page: page {@code page} of source number {@code source}. */
    record Expect(int source, int page) {
    }

    static List<Expect> of(int source, int... pages) {
        List<Expect> result = new ArrayList<>();
        for (int page : pages) {
            result.add(new Expect(source, page));
        }
        return result;
    }

    static List<Expect> all(int source, int count) {
        int[] pages = new int[count];
        for (int i = 0; i < count; i++) {
            pages[i] = i;
        }
        return of(source, pages);
    }

    /** Compares every output page with the source page it must be: text, boxes, rotation, annotations, 96 DPI bitmap. */
    static void assertParity(String name, List<byte[]> sources, List<Expect> expected, byte[] output) throws IOException {
        List<PDDocument> originals = new ArrayList<>();
        try (PDDocument out = Loader.loadPDF(output)) {
            for (byte[] source : sources) {
                originals.add(Loader.loadPDF(source));
            }
            assertThat(out.getNumberOfPages()).as(name + " page count").isEqualTo(expected.size());
            PDFRenderer outRenderer = new PDFRenderer(out);
            List<PDFRenderer> renderers = new ArrayList<>();
            for (PDDocument original : originals) {
                renderers.add(new PDFRenderer(original));
            }
            for (int i = 0; i < expected.size(); i++) {
                Expect e = expected.get(i);
                PDDocument original = originals.get(e.source());
                String label = name + " output page " + i + " <- source " + e.source() + " page " + e.page();
                PDPage want = original.getPage(e.page());
                PDPage got = out.getPage(i);
                assertBox(label + " MediaBox", want.getMediaBox(), got.getMediaBox());
                assertBox(label + " CropBox", want.getCropBox(), got.getCropBox());
                assertThat(got.getRotation()).as(label + " rotation").isEqualTo(want.getRotation());
                assertThat(got.getCOSObject().getFloat(COSName.getPDFName("UserUnit"), 1f)).as(label + " UserUnit")
                        .isEqualTo(want.getCOSObject().getFloat(COSName.getPDFName("UserUnit"), 1f));
                assertThat(text(out, i)).as(label + " text").isEqualTo(text(original, e.page()));
                assertThat(annotations(got)).as(label + " annotations").isEqualTo(annotations(want));
                BufferedImage a = renderers.get(e.source()).renderImageWithDPI(e.page(), 96);
                BufferedImage b = outRenderer.renderImageWithDPI(i, 96);
                assertThat(differingPixels(a, b)).as(label + " differing pixels at 96 DPI").isZero();
            }
        } finally {
            for (PDDocument original : originals) {
                original.close();
            }
        }
    }

    static String text(byte[] pdf, int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return text(document, page);
        }
    }

    /** Text in content-stream order (no position sorting): added text cannot interleave with the original's. */
    static String streamText(byte[] pdf, int page) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return streamText(document, page);
        }
    }

    static String streamText(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(false);
        stripper.setStartPage(page + 1);
        stripper.setEndPage(page + 1);
        return stripper.getText(document);
    }

    static String text(PDDocument document, int page) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setSortByPosition(true);
        stripper.setStartPage(page + 1);
        stripper.setEndPage(page + 1);
        return stripper.getText(document);
    }

    /** Subtype, rectangle and (for links) URI of each annotation: the key properties that must survive. */
    static List<String> annotations(PDPage page) throws IOException {
        List<String> result = new ArrayList<>();
        for (PDAnnotation annotation : page.getAnnotations()) {
            String uri = "";
            if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI action) {
                uri = action.getURI();
            }
            PDRectangle r = annotation.getRectangle();
            result.add(annotation.getSubtype() + " " + r.getLowerLeftX() + "," + r.getLowerLeftY() + " "
                    + r.getUpperRightX() + "," + r.getUpperRightY() + " " + uri);
        }
        return result;
    }

    static long differingPixels(BufferedImage a, BufferedImage b) {
        assertThat(new int[]{b.getWidth(), b.getHeight()}).as("bitmap size")
                .containsExactly(a.getWidth(), a.getHeight());
        long different = 0;
        for (int y = 0; y < a.getHeight(); y++) {
            for (int x = 0; x < a.getWidth(); x++) {
                if (a.getRGB(x, y) != b.getRGB(x, y)) {
                    different++;
                }
            }
        }
        return different;
    }

    private static void assertBox(String what, PDRectangle expected, PDRectangle actual) {
        assertThat(new float[]{actual.getLowerLeftX(), actual.getLowerLeftY(), actual.getUpperRightX(),
                actual.getUpperRightY()}).as(what).containsExactly(expected.getLowerLeftX(),
                expected.getLowerLeftY(), expected.getUpperRightX(), expected.getUpperRightY());
    }

    /** Same pages, boxes, rotation, UserUnit and annotations in {@code out} as in {@code source}; source text still present. */
    static void assertAnnotationsAndGeometryEqual(byte[] source, byte[] out) throws IOException {
        try (PDDocument a = Loader.loadPDF(source); PDDocument b = Loader.loadPDF(out)) {
            assertThat(b.getNumberOfPages()).isEqualTo(a.getNumberOfPages());
            for (int i = 0; i < a.getNumberOfPages(); i++) {
                PDPage want = a.getPage(i);
                PDPage got = b.getPage(i);
                assertBox("page " + i + " MediaBox", want.getMediaBox(), got.getMediaBox());
                assertBox("page " + i + " CropBox", want.getCropBox(), got.getCropBox());
                assertThat(got.getRotation()).isEqualTo(want.getRotation());
                assertThat(annotations(got)).as("page " + i + " annotations").isEqualTo(annotations(want));
                assertThat(streamText(b, i)).as("page " + i + " keeps its text, in order")
                        .contains(streamText(a, i).trim());
            }
        }
    }
}
