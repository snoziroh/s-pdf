package vn.fisca.pdf.reader;

/** The trailer has /Encrypt; encrypted PDFs are rejected up front rather than half-read. */
public class EncryptedPdfNotSupportedException extends UnsupportedPdfFeatureException {

    public EncryptedPdfNotSupportedException(String message) {
        super(message);
    }
}
