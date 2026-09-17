package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that document processing was rejected because it violated a
 * security policy or safety limit.
 *
 * <p>Examples include prohibited external resources, unsafe XML constructs,
 * suspicious archive structures and configured document-processing limits.</p>
 */
public class DocumentSecurityException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates a document-security exception.
     *
     * @param message description of the security violation
     */
    public DocumentSecurityException(String message) {
        super(message);
    }

    /**
     * Creates a document-security exception with an underlying cause.
     *
     * @param message description of the security violation
     * @param cause underlying cause
     */
    public DocumentSecurityException(String message, Throwable cause) {
        super(message, cause);
    }
}