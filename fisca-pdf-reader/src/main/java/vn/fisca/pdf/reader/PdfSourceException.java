package vn.fisca.pdf.reader;

/** The underlying file or stream could not be read (I/O failure, not a problem with the PDF's content). */
public class PdfSourceException extends PdfReadException {

    public PdfSourceException(String message) {
        super(message);
    }

    public PdfSourceException(String message, Throwable cause) {
        super(message, cause);
    }
}
