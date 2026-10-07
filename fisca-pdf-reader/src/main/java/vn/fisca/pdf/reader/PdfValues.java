package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;

import java.math.BigDecimal;

/** Safe conversions from parsed objects to Java primitives; malformed input gives {@code null}/exceptions, never overflow. */
final class PdfValues {

    private PdfValues() {
    }

    /** The value as a long if {@code object} is an integral number that fits; otherwise {@code null}. */
    static Long asLong(PdfObject object) {
        if (object instanceof PdfNumber number) {
            BigDecimal value = number.value();
            if (value.scale() <= 0 || value.stripTrailingZeros().scale() <= 0) {
                try {
                    return value.longValueExact();
                } catch (ArithmeticException e) {
                    return null;
                }
            }
        }
        return null;
    }

    static long requireLong(PdfObject object, String what) {
        Long value = asLong(object);
        if (value == null) {
            throw new MalformedPdfException(what + " must be an integer");
        }
        return value;
    }

    static double requireDouble(PdfObject object, String what) {
        if (object instanceof PdfNumber number) {
            double value = number.value().doubleValue();
            if (Double.isFinite(value)) {
                return value;
            }
        }
        throw new MalformedPdfException(what + " must be a number");
    }
}
