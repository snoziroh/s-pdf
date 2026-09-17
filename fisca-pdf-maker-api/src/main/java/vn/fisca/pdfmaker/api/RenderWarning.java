package vn.fisca.pdfmaker.api;

/**
 * Non-fatal warning produced during document processing.
 *
 * <p>The warning code is intended to be a stable machine-readable identifier,
 * while the message is intended for diagnostics and logging.</p>
 *
 * @param code stable warning identifier
 * @param message human-readable warning message
 */
public record RenderWarning(
        String code,
        String message
) {

    /**
     * Creates a rendering warning.
     */
    public RenderWarning {
        if (code == null || code.isBlank()) {
            throw new IllegalArgumentException(
                    "code must not be null or blank"
            );
        }

        if (message == null || message.isBlank()) {
            throw new IllegalArgumentException(
                    "message must not be null or blank"
            );
        }

        code = code.trim();
        message = message.trim();
    }
}