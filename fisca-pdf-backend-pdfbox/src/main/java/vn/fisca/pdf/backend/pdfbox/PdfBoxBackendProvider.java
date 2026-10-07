package vn.fisca.pdf.backend.pdfbox;

import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendProvider;
import vn.fisca.pdf.backend.PdfBackendType;

/** Registers {@link PdfBoxBackend} as {@link PdfBackendType#PDFBOX}. */
public final class PdfBoxBackendProvider implements PdfBackendProvider {

    @Override
    public PdfBackendType type() {
        return PdfBackendType.PDFBOX;
    }

    @Override
    public PdfBackend create() {
        return new PdfBoxBackend();
    }
}
