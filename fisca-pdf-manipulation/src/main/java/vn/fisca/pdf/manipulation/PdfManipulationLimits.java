package vn.fisca.pdf.manipulation;

/**
 * Caps on what one output document may import. Separate from the reader's limits because the semantics differ: these
 * bound the destination, not one source.
 *
 * @param maxImportedObjects     objects (of all sources together) the destination may hold
 * @param maxImportedStreamBytes stored stream bytes the destination may hold
 * @param maxOutputPages         pages of the output document
 * @param maxImportDepth         longest chain of indirect references followed from a page (breadth-first, so no
 *                               recursion: a hostile chain costs a counter, not stack)
 */
public record PdfManipulationLimits(int maxImportedObjects, long maxImportedStreamBytes, int maxOutputPages,
                                    int maxImportDepth) {

    private static final PdfManipulationLimits DEFAULTS =
            new PdfManipulationLimits(5_000_000, 1L << 30, 100_000, 1_000);

    public PdfManipulationLimits {
        if (maxImportedObjects < 1 || maxImportedStreamBytes < 1 || maxOutputPages < 1 || maxImportDepth < 1) {
            throw new IllegalArgumentException("Every manipulation limit must be positive");
        }
    }

    public static PdfManipulationLimits defaults() {
        return DEFAULTS;
    }
}
