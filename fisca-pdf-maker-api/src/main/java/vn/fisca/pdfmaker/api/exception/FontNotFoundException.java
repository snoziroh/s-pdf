package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that a requested font could not be resolved according to the
 * configured font-resolution policy.
 */
public class FontNotFoundException extends FontException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a font-not-found exception.
     *
     * @param message description of the unresolved font
     */
    public FontNotFoundException(String message) {
        super(message);
    }

    /**
     * Creates a font-not-found exception with an underlying cause.
     *
     * @param message description of the unresolved font
     * @param cause underlying cause
     */
    public FontNotFoundException(String message, Throwable cause) {
        super(message, cause);
    }
}