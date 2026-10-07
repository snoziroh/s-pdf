package vn.fisca.pdf.manipulation;

/**
 * Caps on what one output document may import or add. Separate from the reader's limits because the semantics differ:
 * these bound the destination, not one source.
 *
 * @param maxImportedObjects        objects (of all sources together, plus added resources) the destination may hold
 * @param maxImportedStreamBytes    stored stream bytes the destination may hold
 * @param maxOutputPages            pages of the output document
 * @param maxImportDepth            longest chain of indirect references followed from a page (breadth-first, so no
 *                                  recursion: a hostile chain costs a counter, not stack)
 * @param maxOverlayStreamsPerPage  streams (underlays + overlays) added to one page
 * @param maxEmbeddedFontBytes      source TrueType bytes of all added fonts together
 * @param maxEmbeddedImageBytes     stored/decoded sample bytes of all added images together
 * @param maxAddedContentBytes      bytes of all added content streams together
 */
public record PdfManipulationLimits(int maxImportedObjects, long maxImportedStreamBytes, int maxOutputPages,
                                    int maxImportDepth, int maxOverlayStreamsPerPage, long maxEmbeddedFontBytes,
                                    long maxEmbeddedImageBytes, long maxAddedContentBytes) {

    private static final PdfManipulationLimits DEFAULTS =
            new PdfManipulationLimits(5_000_000, 1L << 30, 100_000, 1_000, 10_000, 64L << 20, 512L << 20, 512L << 20);

    public PdfManipulationLimits {
        if (maxImportedObjects < 1 || maxImportedStreamBytes < 1 || maxOutputPages < 1 || maxImportDepth < 1
                || maxOverlayStreamsPerPage < 1 || maxEmbeddedFontBytes < 1 || maxEmbeddedImageBytes < 1
                || maxAddedContentBytes < 1) {
            throw new IllegalArgumentException("Every manipulation limit must be positive");
        }
    }

    /** The import limits with the default overlay limits. */
    public PdfManipulationLimits(int maxImportedObjects, long maxImportedStreamBytes, int maxOutputPages,
                                 int maxImportDepth) {
        this(maxImportedObjects, maxImportedStreamBytes, maxOutputPages, maxImportDepth,
                DEFAULTS.maxOverlayStreamsPerPage, DEFAULTS.maxEmbeddedFontBytes, DEFAULTS.maxEmbeddedImageBytes,
                DEFAULTS.maxAddedContentBytes);
    }

    public static PdfManipulationLimits defaults() {
        return DEFAULTS;
    }
}
