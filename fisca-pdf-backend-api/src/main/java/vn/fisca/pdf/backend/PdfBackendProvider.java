package vn.fisca.pdf.backend;

/**
 * Service provider that makes one {@link PdfBackendType} available. Implementations are registered in
 * {@code META-INF/services/vn.fisca.pdf.backend.PdfBackendProvider} by the module that holds the backend, so the
 * modules that select a backend never reference a concrete implementation class.
 */
public interface PdfBackendProvider {

    /** The one type this provider serves. */
    PdfBackendType type();

    /** A backend ready to create documents; may throw {@link LinkageError} when its libraries are missing. */
    PdfBackend create();
}
