package vn.fisca.pdfmaker.core;

import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.PdfBackends;

import java.util.Objects;

/**
 * The one place that selects a {@link PdfBackend}. Renderers receive a backend and never name an implementation;
 * implementations are found through {@link vn.fisca.pdf.backend.PdfBackendProvider} services, so this module does
 * not reference the PDFBox adapter. FISCA is the default and ships with the core; PDFBOX needs the optional
 * {@code fisca-pdf-backend-pdfbox} artifact on the classpath.
 */
public final class PdfBackendFactory {

    public static final PdfBackendType DEFAULT_TYPE = PdfBackendType.FISCA;

    private PdfBackendFactory() {
    }

    /**
     * @throws vn.fisca.pdf.backend.PdfBackendUnavailableException when no implementation of {@code type} is on the
     *         runtime classpath
     */
    public static PdfBackend create(PdfBackendType type) {
        return PdfBackends.create(Objects.requireNonNull(type, "type"));
    }

    public static PdfBackend createDefault() {
        return create(DEFAULT_TYPE);
    }
}
