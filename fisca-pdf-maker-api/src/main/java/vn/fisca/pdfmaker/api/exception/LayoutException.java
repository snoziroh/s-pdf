package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that a logical document could not be converted into a valid
 * paged layout.
 */
public class LayoutException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a layout exception.
     *
     * @param message description of the layout failure
     */
    public LayoutException(String message) {
        super(message);
    }

    /**
     * Creates a layout exception with an underlying cause.
     *
     * @param message description of the layout failure
     * @param cause underlying cause
     */
    public LayoutException(String message, Throwable cause) {
        super(message, cause);
    }
}