package vn.fisca.pdf.manipulation;

/** Text that depends on the page: {@code (pageIndex, pageCount) -> String}, 0-based index. */
@FunctionalInterface
public interface PdfPageNumberFormat {

    String format(int pageIndex, int pageCount);

    static PdfPageNumberFormat constant(String text) {
        return (index, count) -> text;
    }

    /**
     * A pattern with {@code {page}} (index + {@code firstNumber}) and {@code {total}} (page count + firstNumber - 1),
     * e.g. {@code pattern("Trang {page} / {total}", 1)}. No language is built in.
     */
    static PdfPageNumberFormat pattern(String pattern, int firstNumber) {
        return (index, count) -> pattern.replace("{page}", Integer.toString(index + firstNumber))
                .replace("{total}", Integer.toString(count + firstNumber - 1));
    }

    /** The bare number, from 1. */
    static PdfPageNumberFormat plain() {
        return pattern("{page}", 1);
    }
}
