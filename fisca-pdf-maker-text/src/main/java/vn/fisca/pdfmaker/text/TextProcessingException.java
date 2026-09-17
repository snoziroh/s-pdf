package vn.fisca.pdfmaker.text;

/**
 * Checked base exception for failures inside the text-processing subsystem.
 *
 * <p>The core rendering orchestration layer may later translate this
 * internal exception into the public rendering exception hierarchy.</p>
 */
public class TextProcessingException extends Exception {

    /**
     * Creates an exception with a message.
     *
     * @param message failure description
     */
    public TextProcessingException(String message) {
        super(message);
    }

    /**
     * Creates an exception with a message and cause.
     *
     * @param message failure description
     * @param cause underlying cause
     */
    public TextProcessingException(
            String message,
            Throwable cause
    ) {
        super(message, cause);
    }
}