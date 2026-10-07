package vn.fisca.pdf.backend;

/** The requested {@link PdfBackendType} has no usable implementation on the runtime classpath. */
public final class PdfBackendUnavailableException extends IllegalStateException {

    private final PdfBackendType type;

    public PdfBackendUnavailableException(PdfBackendType type, String message, Throwable cause) {
        super(message, cause);
        this.type = type;
    }

    public PdfBackendType type() {
        return type;
    }
}
