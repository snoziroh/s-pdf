package vn.fisca.pdf.manipulation;

import java.util.ArrayList;
import java.util.List;

/** An inclusive range of pages, <b>0-based</b> like every index in this module: {@code of(0, 2)} is the first three pages. */
public record PdfPageRange(int start, int end) {

    public PdfPageRange {
        if (start < 0) {
            throw new IllegalArgumentException("Range start is negative: " + start);
        }
        if (start > end) {
            throw new IllegalArgumentException("Range start " + start + " is after its end " + end);
        }
    }

    public static PdfPageRange of(int start, int end) {
        return new PdfPageRange(start, end);
    }

    public static PdfPageRange single(int page) {
        return new PdfPageRange(page, page);
    }

    public int length() {
        return end - start + 1;
    }

    /** The page indexes in order; fails when the range reaches past a document of {@code pageCount} pages. */
    public List<Integer> pages(int pageCount) {
        if (end >= pageCount) {
            throw new IllegalArgumentException("Range " + start + "-" + end + " is outside a document of " + pageCount
                    + " pages");
        }
        List<Integer> pages = new ArrayList<>(length());
        for (int page = start; page <= end; page++) {
            pages.add(page);
        }
        return pages;
    }
}
