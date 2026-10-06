package vn.fisca.pdfmaker.core;

import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.pdfbox.PdfBoxBackend;
import vn.fisca.pdf.writer.FiscaPdfBackend;

import java.util.Objects;

/**
 * The one place that knows which {@link PdfBackend} implementations exist. Renderers receive a backend and never
 * name an implementation. PDFBox stays the default until the Fisca backend reaches parity.
 */
public final class PdfBackendFactory {

    public static final PdfBackendType DEFAULT_TYPE = PdfBackendType.PDFBOX;

    private PdfBackendFactory() {
    }

    public static PdfBackend create(PdfBackendType type) {
        Objects.requireNonNull(type, "type");
        return switch (type) {
            case PDFBOX -> new PdfBoxBackend();
            case FISCA -> new FiscaPdfBackend();
        };
    }

    public static PdfBackend createDefault() {
        return create(DEFAULT_TYPE);
    }
}
