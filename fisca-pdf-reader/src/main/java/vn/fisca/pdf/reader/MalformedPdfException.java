package vn.fisca.pdf.reader;

/** The bytes are not a well-formed PDF, or are damaged beyond what the reader tolerates. */
public class MalformedPdfException extends PdfReadException {

    public MalformedPdfException(String message) {
        super(message);
    }

    public MalformedPdfException(String message, Throwable cause) {
        super(message, cause);
    }
}
