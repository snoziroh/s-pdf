package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

/** The shared picture path: a PNG with alpha keeps its colours and a soft mask on both backends. */
class RenderImagesTest {

    @Test
    void pngWithAlphaKeepsColoursAndSoftMaskOnBothBackends() throws Exception {
        BufferedImage source = new BufferedImage(3, 2, BufferedImage.TYPE_INT_ARGB);
        int[] pixels = {0xFFFF0000, 0x8000FF00, 0x000000FF, 0xFF123456, 0x40ABCDEF, 0xFFFFFFFF};

        for (int index = 0; index < pixels.length; index++) {
            source.setRGB(index % 3, index / 3, pixels[index]);
        }

        byte[] png = png(source);

        for (PdfBackendType type : PdfBackendType.values()) {
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();

            try (var document = PdfBackendFactory.create(type).createDocument()) {
                var image = RenderImages.create(document, png, "watermark.png");
                var canvas = document.addPage(200, 200).canvas();
                canvas.drawImage(image, 10, 10, 30, 20);
                document.write(pdf);
            }

            try (PDDocument document = Loader.loadPDF(pdf.toByteArray())) {
                var resources = document.getPage(0).getResources();
                PDImageXObject image = (PDImageXObject) resources.getXObject(resources.getXObjectNames().iterator().next());
                BufferedImage colours = image.getImage();
                BufferedImage alpha = image.getSoftMask().getImage();

                for (int index = 0; index < pixels.length; index++) {
                    int x = index % 3;
                    int y = index / 3;
                    int expected = pixels[index];

                    assertThat(alpha.getRaster().getSample(x, y, 0)).as(type + " alpha %d", index)
                            .isEqualTo(expected >>> 24);

                    if ((expected >>> 24) != 0) {
                        assertThat(colours.getRGB(x, y) & 0xFFFFFF).as(type + " rgb %d", index)
                                .isEqualTo(expected & 0xFFFFFF);
                    }
                }
            }
        }
    }

    @Test
    void opaquePngHasNoSoftMask() throws Exception {
        try (var document = PdfBackendFactory.create(PdfBackendType.FISCA).createDocument()) {
            document.addPage(50, 50).canvas().drawImage(
                    RenderImages.create(document, png(new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB)), "logo.png"),
                    0, 0, 10, 10);
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();
            document.write(pdf);
            assertThat(new String(pdf.toByteArray(), java.nio.charset.StandardCharsets.ISO_8859_1))
                    .doesNotContain("/SMask");
        }
    }

    private static byte[] png(BufferedImage image) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(image, "png", bytes);
        return bytes.toByteArray();
    }
}
