package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.zip.DeflaterOutputStream;

/**
 * Image XObject streams for callers that assemble their own object graph (the page-manipulation module). The
 * dictionaries match what {@link PdfDocumentWriter#addRgbaImage} and {@link PdfDocumentWriter#addJpegImage} produce.
 */
public final class PdfImageXObjects {

    /** An image stream and, when it has alpha, its soft mask. The image dictionary has no /SMask: the caller adds it. */
    public record Image(PdfStream image, PdfStream softMask) {
    }

    private PdfImageXObjects() {
    }

    /** An 8-bit DeviceRGB image (Flate), with a DeviceGray soft mask when {@code alpha} is not null. */
    public static Image rgb(int width, int height, byte[] rgb, byte[] alpha) {
        if (width < 1 || height < 1 || (long) width * height * 3 != rgb.length
                || (alpha != null && (long) width * height != alpha.length)) {
            throw new IllegalArgumentException("Invalid image sample lengths for " + width + "x" + height);
        }
        PdfStream mask = alpha == null ? null : PdfStream.of(base(width, height, "DeviceGray"), deflate(alpha));
        return new Image(PdfStream.of(base(width, height, "DeviceRGB"), deflate(rgb)), mask);
    }

    /** A JPEG passed through untouched (DCTDecode); {@code components} is 1 (gray) or 3 (RGB). */
    public static PdfStream jpeg(int width, int height, int components, byte[] jpeg) {
        if (width < 1 || height < 1 || (components != 1 && components != 3) || jpeg.length < 2
                || (jpeg[0] & 255) != 255 || (jpeg[1] & 255) != 216) {
            throw new IllegalArgumentException("Invalid JPEG");
        }
        return PdfStream.of(PdfDictionary.builder().putName("Type", "XObject").putName("Subtype", "Image")
                .putInt("Width", width).putInt("Height", height)
                .putName("ColorSpace", components == 1 ? "DeviceGray" : "DeviceRGB")
                .putInt("BitsPerComponent", 8).putName("Filter", "DCTDecode").build(), jpeg);
    }

    private static PdfDictionary base(int width, int height, String colorSpace) {
        return PdfDictionary.builder().putName("Type", "XObject").putName("Subtype", "Image")
                .putInt("Width", width).putInt("Height", height).putName("ColorSpace", colorSpace)
                .putInt("BitsPerComponent", 8).putName("Filter", "FlateDecode").build();
    }

    /** Flate-compresses {@code data} (deterministic). */
    public static byte[] deflate(byte[] data) {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try (DeflaterOutputStream deflater = new DeflaterOutputStream(buffer)) {
            deflater.write(data);
        } catch (IOException impossible) {
            throw new UncheckedIOException(impossible);
        }
        return buffer.toByteArray();
    }
}
