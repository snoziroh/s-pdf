package vn.fisca.pdf.core;

import java.util.Objects;

/** A PDF name object. The value is stored without the leading solidus and without #-escapes. */
public record PdfName(String value) implements PdfObject {

    public PdfName {
        Objects.requireNonNull(value, "value");
        if (value.indexOf('\0') >= 0) {
            throw new IllegalArgumentException("A PDF name cannot contain NUL");
        }
    }

    public static PdfName of(String value) {
        return new PdfName(value);
    }
}
