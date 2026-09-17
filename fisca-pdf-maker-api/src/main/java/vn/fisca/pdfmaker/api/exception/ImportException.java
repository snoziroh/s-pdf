package vn.fisca.pdfmaker.api.exception;

import java.io.Serial;

/**
 * Indicates that a source document could not be imported into the logical
 * document model.
 */
public class ImportException extends FiscaPdfMakerException {

    @Serial
    private static final long serialVersionUID = 1L;

    /**
     * Creates an import exception.
     *
     * @param message description of the import failure
     */
    public ImportException(String message) {
        super(message);
    }

    /**
     * Creates an import exception with an underlying cause.
     *
     * @param message description of the import failure
     * @param cause underlying cause
     */
    public ImportException(String message, Throwable cause) {
        super(message, cause);
    }
}