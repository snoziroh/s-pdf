package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfDocumentInfo;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfVersion;
import vn.fisca.pdf.writer.PdfFileWriter;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * The destination: a new document under construction. It owns every object it holds (stream bytes are copied in when a
 * page is imported), so a source may be closed as soon as {@code importPage} returns and before {@link #write}.
 * Sources are never modified.
 *
 * <p>Pages may be imported ({@link #importPage}) or supplied by the caller ({@link #appendPage}) in any mix and order.
 * {@link #write} serializes only what is reachable from the catalog, renumbered in discovery order, as a fresh classic
 * file (new xref, new trailer, flat page tree) with no revision history. Output depends only on the calls made, so it is
 * deterministic. Not thread-safe.
 *
 * <p>Memory: the destination holds the stored bytes of everything it imported until {@link #write}; the file itself is
 * then streamed to the output.
 */
public final class PdfOutputDocument {

    private static final String PRODUCER = "Fisca PDF Manipulation";
    private static final PdfVersion DEFAULT_VERSION = new PdfVersion(1, 7);
    private static final List<String> INFO_KEYS =
            List.of("Title", "Author", "Subject", "Keywords", "Creator", "CreationDate");

    private static final int CATALOG = 1;
    private static final int PAGES = 2;
    private static final int INFO = 3;

    /** Index i holds object number i + 1; {@code null} is a reserved slot that was never filled. */
    private final List<PdfObject> objects = new ArrayList<>();
    private final List<PdfIndirectReference> pageRefs = new ArrayList<>();
    private final Set<String> warnings = new LinkedHashSet<>();
    private final PdfManipulationLimits limits;
    private final PdfObjectImporter importer;
    private long streamBytes;
    private PdfVersion version;

    public PdfOutputDocument() {
        this(PdfManipulationOptions.defaults());
    }

    public PdfOutputDocument(PdfManipulationOptions options) {
        Objects.requireNonNull(options, "options");
        this.limits = options.limits();
        reserve();
        reserve();
        reserve();
        this.importer = new PdfObjectImporter(this, options.policy(), options.limits());
    }

    /** The importer that fills this document; exposed for importing individual objects. */
    public PdfObjectImporter importer() {
        return importer;
    }

    /** Copies page {@code index} of {@code source} (graph and all) to the end of this document. */
    public PdfIndirectReference importPage(PdfReadDocument source, int index) {
        requireRoom();
        PdfIndirectReference page = importer.importPage(source, index);
        pageRefs.add(page);
        return page;
    }

    /**
     * Appends a caller-built page. {@code page} must not carry /Parent (it is set here); objects it references are
     * added with {@link #addObject}.
     */
    public PdfIndirectReference appendPage(PdfDictionary page) {
        Objects.requireNonNull(page, "page");
        if (page.get("Parent") != null) {
            throw new IllegalArgumentException("A page given to appendPage must not have a /Parent");
        }
        requireRoom();
        PdfIndirectReference reference = addObject(page.toBuilder()
                .putName("Type", "Page")
                .put("Parent", new PdfIndirectReference(PAGES))
                .build());
        pageRefs.add(reference);
        return reference;
    }

    /** Adds an object (not a reference) and returns its reference. Streams must not carry /Length. */
    public PdfIndirectReference addObject(PdfObject object) {
        Objects.requireNonNull(object, "object");
        if (object instanceof PdfIndirectReference) {
            throw new IllegalArgumentException("An indirect object cannot directly be a reference");
        }
        PdfIndirectReference reference = reserve();
        set(reference.number(), object);
        return reference;
    }

    public int pageCount() {
        return pageRefs.size();
    }

    /** Features cleared or dropped so far, each once, in the order met. */
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    /** Raises the version written in the header; never lowers it. */
    public void raiseVersion(PdfVersion candidate) {
        if (version == null || candidate.compareTo(version) > 0) {
            version = candidate;
        }
    }

    /** Takes the basic /Info fields of {@code source}; see {@link PdfImportPolicy} for the metadata policy. */
    public void copyInfoFrom(PdfReadDocument source) {
        PdfDocumentInfo info = source.info();
        PdfDictionary.Builder builder = PdfDictionary.builder();
        for (String key : INFO_KEYS) {
            if (source.resolve(info.raw().get(key)) instanceof PdfString string) {
                builder.put(key, string);
            }
        }
        builder.put("Producer", PdfString.ofLatin1(PRODUCER));
        objects.set(INFO - 1, builder.build());
    }

    // ---- used by the importer ------------------------------------------------------------------------------------

    PdfIndirectReference reserve() {
        if (objects.size() >= limits.maxImportedObjects() + INFO) {
            throw new PdfImportLimitExceededException(
                    "The output would exceed " + limits.maxImportedObjects() + " objects");
        }
        objects.add(null);
        return new PdfIndirectReference(objects.size());
    }

    void set(int number, PdfObject object) {
        if (object instanceof PdfStream stream) {
            streamBytes += stream.length();
            if (streamBytes > limits.maxImportedStreamBytes()) {
                throw new PdfImportLimitExceededException(
                        "The output would hold more than " + limits.maxImportedStreamBytes() + " stream bytes");
            }
        }
        objects.set(number - 1, object);
    }

    boolean isFilled(int number) {
        return objects.get(number - 1) != null;
    }

    void warn(String message) {
        warnings.add(message);
    }

    PdfIndirectReference pagesReference() {
        return new PdfIndirectReference(PAGES);
    }

    private void requireRoom() {
        if (pageRefs.size() >= limits.maxOutputPages()) {
            throw new PdfImportLimitExceededException("The output would exceed " + limits.maxOutputPages() + " pages");
        }
    }

    // ---- writing --------------------------------------------------------------------------------------------------

    /** Writes the file; may be called more than once. Needs at least one page. */
    public PdfManipulationReport write(OutputStream out) {
        Objects.requireNonNull(out, "out");
        if (pageRefs.isEmpty()) {
            throw new IllegalStateException("A PDF document needs at least one page");
        }
        objects.set(CATALOG - 1, PdfDictionary.builder()
                .putName("Type", "Catalog")
                .put("Pages", new PdfIndirectReference(PAGES))
                .build());
        objects.set(PAGES - 1, PdfDictionary.builder()
                .putName("Type", "Pages")
                .put("Kids", new PdfArray(new ArrayList<PdfObject>(pageRefs)))
                .put("Count", PdfNumber.of(pageRefs.size()))
                .build());
        if (objects.get(INFO - 1) == null) {
            objects.set(INFO - 1, PdfDictionary.builder().put("Producer", PdfString.ofLatin1(PRODUCER)).build());
        }
        PdfVersion written = version == null ? DEFAULT_VERSION : version;
        try {
            PdfFileWriter.write(compact(), new PdfIndirectReference(CATALOG), new PdfIndirectReference(INFO),
                    written.toString(), out);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return new PdfManipulationReport(pageRefs.size(), written, List.copyOf(warnings));
    }

    /**
     * Keeps what is reachable from the catalog and /Info, numbered in discovery order. A reference to a page that was
     * referenced (by a link) but never imported becomes null; a destination array that starts with one becomes null as a
     * whole, so no destination points at a missing page.
     */
    private List<PdfIndirectObject> compact() {
        int[] renumbered = new int[objects.size() + 1];
        ArrayDeque<Integer> queue = new ArrayDeque<>();
        int[] next = {0};
        assign(CATALOG, renumbered, queue, next);
        assign(PAGES, renumbered, queue, next);
        assign(INFO, renumbered, queue, next);
        List<PdfIndirectObject> result = new ArrayList<>();
        while (!queue.isEmpty()) {
            int old = queue.poll();
            PdfObject rewritten = rewrite(objects.get(old - 1), renumbered, queue, next);
            result.add(new PdfIndirectObject(new PdfIndirectReference(renumbered[old]), rewritten));
        }
        return result;
    }

    private int assign(int old, int[] renumbered, ArrayDeque<Integer> queue, int[] next) {
        if (isDead(old)) {
            return 0;
        }
        if (renumbered[old] == 0) {
            renumbered[old] = ++next[0];
            queue.add(old);
        }
        return renumbered[old];
    }

    private boolean isDead(int number) {
        return number < 1 || number > objects.size() || objects.get(number - 1) == null;
    }

    private PdfObject rewrite(PdfObject object, int[] renumbered, ArrayDeque<Integer> queue, int[] next) {
        return switch (object) {
            case PdfIndirectReference reference -> {
                int target = assign(reference.number(), renumbered, queue, next);
                yield target == 0 ? PdfNull.INSTANCE : new PdfIndirectReference(target);
            }
            case PdfArray array -> {
                if (!array.items().isEmpty() && array.items().get(0) instanceof PdfIndirectReference first
                        && isDead(first.number())) {
                    yield PdfNull.INSTANCE;
                }
                List<PdfObject> items = new ArrayList<>(array.size());
                for (PdfObject item : array.items()) {
                    items.add(rewrite(item, renumbered, queue, next));
                }
                yield new PdfArray(items);
            }
            case PdfDictionary dictionary -> rewriteDictionary(dictionary, renumbered, queue, next);
            case PdfStream stream ->
                    stream.withDictionary(rewriteDictionary(stream.dictionary(), renumbered, queue, next));
            default -> object;
        };
    }

    private PdfDictionary rewriteDictionary(PdfDictionary dictionary, int[] renumbered, ArrayDeque<Integer> queue,
                                            int[] next) {
        PdfDictionary.Builder builder = PdfDictionary.builder();
        dictionary.entries().forEach((key, value) -> builder.put(key, rewrite(value, renumbered, queue, next)));
        return builder.build();
    }
}
