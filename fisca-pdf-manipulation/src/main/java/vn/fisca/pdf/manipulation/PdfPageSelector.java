package vn.fisca.pdf.manipulation;

import java.util.Set;

/** Chooses the pages of the output a high-level operation applies to. Indexes are 0-based. */
@FunctionalInterface
public interface PdfPageSelector {

    boolean selects(int pageIndex, int pageCount);

    static PdfPageSelector all() {
        return (index, count) -> true;
    }

    static PdfPageSelector first() {
        return (index, count) -> index == 0;
    }

    static PdfPageSelector last() {
        return (index, count) -> index == count - 1;
    }

    /** Pages numbered 1, 3, 5... (indexes 0, 2, 4...). */
    static PdfPageSelector odd() {
        return (index, count) -> index % 2 == 0;
    }

    /** Pages numbered 2, 4, 6... (indexes 1, 3, 5...). */
    static PdfPageSelector even() {
        return (index, count) -> index % 2 == 1;
    }

    static PdfPageSelector indexes(Integer... indexes) {
        Set<Integer> wanted = Set.of(indexes);
        return (index, count) -> wanted.contains(index);
    }

    static PdfPageSelector range(PdfPageRange range) {
        return (index, count) -> index >= range.start() && index <= range.end();
    }

    default PdfPageSelector and(PdfPageSelector other) {
        return (index, count) -> selects(index, count) && other.selects(index, count);
    }

    default PdfPageSelector negate() {
        return (index, count) -> !selects(index, count);
    }
}
