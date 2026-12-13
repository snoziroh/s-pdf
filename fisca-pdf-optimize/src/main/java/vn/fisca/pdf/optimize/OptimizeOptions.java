package vn.fisca.pdf.optimize;

import java.util.Locale;

/**
 * How hard {@link PdfOptimizer} works on images; everything else (stream recompression, duplicate removal, object
 * streams) is always lossless.
 *
 * @param imageDpi               images drawn above about 1.3 times this resolution are downsampled to it
 * @param jpegQuality            JPEG quality (0..1) for images that are re-encoded
 * @param recompressJpegs        re-encode JPEGs at {@code jpegQuality} even when they are not downsampled
 * @param convertLosslessPhotos  store photographic images kept losslessly (Flate etc.) as JPEG
 * @param removePrivateData      drop /PieceInfo (application private data) and page thumbnails
 */
public record OptimizeOptions(int imageDpi, float jpegQuality, boolean recompressJpegs,
                              boolean convertLosslessPhotos, boolean removePrivateData) {

    /** Lossless apart from images above 300 dpi. */
    public static final OptimizeOptions LOW = new OptimizeOptions(300, 0.9f, false, false, true);
    /** Images at 150 dpi, quality 0.75: screen and office printing. */
    public static final OptimizeOptions MEDIUM = new OptimizeOptions(150, 0.75f, false, true, true);
    /** Images at 96 dpi, quality 0.55: smallest files for e-mail and upload limits. */
    public static final OptimizeOptions HIGH = new OptimizeOptions(96, 0.55f, true, true, true);

    public OptimizeOptions {
        if (imageDpi < 36 || imageDpi > 1200) {
            throw new IllegalArgumentException("imageDpi must be within 36..1200: " + imageDpi);
        }
        if (!(jpegQuality > 0 && jpegQuality <= 1)) {
            throw new IllegalArgumentException("jpegQuality must be within (0, 1]: " + jpegQuality);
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
