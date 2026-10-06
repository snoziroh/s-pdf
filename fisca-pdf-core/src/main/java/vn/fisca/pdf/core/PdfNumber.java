package vn.fisca.pdf.core;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A PDF integer or real. Reals are rounded to {@value #MAX_FRACTION_DIGITS} fraction digits so serialization never
 * uses exponent notation, which PDF does not allow.
 */
public record PdfNumber(BigDecimal value) implements PdfObject {

    public static final int MAX_FRACTION_DIGITS = 5;

    public PdfNumber {
        Objects.requireNonNull(value, "value");
        if (value.scale() > MAX_FRACTION_DIGITS) {
            value = value.setScale(MAX_FRACTION_DIGITS, RoundingMode.HALF_UP);
        }
        value = value.signum() == 0 ? BigDecimal.ZERO : value.stripTrailingZeros();
        if (value.scale() < 0) {
            value = value.setScale(0);
        }
    }

    public static PdfNumber of(long value) {
        return new PdfNumber(BigDecimal.valueOf(value));
    }

    public static PdfNumber of(double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("PDF numbers must be finite: " + value);
        }
        return new PdfNumber(BigDecimal.valueOf(value));
    }

    public boolean isInteger() {
        return value.scale() == 0;
    }

    /** The canonical PDF text of this number: plain decimal, no exponent, no trailing zeros. */
    public String toPdf() {
        return value.toPlainString();
    }

    @Override
    public String toString() {
        return toPdf();
    }
}
