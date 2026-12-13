package vn.fisca.pdf.optimize;

/**
 * The outcome of {@link PdfOptimizer#optimize}.
 *
 * @param output             the optimized file, or the input itself when nothing smaller could be made
 * @param originalSize       input size in bytes
 * @param optimizedSize      output size in bytes
 * @param imagesDownsampled  images stored at a lower resolution
 * @param imagesReencoded    images stored with a new encoding (JPEG or Flate) at the same resolution
 * @param duplicatesRemoved  identical streams merged into one
 * @param unchanged          true when the input was returned because the rewrite was not smaller
 * @param signed             true when the input carried digital signatures, which any rewrite invalidates
 */
public record OptimizeResult(byte[] output, long originalSize, long optimizedSize, int imagesDownsampled,
                             int imagesReencoded, int duplicatesRemoved, boolean unchanged, boolean signed) {

    /** Saved fraction of the original size, 0 when unchanged. */
    public double savedRatio() {
        return originalSize == 0 ? 0 : 1 - (double) optimizedSize / originalSize;
    }
}
