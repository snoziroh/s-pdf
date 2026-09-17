package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Base checked exception for failures reported by Fisca PDF Maker.
 *
 * <p>Public rendering APIs should expose domain-specific subclasses of this
 * exception rather than generic runtime exceptions.</p>
 */
public abstract class FiscaPdfMakerException extends Exception {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an exception with a descriptive message.
     *
     * @param message description of the failure
     */
    protected FiscaPdfMakerException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a descriptive message and underlying cause.
     *
     * @param message description of the failure
     * @param cause underlying cause
     */
    protected FiscaPdfMakerException(String message, Throwable cause) {
        super(message, cause);
    }
}