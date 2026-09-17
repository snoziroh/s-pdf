package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that an input or output document format is not supported.
 */
public class UnsupportedFormatException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an unsupported-format exception.
     *
     * @param message description of the unsupported format
     */
    public UnsupportedFormatException(String message) {
        super(message);
    }

    /**
     * Creates an unsupported-format exception with an underlying cause.
     *
     * @param message description of the unsupported format
     * @param cause underlying cause
     */
    public UnsupportedFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}