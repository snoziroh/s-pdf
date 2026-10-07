package vn.fisca.pdf.writer;

import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendProvider;
import vn.fisca.pdf.backend.PdfBackendType;

/** Registers {@link FiscaPdfBackend} as {@link PdfBackendType#FISCA}. */
public final class FiscaPdfBackendProvider implements PdfBackendProvider {

    @Override
    public PdfBackendType type() {
        return PdfBackendType.FISCA;
    }

    @Override
    public PdfBackend create() {
        return new FiscaPdfBackend();
    }
}
