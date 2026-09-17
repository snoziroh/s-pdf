package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates a failure while accessing a document resource such as an image,
 * stylesheet, font or other referenced content.
 */
public class ResourceException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a resource exception.
     *
     * @param message description of the resource failure
     */
    public ResourceException(String message) {
        super(message);
    }

    /**
     * Creates a resource exception with an underlying cause.
     *
     * @param message description of the resource failure
     * @param cause underlying cause
     */
    public ResourceException(String message, Throwable cause) {
        super(message, cause);
    }
}