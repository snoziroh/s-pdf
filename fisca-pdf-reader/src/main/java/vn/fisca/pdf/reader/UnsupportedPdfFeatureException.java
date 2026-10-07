package vn.fisca.pdf.reader;

/** The PDF is valid but uses a feature this reader does not support yet. */
public class UnsupportedPdfFeatureException extends PdfReadException {

    public UnsupportedPdfFeatureException(String message) {
        super(message);
    }
}
