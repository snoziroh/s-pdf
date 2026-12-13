package vn.fisca.pdf.optimize;

import java.util.Locale;

/**
 * How hard {@link PdfOptimizer} works on images and fonts; everything else (stream recompression, duplicate removal,
 * object streams) is always lossless.
 *
 * @param imageDpi               images drawn above about 1.3 times this resolution are downsampled to it
 * @param jpegQuality            JPEG quality (0..1) for images that are re-encoded
 * @param recompressJpegs        re-encode JPEGs at {@code jpegQuality} even when they are not downsampled
 * @param convertLosslessPhotos  store photographic images kept losslessly (Flate etc.) as JPEG
 * @param removePrivateData      drop /PieceInfo (application private data) and page thumbnails
 * @param scanDpi                the same as {@code imageDpi} for scanned pages: an image that covers most of a page
 *                               is usually text, whose small marks (Vietnamese diacritics) need more pixels
 * @param scanJpegQuality        JPEG quality for scanned pages; a higher resolution at a lower quality keeps text
 *                               sharper than the other way round at the same size
 * @param slimFonts              drop hinting programs and tables PDF viewers do not use from embedded TrueType fonts
 *                               (glyph outlines and numbering stay as they are)
 */
public record OptimizeOptions(int imageDpi, float jpegQuality, boolean recompressJpegs,
                              boolean convertLosslessPhotos, boolean removePrivateData,
                              int scanDpi, float scanJpegQuality, boolean slimFonts) {

    /** Lossless apart from images above 300 dpi. */
    public static final OptimizeOptions LOW = new OptimizeOptions(300, 0.9f, false, false, true, 300, 0.9f, false);
    /** Images at 150 dpi, quality 0.75, scanned pages at 200 dpi: screen and office printing. */
    public static final OptimizeOptions MEDIUM = new OptimizeOptions(150, 0.75f, false, true, true, 200, 0.6f, true);
    /** Images at 96 dpi, quality 0.55, scanned pages at 150 dpi: smallest files for e-mail and upload limits. */
    public static final OptimizeOptions HIGH = new OptimizeOptions(96, 0.55f, true, true, true, 150, 0.5f, true);

    public OptimizeOptions {
        checkDpi("imageDpi", imageDpi);
        checkDpi("scanDpi", scanDpi);
        checkQuality("jpegQuality", jpegQuality);
        checkQuality("scanJpegQuality", scanJpegQuality);
    }

    /** Options that treat scanned pages like any other image and leave fonts alone. */
    public OptimizeOptions(int imageDpi, float jpegQuality, boolean recompressJpegs, boolean convertLosslessPhotos,
                           boolean removePrivateData) {
        this(imageDpi, jpegQuality, recompressJpegs, convertLosslessPhotos, removePrivateData, imageDpi, jpegQuality,
                false);
    }

    private static void checkDpi(String name, int dpi) {
        if (dpi < 36 || dpi > 1200) {
            throw new IllegalArgumentException(name + " must be within 36..1200: " + dpi);
        }
    }

    private static void checkQuality(String name, float quality) {
        if (!(quality > 0 && quality <= 1)) {
            throw new IllegalArgumentException(name + " must be within (0, 1]: " + quality);
        }
    }

    /** {@code low}, {@code medium} or {@code high}. */
    public static OptimizeOptions preset(String name) {
        return switch (name == null ? "" : name.toLowerCase(Locale.ROOT)) {
            case "low" -> LOW;
            case "medium" -> MEDIUM;
            case "high" -> HIGH;
            default -> throw new IllegalArgumentException("Unknown preset: " + name);
        };
    }
}
