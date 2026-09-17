package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that input data, configuration or an intermediate document model
 * violates a required validation rule.
 */
public class ValidationException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a validation exception.
     *
     * @param message description of the validation failure
     */
    public ValidationException(String message) {
        super(message);
    }

    /**
     * Creates a validation exception with an underlying cause.
     *
     * @param message description of the validation failure
     * @param cause underlying cause
     */
    public ValidationException(String message, Throwable cause) {
        super(message, cause);
    }
}