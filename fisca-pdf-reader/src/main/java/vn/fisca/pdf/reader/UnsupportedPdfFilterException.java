package vn.fisca.pdf.reader;

/** A stream uses a filter this reader cannot decode; the stored bytes are never returned as if they were decoded. */
public class UnsupportedPdfFilterException extends UnsupportedPdfFeatureException {

    public UnsupportedPdfFilterException(String message) {
        super(message);
    }
}
