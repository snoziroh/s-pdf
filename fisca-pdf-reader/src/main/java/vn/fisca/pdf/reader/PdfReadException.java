package vn.fisca.pdf.reader;

/** Base of every failure caused by the PDF being read (as opposed to a bug in the caller or in this library). */
public class PdfReadException extends RuntimeException {

    public PdfReadException(String message) {
        super(message);
    }

    public PdfReadException(String message, Throwable cause) {
        super(message, cause);
    }
}
