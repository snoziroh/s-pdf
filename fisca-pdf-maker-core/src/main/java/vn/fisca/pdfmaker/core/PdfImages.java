package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceGray;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

import javax.imageio.ImageIO;
import javax.imageio.stream.MemoryCacheImageInputStream;
import java.awt.image.BufferedImage;
import java.awt.image.ComponentColorModel;
import java.awt.image.WritableRaster;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.zip.Deflater;
import java.util.zip.DeflaterOutputStream;

/**
 * Turns picture bytes from a document into PDF image objects.
 *
 * <p>Legacy: DOCX and XLSX embed pictures through {@link RenderImages} and the backend abstraction; only the PPTX
 * renderer still creates PDFBox image objects here.</p>
 *
 * <p>PDFBox copies most PNG and JPEG data through, but re-encodes a PNG with
 * an alpha channel through {@code LosslessFactory}, whose predictor encoder
 * tries every PNG filter on every row. The 987x1533 RGBA watermark repeated
 * on each page of hd-daukhi/hd-hkd/hd-jtk made that about 1.2 of the 1.5
 * seconds of the whole render. The switch that turns the predictor off is a
 * JVM-wide static shared with the host application, so instead such a PNG is
 * decoded here and written as a deflated RGB image with a deflated soft
 * mask, which is what the predictor path produces minus the filter search.</p>
 */
final class PdfImages {

    private static final byte[] PNG_SIGNATURE = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'};

    private PdfImages() {
    }

    static PDImageXObject create(PDDocument document, byte[] bytes, String name) throws IOException {
        if (isPngWithAlpha(bytes)) {
            // An explicit memory stream: ImageIO otherwise caches the input in a temporary file.
            BufferedImage image = ImageIO.read(new MemoryCacheImageInputStream(new ByteArrayInputStream(bytes)));

            if (image != null && image.getColorModel().hasAlpha()) {
                return withSoftMask(document, image);
            }
        }

        return PDImageXObject.createFromByteArray(document, bytes, name);
    }

    /** Colour types 4 (grey + alpha) and 6 (RGB + alpha) of the IHDR chunk. */
    private static boolean isPngWithAlpha(byte[] bytes) {
        if (bytes.length < 29) {
            return false;
        }

        for (int index = 0; index < PNG_SIGNATURE.length; index++) {
            if (bytes[index] != PNG_SIGNATURE[index]) {
                return false;
            }
        }

        int colourType = bytes[25] & 0xFF;
        return colourType == 4 || colourType == 6;
    }

    private static PDImageXObject withSoftMask(PDDocument document, BufferedImage image) throws IOException {
        int width = image.getWidth();
        int height = image.getHeight();
        int[] row = new int[width];
        byte[] rgb = new byte[width * 3];
        byte[] alpha = new byte[width];
        ByteArrayOutputStream colour = new ByteArrayOutputStream(width * height);
        ByteArrayOutputStream mask = new ByteArrayOutputStream(width * height / 4);
        Deflater colourDeflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        Deflater maskDeflater = new Deflater(Deflater.DEFAULT_COMPRESSION);

        WritableRaster raster = image.getRaster();
        int bands = raster.getNumBands();
        // ImageIO decodes an 8-bit PNG to plain R,G,B,A (or grey, alpha) samples; read those directly.
        boolean samples = image.getColorModel() instanceof ComponentColorModel model
                && !model.isAlphaPremultiplied()
                && model.getColorSpace().isCS_sRGB() == (bands == 4)
                && (bands == 4 || bands == 2)
                && raster.getSampleModel().getSampleSize(0) == 8;
        int[] sampleRow = samples ? new int[width * bands] : null;

        try (DeflaterOutputStream colourStream = new DeflaterOutputStream(colour, colourDeflater, 65_536);
             DeflaterOutputStream maskStream = new DeflaterOutputStream(mask, maskDeflater, 65_536)) {
            for (int y = 0; y < height; y++) {
                RenderBudget.checkpoint();

                if (samples) {
                    raster.getPixels(0, y, width, 1, sampleRow);

                    for (int x = 0; x < width; x++) {
                        int base = x * bands;
                        int grey = sampleRow[base];
                        rgb[3 * x] = (byte) grey;
                        rgb[3 * x + 1] = (byte) (bands == 4 ? sampleRow[base + 1] : grey);
                        rgb[3 * x + 2] = (byte) (bands == 4 ? sampleRow[base + 2] : grey);
                        alpha[x] = (byte) sampleRow[base + bands - 1];
                    }
                } else {
                    image.getRGB(0, y, width, 1, row, 0, width);

                    for (int x = 0; x < width; x++) {
                        int argb = row[x];
                        rgb[3 * x] = (byte) (argb >> 16);
                        rgb[3 * x + 1] = (byte) (argb >> 8);
                        rgb[3 * x + 2] = (byte) argb;
                        alpha[x] = (byte) (argb >>> 24);
                    }
                }

                colourStream.write(rgb);
                maskStream.write(alpha);
            }
        } finally {
            colourDeflater.end();
            maskDeflater.end();
        }

        PDImageXObject result = new PDImageXObject(document, new ByteArrayInputStream(colour.toByteArray()),
                COSName.FLATE_DECODE, width, height, 8, PDDeviceRGB.INSTANCE);
        PDImageXObject softMask = new PDImageXObject(document, new ByteArrayInputStream(mask.toByteArray()),
                COSName.FLATE_DECODE, width, height, 8, PDDeviceGray.INSTANCE);
        result.getCOSObject().setItem(COSName.SMASK, softMask);
        return result;
    }
}
