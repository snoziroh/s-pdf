package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates a failure while loading, resolving, validating or processing a
 * font.
 */
public class FontException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a font exception.
     *
     * @param message description of the font failure
     */
    public FontException(String message) {
        super(message);
    }

    /**
     * Creates a font exception with an underlying cause.
     *
     * @param message description of the font failure
     * @param cause underlying cause
     */
    public FontException(String message, Throwable cause) {
        super(message, cause);
    }
}