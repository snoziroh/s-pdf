package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** A PNG with alpha keeps its colours and transparency through the fast path. */
class PdfImagesTest {

    @Test
    void pngWithAlphaKeepsColoursAndSoftMask() throws Exception {
        BufferedImage source = new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = {0xFFFF0000, 0x8000FF00, 0x000000FF, 0xFF123456, 0x40ABCDEF, 0xFFFFFFFF};

        for (int index = 0; index < pixels.length; index++) {
            source.setRGB(index % 3, index / 3, pixels[index]);
        }

        byte[] png = png(source);
        byte[] pdf;

        try (PDDocument document = new PDDocument()) {
            PDImageXObject image = PdfImages.create(document, png, "watermark.png");
            PDPage page = new PDPage();
            document.addPage(page);

            try (PDPageContentStream stream = new PDPageContentStream(document, page)) {
                stream.drawImage(image, 10, 10, 30, 20);
            }

            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            document.save(bytes);
            pdf = bytes.toByteArray();
        }

        try (PDDocument document = Loader.loadPDF(pdf)) {
            PDImageXObject image = (PDImageXObject) document.getPage(0).getResources()
                    .getXObject(document.getPage(0).getResources().getXObjectNames().iterator().next());
            BufferedImage colours = image.getImage();
            BufferedImage alpha = image.getSoftMask().getImage();

            for (int index = 0; index < pixels.length; index++) {
                int x = index % 3;
                int y = index / 3;
                int expected = pixels[index];

                assertThat(alpha.getRaster().getSample(x, y, 0)).as("alpha %d", index).isEqualTo(expected >>> 24);

                if ((expected >>> 24) != 0) {
                    assertThat(colours.getRGB(x, y) & 0xFFFFFF).as("rgb %d", index).isEqualTo(expected & 0xFFFFFF);
                }
            }
        }
    }

    @Test
    void opaquePngTakesPdfboxsOwnPath() throws Exception {
        BufferedImage source = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);

        try (PDDocument document = new PDDocument()) {
            PDImageXObject image = PdfImages.create(document, png(source), "logo.png");
            assertThat(image.getSoftMask()).isNull();
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }
}
