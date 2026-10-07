package vn.fisca.pdf.reader;

/** A configured {@link PdfReadLimits} value was exceeded (file too large, decompression bomb, too many objects...). */
public class PdfReadLimitExceededException extends PdfReadException {

    public PdfReadLimitExceededException(String message) {
        super(message);
    }
}
