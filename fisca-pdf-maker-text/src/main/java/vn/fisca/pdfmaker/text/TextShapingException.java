package vn.fisca.pdfmaker.text;

/**
 * Checked exception raised when text shaping cannot be completed.
 */
public final class TextShapingException
        extends TextProcessingException {

    /**
     * Creates a shaping exception.
     *
     * @param message failure description
     */
    public TextShapingException(String message) {
        super(message);
    }

    /**
     * Creates a shaping exception with an underlying cause.
     *
     * @param message failure description
     * @param cause underlying cause
     */
    public TextShapingException(
            String message,
            Throwable cause
    ) {
        super(message, cause);
    }
}