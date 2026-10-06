package vn.fisca.pdf.core;

public record PdfBoolean(boolean value) implements PdfObject {

    public static final PdfBoolean TRUE = new PdfBoolean(true);
    public static final PdfBoolean FALSE = new PdfBoolean(false);

    public static PdfBoolean of(boolean value) {
        return value ? TRUE : FALSE;
    }
}
