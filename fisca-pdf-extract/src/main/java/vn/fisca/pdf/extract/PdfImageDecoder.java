package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfInlineImage;
import vn.fisca.pdf.reader.PdfPartialDecode;
import vn.fisca.pdf.reader.PdfReadDocument;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.awt.image.Raster;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Decodes PDF images (ISO 32000-1 section 8.9) to sRGB pixels: any filter chain the reader decodes, plus DCT (JPEG,
 * including Adobe CMYK and YCCK) through ImageIO; 1/2/4/8/16 bits per component; DeviceGray/RGB/CMYK, CalGray/RGB,
 * ICCBased (by component count, profile ignored), Indexed, Separation and DeviceN (as tint to gray), Lab (as RGB);
 * /Decode arrays, stencil masks, /SMask and stencil /Mask. JPX, CCITT and JBIG2 images are not decoded.
 */
public final class PdfImageDecoder {

    /** Images above this many pixels are refused so a hostile file cannot exhaust memory. */
    public static final long MAX_PIXELS = 60_000_000L;

    private static final Map<String, String> INLINE_KEYS = Map.of(
            "W", "Width", "H", "Height", "BPC", "BitsPerComponent", "CS", "ColorSpace", "D", "Decode",
            "DP", "DecodeParms", "F", "Filter", "IM", "ImageMask", "I", "Interpolate");
    private static final Map<String, String> INLINE_NAMES = Map.of(
            "G", "DeviceGray", "RGB", "DeviceRGB", "CMYK", "DeviceCMYK", "I", "Indexed",
            "AHx", "ASCIIHexDecode", "A85", "ASCII85Decode", "LZW", "LZWDecode", "Fl", "FlateDecode",
            "RL", "RunLengthDecode", "DCT", "DCTDecode");

    private final PdfReadDocument document;

    public PdfImageDecoder(PdfReadDocument document) {
        this.document = Objects.requireNonNull(document, "document");
    }

    /** Decodes the image of a placement; {@code null} when its encoding is not supported or the data is broken. */
    public DecodedImage decode(ImagePlacement placement) {
        if (placement.stream() != null) {
            return decode(placement.stream(), placement.resources(), placement.fillRgb());
        }
        return decodeInline(placement.inline(), placement.resources(), placement.fillRgb());
    }

    /** Decodes an image XObject; {@code null} when unsupported or broken. */
    public DecodedImage decode(PdfStream image, PdfDictionary resources, int stencilRgb) {
        return decode(image, resources, stencilRgb, true);
    }

    /**
     * Decodes an image XObject, applying /SMask and /Mask only when {@code applyMasks} (re-encoders keep the mask as
     * a separate object and want the colour alone); {@code null} when unsupported or broken.
     */
    public DecodedImage decode(PdfStream image, PdfDictionary resources, int stencilRgb, boolean applyMasks) {
        try {
            return decodeStream(image, resources, stencilRgb, applyMasks);
        } catch (RuntimeException | IOException e) {
            return null;
        }
    }

    /** Decodes an inline image; {@code null} when unsupported or broken. */
    public DecodedImage decodeInline(PdfInlineImage inline, PdfDictionary resources, int stencilRgb) {
        PdfDictionary.Builder expanded = PdfDictionary.builder();
        for (Map.Entry<PdfName, PdfObject> entry : inline.dictionary().entries().entrySet()) {
            String key = INLINE_KEYS.getOrDefault(entry.getKey().value(), entry.getKey().value());
            expanded.put(key, expandNames(entry.getValue(), key));
        }
        try {
            return decodeStream(PdfStream.ofStored(expanded.build(), inline.data()), resources, stencilRgb, false);
        } catch (RuntimeException | IOException e) {
            return null;
        }
    }

    private PdfObject expandNames(PdfObject value, String key) {
        if (!key.equals("Filter") && !key.equals("ColorSpace")) {
            return value;
        }
        if (value instanceof PdfName name) {
            return PdfName.of(INLINE_NAMES.getOrDefault(name.value(), name.value()));
        }
        if (value instanceof PdfArray array) {
            return new PdfArray(array.items().stream()
                    .map(item -> item instanceof PdfName n && key.equals("Filter")
                            ? (PdfObject) PdfName.of(INLINE_NAMES.getOrDefault(n.value(), n.value())) : item)
                    .toList());
        }
        return value;
    }

    private DecodedImage decodeStream(PdfStream image, PdfDictionary resources, int stencilRgb, boolean allowMasks)
            throws IOException {
        PdfDictionary dict = image.dictionary();
        int width = (int) Values.number(document, dict, "Width", 0);
        int height = (int) Values.number(document, dict, "Height", 0);
        if (width <= 0 || height <= 0 || (long) width * height > MAX_PIXELS) {
            return null;
        }
        boolean stencil = Values.get(document, dict, "ImageMask") instanceof PdfBoolean b && b.value();
        double[] decode = Values.numbers(document, Values.array(document, dict, "Decode"));
        PdfPartialDecode partial = document.decodePartially(image);
        List<String> remaining = partial.remainingFilters();

        BufferedImage rgb;
        byte[] jpeg = null;
        if (remaining.isEmpty()) {
            int bpc = stencil ? 1 : (int) Values.number(document, dict, "BitsPerComponent", 8);
            if (stencil) {
                rgb = stencil(partial.data(), width, height, decode, stencilRgb);
                return new DecodedImage(rgb, null, true);
            }
            ColorSpace space = ColorSpace.resolve(document, Values.get(document, dict, "ColorSpace"), resources);
            if (space == null) {
                return null;
            }
            rgb = samples(partial.data(), width, height, bpc, space, decode);
        } else if (remaining.size() == 1 && (remaining.get(0).equals("DCTDecode") || remaining.get(0).equals("DCT"))) {
            ColorSpace space = ColorSpace.resolve(document, Values.get(document, dict, "ColorSpace"), resources);
            rgb = jpeg(partial.data(), decode);
            if (rgb == null) {
                return null;
            }
            boolean inverted = decode != null && decode.length >= 2 && decode[0] > decode[1];
            if (space != null && space.components() <= 3 && space.kind() != ColorSpace.Kind.INDEXED && !inverted) {
                jpeg = partial.data();
            }
        } else {
            return null; // JPX, CCITT, JBIG2, Crypt
        }

        if (allowMasks) {
            PdfObject smask = Values.get(document, dict, "SMask");
            PdfObject mask = Values.get(document, dict, "Mask");
            BufferedImage alpha = null;
            boolean invert = false;
            if (smask instanceof PdfStream s) {
                DecodedImage decoded = decodeStream(s, resources, 0, false);
                alpha = decoded == null ? null : decoded.image();
            } else if (mask instanceof PdfStream m) {
                DecodedImage decoded = decodeStream(m.withDictionary(m.dictionary().with("ImageMask",
                        PdfBoolean.FALSE).with("ColorSpace", PdfName.of("DeviceGray"))
                        .with("BitsPerComponent", vn.fisca.pdf.core.PdfNumber.of(1))), resources, 0, false);
                alpha = decoded == null ? null : decoded.image();
                double[] maskDecode = Values.numbers(document, Values.array(document, m.dictionary(), "Decode"));
                invert = !(maskDecode != null && maskDecode.length >= 2 && maskDecode[0] > maskDecode[1]);
            }
            if (alpha != null) {
                return new DecodedImage(applyAlpha(rgb, alpha, invert), null, true);
            }
        }
        return new DecodedImage(rgb, jpeg, false);
    }

    private static BufferedImage applyAlpha(BufferedImage rgb, BufferedImage alpha, boolean invert) {
        int w = rgb.getWidth();
        int h = rgb.getHeight();
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        int aw = alpha.getWidth();
        int ah = alpha.getHeight();
        for (int y = 0; y < h; y++) {
            int ay = (int) ((long) y * ah / h);
            for (int x = 0; x < w; x++) {
                int ax = (int) ((long) x * aw / w);
                int a = alpha.getRGB(ax, ay) & 0xFF;
                if (invert) {
                    a = 255 - a;
                }
                out.setRGB(x, y, (a << 24) | (rgb.getRGB(x, y) & 0xFFFFFF));
            }
        }
        return out;
    }

    private static BufferedImage stencil(byte[] data, int width, int height, double[] decode, int rgb) {
        boolean paintOnes = decode != null && decode.length >= 2 && decode[0] > decode[1];
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        int rowBytes = (width + 7) / 8;
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                int index = y * rowBytes + x / 8;
                int bit = index < data.length ? (data[index] >> (7 - x % 8)) & 1 : 1;
                boolean paint = paintOnes ? bit == 1 : bit == 0;
                out.setRGB(x, y, paint ? 0xFF000000 | rgb : 0);
            }
        }
        return out;
    }

    private static BufferedImage samples(byte[] data, int width, int height, int bpc, ColorSpace space,
                                         double[] decode) {
        int n = space.components();
        if (bpc != 1 && bpc != 2 && bpc != 4 && bpc != 8 && bpc != 16) {
            return null;
        }
        int max = (1 << bpc) - 1;
        double[] dmin = new double[n];
        double[] dmax = new double[n];
        for (int c = 0; c < n; c++) {
            if (decode != null && decode.length >= 2 * (c + 1)) {
                dmin[c] = decode[2 * c];
                dmax[c] = decode[2 * c + 1];
            } else if (space.kind() == ColorSpace.Kind.INDEXED) {
                dmin[c] = 0;
                dmax[c] = max;
            } else {
                dmin[c] = 0;
                dmax[c] = 1;
            }
        }
        long rowBits = (long) width * n * bpc;
        int rowBytes = (int) ((rowBits + 7) / 8);
        BufferedImage out = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        int[] row = new int[width];
        double[] values = new double[n];
        for (int y = 0; y < height; y++) {
            long bitBase = (long) y * rowBytes * 8;
            for (int x = 0; x < width; x++) {
                for (int c = 0; c < n; c++) {
                    long bit = bitBase + ((long) x * n + c) * bpc;
                    int sample = sample(data, bit, bpc);
                    values[c] = dmin[c] + sample * (dmax[c] - dmin[c]) / max;
                }
                row[x] = space.toRgb(values);
            }
            out.setRGB(0, y, width, 1, row, 0, width);
        }
        return out;
    }

    private static int sample(byte[] data, long bit, int bpc) {
        int index = (int) (bit >>> 3);
        if (bpc == 8) {
            return index < data.length ? data[index] & 0xFF : 0;
        }
        if (bpc == 16) {
            return index + 1 < data.length ? ((data[index] & 0xFF) << 8 | (data[index + 1] & 0xFF)) : 0;
        }
        if (index >= data.length) {
            return 0;
        }
        int shift = 8 - bpc - (int) (bit & 7);
        return (data[index] >> shift) & ((1 << bpc) - 1);
    }

    /** Reads a JPEG with ImageIO; four-component (CMYK/YCCK) data is converted by hand. */
    static BufferedImage jpeg(byte[] data, double[] decode) throws IOException {
        boolean invertAll = decode != null && decode.length >= 2 && decode[0] > decode[1];
        try {
            BufferedImage plain = ImageIO.read(new ByteArrayInputStream(data));
            if (plain != null && plain.getColorModel().getNumColorComponents() != 4) {
                BufferedImage out = new BufferedImage(plain.getWidth(), plain.getHeight(), BufferedImage.TYPE_INT_RGB);
                java.awt.Graphics2D g = out.createGraphics();
                g.drawImage(plain, 0, 0, null);
                g.dispose();
                if (invertAll) {
                    for (int y = 0; y < out.getHeight(); y++) {
                        for (int x = 0; x < out.getWidth(); x++) {
                            out.setRGB(x, y, ~out.getRGB(x, y) & 0xFFFFFF);
                        }
                    }
                }
                return out;
            }
        } catch (javax.imageio.IIOException e) {
            // CMYK and YCCK JPEGs: read the raster below
        }
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> readers = ImageIO.getImageReaders(in);
            if (!readers.hasNext()) {
                return null;
            }
            ImageReader reader = readers.next();
            try {
                reader.setInput(in);
                Raster raster = reader.readRaster(0, null);
                int bands = raster.getNumBands();
                int w = raster.getWidth();
                int h = raster.getHeight();
                if ((long) w * h > MAX_PIXELS) {
                    return null;
                }
                int adobe = adobeTransform(data);
                boolean invert = decode != null && decode.length >= 2 && decode[0] > decode[1];
                BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
                int[] px = new int[bands];
                for (int y = 0; y < h; y++) {
                    for (int x = 0; x < w; x++) {
                        raster.getPixel(x, y, px);
                        int r;
                        int g;
                        int b;
                        if (bands == 1) {
                            r = g = b = invert ? 255 - px[0] : px[0];
                        } else if (bands == 3) {
                            if (adobe != 0) { // readRaster does not convert YCbCr; Adobe 0 means already RGB
                                int[] c = ycc(px[0], px[1], px[2]);
                                r = c[0];
                                g = c[1];
                                b = c[2];
                            } else if (adobe == 0 && hasAdobe(data)) {
                                r = px[0];
                                g = px[1];
                                b = px[2];
                            } else {
                                int[] c = ycc(px[0], px[1], px[2]);
                                r = c[0];
                                g = c[1];
                                b = c[2];
                            }
                            if (invert) {
                                r = 255 - r;
                                g = 255 - g;
                                b = 255 - b;
                            }
                        } else if (bands == 4) {
                            int c0 = px[0];
                            int c1 = px[1];
                            int c2 = px[2];
                            if (adobe == 2) {
                                int[] c = ycc(c0, c1, c2);
                                c0 = c[0];
                                c1 = c[1];
                                c2 = c[2];
                            }
                            // Adobe CMYK JPEGs store inverted values; a /Decode [1 0 ...] flips them back.
                            boolean stored = hasAdobe(data);
                            if (stored ^ invert) {
                                c0 = 255 - c0;
                                c1 = 255 - c1;
                                c2 = 255 - c2;
                                px[3] = 255 - px[3];
                            }
                            double k = px[3] / 255.0;
                            r = (int) Math.round(255 * (1 - c0 / 255.0) * (1 - k));
                            g = (int) Math.round(255 * (1 - c1 / 255.0) * (1 - k));
                            b = (int) Math.round(255 * (1 - c2 / 255.0) * (1 - k));
                        } else {
                            return null;
                        }
                        out.setRGB(x, y, (clamp(r) << 16) | (clamp(g) << 8) | clamp(b));
                    }
                }
                return out;
            } finally {
                reader.dispose();
            }
        }
    }

    private static int[] ycc(int y, int cb, int cr) {
        double r = y + 1.402 * (cr - 128);
        double g = y - 0.344136 * (cb - 128) - 0.714136 * (cr - 128);
        double b = y + 1.772 * (cb - 128);
        return new int[]{clamp((int) Math.round(r)), clamp((int) Math.round(g)), clamp((int) Math.round(b))};
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }

    private static boolean hasAdobe(byte[] data) {
        return adobeOffset(data) >= 0;
    }

    /** The Adobe APP14 transform flag (0 none, 1 YCbCr, 2 YCCK), or -1 without the marker. */
    private static int adobeTransform(byte[] data) {
        int offset = adobeOffset(data);
        return offset < 0 || offset + 11 >= data.length ? -1 : data[offset + 11] & 0xFF;
    }

    private static int adobeOffset(byte[] data) {
        int i = 2;
        while (i + 4 < data.length) {
            if ((data[i] & 0xFF) != 0xFF) {
                return -1;
            }
            int marker = data[i + 1] & 0xFF;
            if (marker == 0xDA || marker == 0xD9) {
                return -1;
            }
            int length = ((data[i + 2] & 0xFF) << 8) | (data[i + 3] & 0xFF);
            if (marker == 0xEE && i + 9 < data.length && data[i + 4] == 'A' && data[i + 5] == 'd'
                    && data[i + 6] == 'o' && data[i + 7] == 'b' && data[i + 8] == 'e') {
                return i + 4;
            }
            i += 2 + length;
        }
        return -1;
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** A colour space reduced to what conversion to sRGB needs. */
    record ColorSpace(Kind kind, int components, ColorSpace base, int hival, byte[] lookup) {

        enum Kind { GRAY, RGB, CMYK, LAB, INDEXED, TINT }

        static ColorSpace resolve(PdfReadDocument document, PdfObject value, PdfDictionary resources) {
            return resolve(document, value, resources, 0);
        }

        private static ColorSpace resolve(PdfReadDocument document, PdfObject value, PdfDictionary resources,
                                          int depth) {
            if (value == null || depth > 8) {
                return null;
            }
            value = document.resolve(value);
            if (value instanceof PdfName name) {
                switch (name.value()) {
                    case "DeviceGray", "CalGray", "G":
                        return new ColorSpace(Kind.GRAY, 1, null, 0, null);
                    case "DeviceRGB", "CalRGB", "RGB":
                        return new ColorSpace(Kind.RGB, 3, null, 0, null);
                    case "DeviceCMYK", "CMYK":
                        return new ColorSpace(Kind.CMYK, 4, null, 0, null);
                    default:
                        PdfDictionary spaces = Values.dictionary(document, resources, "ColorSpace");
                        PdfObject named = spaces == null ? null : spaces.get(name.value());
                        return named == null ? null : resolve(document, named, null, depth + 1);
                }
            }
            if (!(value instanceof PdfArray array) || array.size() == 0) {
                return null;
            }
            PdfObject family = document.resolve(array.items().get(0));
            if (!(family instanceof PdfName familyName)) {
                return null;
            }
            switch (familyName.value()) {
                case "CalGray":
                    return new ColorSpace(Kind.GRAY, 1, null, 0, null);
                case "CalRGB":
                    return new ColorSpace(Kind.RGB, 3, null, 0, null);
                case "Lab":
                    return new ColorSpace(Kind.LAB, 3, null, 0, null);
                case "ICCBased": {
                    PdfObject profile = array.size() > 1 ? document.resolve(array.items().get(1)) : null;
                    int n = profile instanceof PdfStream s ? (int) Values.number(document, s.dictionary(), "N", 3) : 3;
                    return switch (n) {
                        case 1 -> new ColorSpace(Kind.GRAY, 1, null, 0, null);
                        case 4 -> new ColorSpace(Kind.CMYK, 4, null, 0, null);
                        default -> new ColorSpace(Kind.RGB, 3, null, 0, null);
                    };
                }
                case "Indexed", "I": {
                    if (array.size() < 4) {
                        return null;
                    }
                    ColorSpace base = resolve(document, array.items().get(1), resources, depth + 1);
                    int hival = (int) Values.number(document, array.items().get(2), 0);
                    PdfObject table = document.resolve(array.items().get(3));
                    byte[] lookup = table instanceof PdfString s ? s.bytes()
                            : table instanceof PdfStream s ? document.decode(s) : null;
                    if (base == null || lookup == null) {
                        return null;
                    }
                    return new ColorSpace(Kind.INDEXED, 1, base, hival, lookup);
                }
                case "Separation":
                    return new ColorSpace(Kind.TINT, 1, null, 0, null);
                case "DeviceN": {
                    PdfObject names = array.size() > 1 ? document.resolve(array.items().get(1)) : null;
                    int n = names instanceof PdfArray list ? Math.max(1, list.size()) : 1;
                    return new ColorSpace(Kind.TINT, n, null, 0, null);
                }
                case "Pattern":
                default:
                    return null;
            }
        }

        int toRgb(double[] v) {
            return switch (kind) {
                case GRAY -> gray(v[0]);
                case RGB -> rgb(v[0], v[1], v[2]);
                case CMYK -> rgb((1 - v[0]) * (1 - v[3]), (1 - v[1]) * (1 - v[3]), (1 - v[2]) * (1 - v[3]));
                case LAB -> lab(v[0], v[1], v[2]);
                case TINT -> {
                    double ink = 0;
                    for (int i = 0; i < components; i++) {
                        ink = Math.max(ink, v[i]);
                    }
                    yield gray(1 - ink);
                }
                case INDEXED -> {
                    int index = (int) Math.round(Math.max(0, Math.min(hival, v[0])));
                    int n = base.components();
                    double[] c = new double[n];
                    for (int i = 0; i < n; i++) {
                        int at = index * n + i;
                        c[i] = at < lookup.length ? (lookup[at] & 0xFF) / 255.0 : 0;
                    }
                    if (base.kind() == Kind.LAB) {
                        yield lab(c[0] * 100, c[1] * 255 - 128, c[2] * 255 - 128);
                    }
                    yield base.toRgb(c);
                }
            };
        }

        private static int gray(double g) {
            return rgb(g, g, g);
        }

        private static int rgb(double r, double g, double b) {
            return (channel(r) << 16) | (channel(g) << 8) | channel(b);
        }

        private static int channel(double v) {
            return (int) Math.round(Math.max(0, Math.min(1, v)) * 255);
        }

        /** CIE L*a*b* (D50) to sRGB, approximately. */
        private static int lab(double l, double a, double b) {
            double fy = (l + 16) / 116;
            double fx = fy + a / 500;
            double fz = fy - b / 200;
            double x = 0.9642 * f(fx);
            double y = f(fy);
            double z = 0.8249 * f(fz);
            double r = 3.1339 * x - 1.6169 * y - 0.4906 * z;
            double g = -0.9785 * x + 1.9160 * y + 0.0333 * z;
            double bl = 0.0720 * x - 0.2290 * y + 1.4057 * z;
            return rgb(gamma(r), gamma(g), gamma(bl));
        }

        private static double f(double t) {
            return t > 6.0 / 29 ? t * t * t : 3 * (6.0 / 29) * (6.0 / 29) * (t - 4.0 / 29);
        }

        private static double gamma(double c) {
            c = Math.max(0, Math.min(1, c));
            return c <= 0.0031308 ? 12.92 * c : 1.055 * Math.pow(c, 1 / 2.4) - 0.055;
        }
    }
}
