package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that a paged document could not be rendered to the requested
 * output representation.
 */
public class RenderException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a render exception.
     *
     * @param message description of the rendering failure
     */
    public RenderException(String message) {
        super(message);
    }

    /**
     * Creates a render exception with an underlying cause.
     *
     * @param message description of the rendering failure
     * @param cause underlying cause
     */
    public RenderException(String message, Throwable cause) {
        super(message, cause);
    }
}