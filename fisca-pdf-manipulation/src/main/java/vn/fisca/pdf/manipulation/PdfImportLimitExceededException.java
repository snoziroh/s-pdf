package vn.fisca.pdf.manipulation;

/** An import exceeded one of the {@link PdfManipulationLimits}. */
public class PdfImportLimitExceededException extends PdfManipulationException {

    public PdfImportLimitExceededException(String message) {
        super(message);
    }
}
