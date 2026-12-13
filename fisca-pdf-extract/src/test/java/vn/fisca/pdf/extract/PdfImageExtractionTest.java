package vn.fisca.pdf.extract;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBoolean;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.PDXObject;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.awt.Color;
import java.awt.GradientPaint;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class PdfImageExtractionTest {

    private static BufferedImage gradient(int w, int h, boolean alpha) {
        BufferedImage image = new BufferedImage(w, h, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = image.createGraphics();
        g.setPaint(new GradientPaint(0, 0, new Color(0, 0, 255, alpha ? 40 : 255), w, h,
                new Color(255, 220, 0, 255)));
        g.fillRect(0, 0, w, h);
        g.setColor(Color.RED);
        g.fillOval(w / 4, h / 4, w / 2, h / 2);
        g.dispose();
        return image;
    }

    private static BufferedImage indexed(int w, int h) {
        byte[] r = {0, (byte) 255, 0, 0};
        byte[] g = {0, 0, (byte) 255, 0};
        byte[] b = {0, 0, 0, (byte) 255};
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_INDEXED,
                new IndexColorModel(2, 4, r, g, b));
        Graphics2D graphics = image.createGraphics();
        graphics.setColor(Color.RED);
        graphics.fillRect(0, 0, w / 2, h);
        graphics.setColor(Color.BLUE);
        graphics.fillRect(w / 2, 0, w / 2, h / 2);
        graphics.dispose();
        return image;
    }

    private static BufferedImage bilevel(int w, int h) {
        BufferedImage image = new BufferedImage(w, h, BufferedImage.TYPE_BYTE_BINARY);
        Graphics2D g = image.createGraphics();
        g.setColor(Color.WHITE);
        g.fillRect(0, 0, w, h);
        g.setColor(Color.BLACK);
        g.drawLine(0, 0, w, h);
        g.fillRect(3, 10, 7, 5);
        g.dispose();
        return image;
    }

    /** A raw (uncompressed-filter-chain) image XObject built by hand. */
    private static PDImageXObject raw(PDDocument doc, int w, int h, int bpc, COSName colorSpace, byte[] data,
                                      boolean stencil, float[] decode) throws IOException {
        COSStream stream = doc.getDocument().createCOSStream();
        try (OutputStream out = stream.createOutputStream(COSName.FLATE_DECODE)) {
            out.write(data);
        }
        stream.setItem(COSName.TYPE, COSName.XOBJECT);
        stream.setItem(COSName.SUBTYPE, COSName.IMAGE);
        stream.setInt(COSName.WIDTH, w);
        stream.setInt(COSName.HEIGHT, h);
        stream.setInt(COSName.BITS_PER_COMPONENT, bpc);
        if (stencil) {
            stream.setItem(COSName.IMAGE_MASK, COSBoolean.TRUE);
        } else {
            stream.setItem(COSName.COLORSPACE, colorSpace);
        }
        if (decode != null) {
            COSArray array = new COSArray();
            for (float v : decode) {
                array.add(new org.apache.pdfbox.cos.COSFloat(v));
            }
            stream.setItem(COSName.DECODE, array);
        }
        return new PDImageXObject(new org.apache.pdfbox.pdmodel.common.PDStream(stream), null);
    }

    private record Drawn(PDImageXObject image, float x, float y, float w, float h) {
    }

    @Test
    void decodedPixelsMatchPdfbox() throws Exception {
        byte[] pdf;
        List<String> names = List.of("jpeg", "rgb+alpha", "indexed", "bilevel", "cmyk", "rgb16");
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            byte[] cmyk = new byte[4 * 4 * 4];
            for (int i = 0; i < 16; i++) {
                cmyk[i * 4] = (byte) (i * 16);
                cmyk[i * 4 + 1] = (byte) (255 - i * 16);
                cmyk[i * 4 + 2] = (byte) (i * 8);
                cmyk[i * 4 + 3] = (byte) (i * 4);
            }
            byte[] rgb16 = new byte[3 * 3 * 2 * 3];
            for (int i = 0; i < rgb16.length; i++) {
                rgb16[i] = (byte) (i * 37);
            }
            List<Drawn> drawn = new ArrayList<>();
            drawn.add(new Drawn(JPEGFactory.createFromImage(doc, gradient(80, 60, false), 0.9f), 50, 600, 160, 120));
            drawn.add(new Drawn(LosslessFactory.createFromImage(doc, gradient(40, 30, true)), 250, 600, 80, 60));
            drawn.add(new Drawn(LosslessFactory.createFromImage(doc, indexed(20, 10)), 50, 450, 100, 50));
            drawn.add(new Drawn(LosslessFactory.createFromImage(doc, bilevel(17, 23)), 200, 450, 34, 46));
            drawn.add(new Drawn(raw(doc, 4, 4, 8, COSName.DEVICECMYK, cmyk, false, null), 300, 450, 40, 40));
            drawn.add(new Drawn(raw(doc, 3, 3, 16, COSName.DEVICERGB, rgb16, false, null), 400, 450, 30, 30));
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                for (Drawn d : drawn) {
                    content.drawImage(d.image(), d.x(), d.y(), d.w(), d.h());
                }
            }
            pdf = TestPdfs.save(doc);
        }
        List<BufferedImage> expected = new ArrayList<>();
        try (PDDocument box = Loader.loadPDF(pdf)) {
            for (COSName name : box.getPage(0).getResources().getXObjectNames()) {
                PDXObject x = box.getPage(0).getResources().getXObject(name);
                expected.add(((PDImageXObject) x).getImage());
            }
        }
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(page.images()).hasSize(6);
            PdfImageDecoder decoder = new PdfImageDecoder(document);
            for (int i = 0; i < 6; i++) {
                ImagePlacement placement = page.images().get(i);
                DecodedImage ours = decoder.decode(placement);
                assertThat(ours).as(names.get(i)).isNotNull();
                if (names.get(i).equals("cmyk")) {
                    // PDFBox converts through an ICC profile; we use the plain DeviceCMYK formula.
                    assertThat(ours.image().getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFF00FF);
                    int k = 15 * 4;
                    int r = Math.round(255 * (1 - 240 / 255f) * (1 - k / 255f));
                    assertThat((ours.image().getRGB(3, 3) >> 16) & 0xFF).isCloseTo(r, within(1));
                    continue;
                }
                assertSimilar(names.get(i), ours.image(), expected.get(i), 3);
            }
            assertThat(decoder.decode(page.images().get(0)).jpeg()).as("jpeg pass-through").isNotNull();
            assertThat(decoder.decode(page.images().get(1)).alpha()).isTrue();
            ImagePlacement jpeg = page.images().get(0);
            assertThat(jpeg.x()).isCloseTo(50, within(0.01));
            assertThat(jpeg.y()).isCloseTo(841.89 - 720, within(0.01));
            assertThat(jpeg.width()).isCloseTo(160, within(0.01));
            assertThat(jpeg.height()).isCloseTo(120, within(0.01));
            assertThat(jpeg.effectiveDpi()).isCloseTo(36, within(0.01));
            assertThat(jpeg.reference()).isNotNull();
        }
    }

    @Test
    void stencilMasksPaintTheFillColourAndInlineImagesDecode() throws Exception {
        byte[] pdf;
        try (PDDocument doc = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            PDImageXObject mask = raw(doc, 8, 2, 1, null, new byte[]{(byte) 0x0F, (byte) 0xF0}, true, null);
            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                content.setNonStrokingColor(new Color(10, 200, 30));
                content.drawImage(mask, 100, 100, 80, 20);
                content.appendRawCommands("q 80 0 0 80 100 300 cm BI /W 2 /H 2 /CS /G /BPC 8 /F /AHx ID 00FFFF00> EI Q\n");
                content.appendRawCommands(
                        "q 30 0 0 10 300 300 cm BI /W 3 /H 1 /CS /RGB /BPC 8 /F [/AHx /Fl] ID "
                                + hexFlate(new byte[]{(byte) 255, 0, 0, 0, (byte) 255, 0, 0, 0, (byte) 255})
                                + "> EI Q\n");
            }
            pdf = TestPdfs.save(doc);
        }
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            PageContent page = new PdfContentExtractor(document).page(0);
            assertThat(page.images()).hasSize(3);
            PdfImageDecoder decoder = new PdfImageDecoder(document);
            BufferedImage stencil = decoder.decode(page.images().get(0)).image();
            assertThat(stencil.getRGB(0, 0)).isEqualTo(0xFF0AC81E); // bit 0 paints
            assertThat(stencil.getRGB(7, 0) >>> 24).isZero();       // bit 1 is transparent
            assertThat(stencil.getRGB(0, 1) >>> 24).isZero();
            assertThat(stencil.getRGB(7, 1)).isEqualTo(0xFF0AC81E);
            BufferedImage gray = decoder.decode(page.images().get(1)).image();
            assertThat(gray.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0x000000);
            assertThat(gray.getRGB(1, 0) & 0xFFFFFF).isEqualTo(0xFFFFFF);
            assertThat(gray.getRGB(0, 1) & 0xFFFFFF).isEqualTo(0xFFFFFF);
            BufferedImage rgb = decoder.decode(page.images().get(2)).image();
            assertThat(rgb.getRGB(0, 0) & 0xFFFFFF).isEqualTo(0xFF0000);
            assertThat(rgb.getRGB(1, 0) & 0xFFFFFF).isEqualTo(0x00FF00);
            assertThat(rgb.getRGB(2, 0) & 0xFFFFFF).isEqualTo(0x0000FF);
            assertThat(page.images().get(1).inline()).isNotNull();
        }
    }

    private static String hexFlate(byte[] data) {
        java.util.zip.Deflater deflater = new java.util.zip.Deflater();
        deflater.setInput(data);
        deflater.finish();
        byte[] buffer = new byte[256];
        int length = deflater.deflate(buffer);
        StringBuilder hex = new StringBuilder();
        for (int i = 0; i < length; i++) {
            hex.append(String.format("%02X", buffer[i] & 0xFF));
        }
        return hex.toString();
    }

    private static void assertSimilar(String name, BufferedImage ours, BufferedImage theirs, int tolerance) {
        assertThat(ours.getWidth()).as(name + " width").isEqualTo(theirs.getWidth());
        assertThat(ours.getHeight()).as(name + " height").isEqualTo(theirs.getHeight());
        boolean alpha = theirs.getColorModel().hasAlpha();
        for (int y = 0; y < ours.getHeight(); y++) {
            for (int x = 0; x < ours.getWidth(); x++) {
                int a = ours.getRGB(x, y);
                int b = theirs.getRGB(x, y);
                for (int shift = alpha ? 24 : 16; shift >= 0; shift -= 8) {
                    int ca = (a >> shift) & 0xFF;
                    int cb = (b >> shift) & 0xFF;
                    assertThat(Math.abs(ca - cb)).as(name + " pixel " + x + "," + y + " channel " + shift)
                            .isLessThanOrEqualTo(tolerance);
                }
            }
        }
    }
}
