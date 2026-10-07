package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.reader.PdfReadDocument;

import java.io.IOException;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Page-level operations on existing PDFs. Each call reads the (unmodified) sources, imports the chosen pages' object
 * graphs into a new document and writes it as a fresh rewrite: no incremental history, no unreachable objects. Page
 * indexes are <b>0-based</b>; the pages of a request are never de-duplicated or reordered unless the operation says so.
 *
 * <p>An invalid request (null, empty result, index out of range) is an {@link IllegalArgumentException}; a source that
 * is already closed is an {@link IllegalStateException}; a malformed or encrypted source keeps the reader's exception.
 * Output streams are the caller's and are not closed, except the parts a {@link PdfSplitTarget} opens.
 *
 * <p>What happens to forms, outlines, tagging, layers and metadata is stated in {@link PdfImportPolicy}.
 */
public final class PdfManipulation {

    private PdfManipulation() {
    }

    /** Output = the listed pages, in the listed order (repeats allowed). */
    public static PdfManipulationReport extract(PdfReadDocument source, List<Integer> pages, OutputStream output) {
        return extract(source, pages, output, PdfManipulationOptions.defaults());
    }

    public static PdfManipulationReport extract(PdfReadDocument source, List<Integer> pages, OutputStream output,
                                                PdfManipulationOptions options) {
        Objects.requireNonNull(pages, "pages");
        int count = pageCount(source);
        if (pages.isEmpty()) {
            throw new IllegalArgumentException("No pages requested: the output would have no pages");
        }
        for (Integer page : pages) {
            checkIndex(page, count);
        }
        return build(List.of(source), List.of(pages), output, options);
    }

    /** Output = every page except the listed ones, in source order. Deleting every page is rejected. */
    public static PdfManipulationReport delete(PdfReadDocument source, Collection<Integer> deleted,
                                               OutputStream output) {
        return delete(source, deleted, output, PdfManipulationOptions.defaults());
    }

    public static PdfManipulationReport delete(PdfReadDocument source, Collection<Integer> deleted,
                                               OutputStream output, PdfManipulationOptions options) {
        Objects.requireNonNull(deleted, "deleted");
        int count = pageCount(source);
        BitSet gone = new BitSet(count);
        for (Integer page : deleted) {
            checkIndex(page, count);
            gone.set(page);
        }
        List<Integer> kept = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            if (!gone.get(i)) {
                kept.add(i);
            }
        }
        if (kept.isEmpty()) {
            throw new IllegalArgumentException("Deleting every page would leave an empty document");
        }
        return build(List.of(source), List.of(kept), output, options);
    }

    /** Output = all pages in {@code order}, which must be a permutation of 0..pageCount-1. */
    public static PdfManipulationReport reorder(PdfReadDocument source, List<Integer> order, OutputStream output) {
        return reorder(source, order, output, PdfManipulationOptions.defaults());
    }

    public static PdfManipulationReport reorder(PdfReadDocument source, List<Integer> order, OutputStream output,
                                                PdfManipulationOptions options) {
        Objects.requireNonNull(order, "order");
        int count = pageCount(source);
        if (order.size() != count) {
            throw new IllegalArgumentException("A reorder must list every page exactly once: " + order.size()
                    + " given for " + count + " pages");
        }
        BitSet seen = new BitSet(count);
        for (Integer page : order) {
            checkIndex(page, count);
            if (seen.get(page)) {
                throw new IllegalArgumentException("Page " + page + " appears twice in the new order");
            }
            seen.set(page);
        }
        return build(List.of(source), List.of(order), output, options);
    }

    /** Output = all pages, with {@code page} followed by {@code copies} further copies of itself. */
    public static PdfManipulationReport duplicate(PdfReadDocument source, int page, int copies, OutputStream output) {
        return duplicate(source, page, copies, output, PdfManipulationOptions.defaults());
    }

    public static PdfManipulationReport duplicate(PdfReadDocument source, int page, int copies, OutputStream output,
                                                  PdfManipulationOptions options) {
        int count = pageCount(source);
        checkIndex(page, count);
        if (copies < 1) {
            throw new IllegalArgumentException("copies must be at least 1: " + copies);
        }
        List<Integer> pages = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            pages.add(i);
            if (i == page) {
                for (int copy = 0; copy < copies; copy++) {
                    pages.add(i);
                }
            }
        }
        return build(List.of(source), List.of(pages), output, options);
    }

    /** Output = all pages of every source, sources in list order. The same document may appear more than once. */
    public static PdfManipulationReport merge(List<PdfReadDocument> sources, OutputStream output) {
        return merge(sources, output, PdfManipulationOptions.defaults());
    }

    public static PdfManipulationReport merge(List<PdfReadDocument> sources, OutputStream output,
                                              PdfManipulationOptions options) {
        Objects.requireNonNull(sources, "sources");
        if (sources.isEmpty()) {
            throw new IllegalArgumentException("Nothing to merge: the source list is empty");
        }
        List<List<Integer>> all = new ArrayList<>();
        for (PdfReadDocument source : sources) {
            int count = pageCount(source);
            List<Integer> pages = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                pages.add(i);
            }
            all.add(pages);
        }
        return build(sources, all, output, options);
    }

    /**
     * One output per range, in order; ranges may overlap and are validated before the first output is opened. Each
     * part is built and written on its own, so only one part is in memory at a time.
     */
    public static List<PdfManipulationReport> split(PdfReadDocument source, List<PdfPageRange> ranges,
                                                    PdfSplitTarget target) throws IOException {
        return split(source, ranges, target, PdfManipulationOptions.defaults());
    }

    public static List<PdfManipulationReport> split(PdfReadDocument source, List<PdfPageRange> ranges,
                                                    PdfSplitTarget target, PdfManipulationOptions options)
            throws IOException {
        Objects.requireNonNull(ranges, "ranges");
        Objects.requireNonNull(target, "target");
        int count = pageCount(source);
        if (ranges.isEmpty()) {
            throw new IllegalArgumentException("No ranges to split into");
        }
        List<List<Integer>> parts = new ArrayList<>();
        for (PdfPageRange range : ranges) {
            parts.add(range.pages(count));
        }
        List<PdfManipulationReport> reports = new ArrayList<>();
        for (int part = 0; part < parts.size(); part++) {
            try (OutputStream out = target.open(part, ranges.get(part))) {
                reports.add(build(List.of(source), List.of(parts.get(part)), out, options));
            }
        }
        return reports;
    }

    /** Splits into consecutive parts of {@code pagesPerPart} pages (the last may be shorter). */
    public static List<PdfManipulationReport> splitEvery(PdfReadDocument source, int pagesPerPart,
                                                         PdfSplitTarget target) throws IOException {
        if (pagesPerPart < 1) {
            throw new IllegalArgumentException("pagesPerPart must be at least 1: " + pagesPerPart);
        }
        int count = pageCount(source);
        List<PdfPageRange> ranges = new ArrayList<>();
        for (int start = 0; start < count; start += pagesPerPart) {
            ranges.add(PdfPageRange.of(start, Math.min(start + pagesPerPart, count) - 1));
        }
        return split(source, ranges, target);
    }

    /**
     * Opens {@code source} for editing: every page imported in order, and the whole /Info (custom keys, /Producer)
     * preserved, unlike the merge/extract policy that keeps only the basic fields. Add watermarks, numbers, stamps or
     * metadata changes to the result, then {@link PdfOutputDocument#write}. The source may be closed before writing.
     */
    public static PdfOutputDocument edit(PdfReadDocument source) {
        return edit(source, PdfManipulationOptions.defaults());
    }

    public static PdfOutputDocument edit(PdfReadDocument source, PdfManipulationOptions options) {
        Objects.requireNonNull(options, "options");
        int count = pageCount(source);
        PdfOutputDocument document = new PdfOutputDocument(options);
        document.copyInfoPreserving(source);
        for (int page = 0; page < count; page++) {
            document.importPage(source, page);
        }
        return document;
    }

    private static PdfManipulationReport build(List<PdfReadDocument> sources, List<List<Integer>> pages,
                                               OutputStream output, PdfManipulationOptions options) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(options, "options");
        PdfOutputDocument document = new PdfOutputDocument(options);
        document.copyInfoFrom(sources.get(0));
        for (int i = 0; i < sources.size(); i++) {
            for (int page : pages.get(i)) {
                document.importPage(sources.get(i), page);
            }
        }
        return document.write(output);
    }

    /** The page count; also what makes a closed or null source fail before anything else happens. */
    private static int pageCount(PdfReadDocument source) {
        Objects.requireNonNull(source, "source");
        return source.pageCount();
    }

    private static void checkIndex(Integer page, int count) {
        if (page == null || page < 0 || page >= count) {
            throw new IllegalArgumentException("Page " + page + " is outside a document of " + count + " pages");
        }
    }
}
