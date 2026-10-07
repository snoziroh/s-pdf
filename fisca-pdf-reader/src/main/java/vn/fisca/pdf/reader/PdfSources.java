package vn.fisca.pdf.reader;

/** Shared range checks and checked arithmetic for offsets and sizes. */
final class PdfSources {

    private PdfSources() {
    }

    static void checkRange(long offset, long len, long length) {
        if (offset < 0 || len < 0 || offset > length || len > length - offset) {
            throw new MalformedPdfException(
                    "Range [" + offset + ", +" + len + ") is outside the file (length " + length + ")");
        }
    }

    static long add(long a, long b) {
        try {
            return Math.addExact(a, b);
        } catch (ArithmeticException e) {
            throw new MalformedPdfException("Offset arithmetic overflow: " + a + " + " + b);
        }
    }

    static long multiply(long a, long b) {
        try {
            return Math.multiplyExact(a, b);
        } catch (ArithmeticException e) {
            throw new MalformedPdfException("Size arithmetic overflow: " + a + " * " + b);
        }
    }

    static int toInt(long value, String what) {
        if (value < 0 || value > Integer.MAX_VALUE) {
            throw new PdfReadLimitExceededException(what + " is too large for memory: " + value);
        }
        return (int) value;
    }
}
