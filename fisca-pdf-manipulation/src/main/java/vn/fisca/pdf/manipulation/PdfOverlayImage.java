package vn.fisca.pdf.manipulation;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Iterator;
import java.util.Objects;

/**
 * A PNG or JPEG for added content. JPEG (1 or 3 components) is passed through byte for byte as DCTDecode; PNG (and any
 * other JDK-decodable raster) becomes Flate RGB with a soft mask when it has an alpha channel, so alpha stays alpha and
 * combines with the opacity of the graphics state instead of being baked into pixels.
 */
public final class PdfOverlayImage {

    /** Refuses images that would need more than this many pixels to decode (a decompression-bomb guard). */
    private static final long MAX_PIXELS = 64L * 1024 * 1024;

    private final String key;
    private final int width;
    private final int height;
    private final byte[] jpeg;
    private final int jpegComponents;
    private final byte[] rgb;
    private final byte[] alpha;

    private PdfOverlayImage(String key, int width, int height, byte[] jpeg, int jpegComponents, byte[] rgb, byte[] alpha) {
        this.key = key;
        this.width = width;
        this.height = height;
        this.jpeg = jpeg;
        this.jpegComponents = jpegComponents;
        this.rgb = rgb;
        this.alpha = alpha;
    }

    /** @throws IllegalArgumentException when the bytes are not a supported image */
    public static PdfOverlayImage of(byte[] data) {
        Objects.requireNonNull(data, "data");
        String key = "img:" + sha256(data);
        if (data.length > 3 && (data[0] & 255) == 0xFF && (data[1] & 255) == 0xD8) {
            int[] sof = jpegHeader(data);
            if (sof[2] == 1 || sof[2] == 3) {
                return new PdfOverlayImage(key, sof[0], sof[1], data.clone(), sof[2], null, null);
            }
            throw new IllegalArgumentException("JPEG with " + sof[2] + " components is not supported");
        }
        BufferedImage image = decode(data);
        int w = image.getWidth();
        int h = image.getHeight();
        byte[] rgb = new byte[w * h * 3];
        boolean hasAlpha = image.getColorModel().hasAlpha();
        byte[] alpha = hasAlpha ? new byte[w * h] : null;
        int at = 0;
        int a = 0;
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                int argb = image.getRGB(x, y);
                rgb[at++] = (byte) (argb >> 16);
                rgb[at++] = (byte) (argb >> 8);
                rgb[at++] = (byte) argb;
                if (hasAlpha) {
                    alpha[a++] = (byte) (argb >>> 24);
                }
            }
        }
        if (alpha != null) {
            boolean opaque = true;
            for (byte value : alpha) {
                if (value != (byte) 0xFF) {
                    opaque = false;
                    break;
                }
            }
            if (opaque) {
                alpha = null; // a fully opaque alpha channel needs no soft mask (and no PDF 1.4 transparency)
            }
        }
        return new PdfOverlayImage(key, w, h, null, 0, rgb, alpha);
    }

    public int width() {
        return width;
    }

    public int height() {
        return height;
    }

    public boolean hasAlpha() {
        return alpha != null;
    }

    boolean isJpeg() {
        return jpeg != null;
    }

    String key() {
        return key;
    }

    byte[] jpeg() {
        return jpeg;
    }

    int jpegComponents() {
        return jpegComponents;
    }

    byte[] rgb() {
        return rgb;
    }

    byte[] alpha() {
        return alpha;
    }

    long storedBytes() {
        return jpeg != null ? jpeg.length : (long) rgb.length + (alpha == null ? 0 : alpha.length);
    }

    private static BufferedImage decode(byte[] data) {
        try (ImageInputStream stream = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(stream);
            if (!readers.hasNext()) {
                throw new IllegalArgumentException("Not a supported image (PNG or JPEG expected)");
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(stream);
                long pixels = (long) reader.getWidth(0) * reader.getHeight(0);
                if (pixels < 1 || pixels > MAX_PIXELS) {
                    throw new IllegalArgumentException("Image size is outside 1.." + MAX_PIXELS + " pixels: " + pixels);
                }
                return reader.read(0);
            } finally {
                reader.dispose();
            }
        } catch (IOException e) {
            throw new IllegalArgumentException("The image cannot be decoded: " + e.getMessage(), e);
        }
    }

    /** {width, height, components} from the first SOF marker. */
    private static int[] jpegHeader(byte[] d) {
        int i = 2;
        while (i + 9 < d.length) {
            if ((d[i] & 255) != 0xFF) {
                i++;
                continue;
            }
            int marker = d[i + 1] & 255;
            if (marker == 0xFF) {
                i++;
                continue;
            }
            if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                int height = ((d[i + 5] & 255) << 8) | (d[i + 6] & 255);
                int width = ((d[i + 7] & 255) << 8) | (d[i + 8] & 255);
                int components = d[i + 9] & 255;
                if (width < 1 || height < 1 || (long) width * height > MAX_PIXELS) {
                    throw new IllegalArgumentException("JPEG size is outside the supported range: " + width + "x" + height);
                }
                return new int[]{width, height, components};
            }
            if (marker == 0xD8 || marker == 0x01 || (marker >= 0xD0 && marker <= 0xD7)) {
                i += 2;
            } else {
                i += 2 + (((d[i + 2] & 255) << 8) | (d[i + 3] & 255));
            }
        }
        throw new IllegalArgumentException("Truncated JPEG: no frame header");
    }

    private static String sha256(byte[] data) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }
}
