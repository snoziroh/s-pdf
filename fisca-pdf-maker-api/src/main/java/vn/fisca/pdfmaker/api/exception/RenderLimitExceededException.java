package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;
import java.util.Objects;

/**
 * Indicates that a document exceeded a size limit configured in
 * {@link vn.fisca.pdfmaker.api.RenderOptions}. No partial output is returned.
 */
public class RenderLimitExceededException extends DocumentSecurityException {

    @Serial
    private static final long serialVersionUID = 1L;

    private final Limit limit;

    /**
     * Creates a limit-exceeded exception.
     *
     * @param limit limit that was exceeded
     * @param message description of the violation
     */
    public RenderLimitExceededException(Limit limit, String message) {
        super(message);
        this.limit = Objects.requireNonNull(limit, "limit must not be null");
    }

    /**
     * Returns the limit that was exceeded.
     *
     * @return exceeded limit
     */
    public Limit limit() {
        return limit;
    }

    /**
     * Limits enforced while rendering.
     */
    public enum Limit {
        /** {@code RenderOptions.maxInputBytes}. */
        INPUT_BYTES,
        /** {@code RenderOptions.maxPackageEntries}. */
        PACKAGE_ENTRIES,
        /** {@code RenderOptions.maxUncompressedBytes}. */
        UNCOMPRESSED_BYTES,
        /** {@code RenderOptions.maxXmlBytes}. */
        XML_BYTES,
        /** {@code RenderOptions.maxPages}. */
        PAGES,
        /** {@code RenderOptions.maxOutputBytes}. */
        OUTPUT_BYTES
    }
}
