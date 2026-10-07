package vn.fisca.pdf.manipulation;

/** A manipulation request could not be carried out (as opposed to a malformed source, which stays a PdfReadException). */
public class PdfManipulationException extends RuntimeException {

    public PdfManipulationException(String message) {
        super(message);
    }

    public PdfManipulationException(String message, Throwable cause) {
        super(message, cause);
    }
}
