package vn.fisca.pdf.core;

/** A reference {@code n g R} to an indirect object. */
public record PdfIndirectReference(int number, int generation) implements PdfObject {

    public static final int MAX_GENERATION = 65_535;

    public PdfIndirectReference {
        if (number < 1) {
            throw new IllegalArgumentException("Object number must be positive: " + number);
        }
        if (generation < 0 || generation > MAX_GENERATION) {
            throw new IllegalArgumentException("Generation out of range: " + generation);
        }
    }

    public PdfIndirectReference(int number) {
        this(number, 0);
    }
}
