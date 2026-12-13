package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.util.List;
import java.util.Optional;

/**
 * An open, read-only PDF. It owns the byte source (file channel or in-memory bytes, plus the temp file of a spooled
 * InputStream), the parsed-object cache and the decoded object-stream cache, all released by {@link #close()}.
 * After close every operation that needs the source throws {@link IllegalStateException}.
 *
 * <p><b>Thread safety:</b> a document is NOT thread-safe (its caches are unsynchronized); use one thread per
 * document or synchronize externally. Distinct documents are fully independent and may be read concurrently.
 *
 * <p>All values handed out are immutable ({@link PdfDictionary}, {@link PdfArray}) or defensive copies
 * ({@link PdfStream#data()}); inner indirect references stay unresolved until {@link #resolve(PdfObject)} is called.
 */
public final class PdfReadDocument implements AutoCloseable {

    private final PdfSource source;
    private final PdfVersion version;
    private final PdfReadLimits limits;
    private final PdfXrefTable xref;
    private final PdfDictionary trailer;
    private final int revisions;
    private final PdfObjectResolver resolver;
    private final PdfCatalog catalog;
    private List<PdfPageView> pages;
    private PdfDocumentInfo info;
    private boolean closed;

    PdfReadDocument(PdfSource source, PdfVersion version, PdfReadLimits limits, PdfXrefLoader.Loaded loaded,
                    PdfObjectResolver resolver) {
        this.source = source;
        this.version = version;
        this.limits = limits;
        this.xref = loaded.table();
        this.trailer = loaded.trailer();
        this.revisions = loaded.revisions();
        this.resolver = resolver;
        this.catalog = loadCatalog();
    }

    private PdfCatalog loadCatalog() {
        PdfIndirectReference root = (PdfIndirectReference) trailer.get("Root");
        PdfObject object = resolver.resolve(root);
        if (!(object instanceof PdfDictionary dictionary)) {
            throw new MalformedPdfException("Trailer /Root does not designate a dictionary");
        }
        PdfObject type = dictionary.get("Type");
        if (type != null && !PdfName.of("Catalog").equals(type)) {
            throw new MalformedPdfException("Trailer /Root is not a /Catalog");
        }
        return new PdfCatalog(this, root, dictionary);
    }

    /** The version from the file header (the catalog's /Version may declare a later one). */
    public PdfVersion version() {
        requireOpen();
        return version;
    }

    public PdfCatalog catalog() {
        requireOpen();
        return catalog;
    }

    /** The merged trailer: the newest revision's entries, with /Root /Info /ID /Size filled from older ones if absent. */
    public PdfDictionary trailer() {
        requireOpen();
        return trailer;
    }

    /** Number of cross-reference sections (revisions) found: 1 for a file never incrementally updated. */
    public int revisionCount() {
        return revisions;
    }

    /** Cross-reference entries (including free ones) of the newest-wins merged table. */
    public PdfXrefTable xref() {
        requireOpen();
        return xref;
    }

    public int pageCount() {
        return pages().size();
    }

    /** Page {@code index} (zero-based) in document order. */
    public PdfPageView page(int index) {
        List<PdfPageView> all = pages();
        if (index < 0 || index >= all.size()) {
            throw new IndexOutOfBoundsException("Page " + index + " of " + all.size());
        }
        return all.get(index);
    }

    /** All pages in document order, from walking the tree (the first call walks it; later calls reuse the result). */
    public List<PdfPageView> pages() {
        requireOpen();
        if (pages == null) {
            pages = new PdfPageTree(this, resolver, limits).load(catalog.dictionary().get("Pages"));
        }
        return pages;
    }

    /** The /Info dictionary's basic fields; empty fields when the document has no (usable) /Info. */
    public PdfDocumentInfo info() {
        requireOpen();
        if (info == null) {
            info = loadInfo();
        }
        return info;
    }

    private PdfDocumentInfo loadInfo() {
        if (!(resolver.deref(trailer.get("Info")) instanceof PdfDictionary dictionary)) {
            return PdfDocumentInfo.empty();
        }
        return new PdfDocumentInfo(text(dictionary, "Title"), text(dictionary, "Author"), text(dictionary, "Subject"),
                text(dictionary, "Keywords"), text(dictionary, "Creator"), text(dictionary, "Producer"),
                text(dictionary, "CreationDate"), text(dictionary, "ModDate"), dictionary);
    }

    private String text(PdfDictionary dictionary, String key) {
        return resolver.deref(dictionary.get(key)) instanceof PdfString string
                ? PdfTextStrings.decode(string.bytes()) : null;
    }

    /** The trailer /ID pair, when present and well formed. */
    public Optional<PdfDocumentId> documentId() {
        requireOpen();
        if (resolver.deref(trailer.get("ID")) instanceof PdfArray array && array.size() == 2
                && resolver.deref(array.items().get(0)) instanceof PdfString first
                && resolver.deref(array.items().get(1)) instanceof PdfString second) {
            return Optional.of(new PdfDocumentId(first.bytes(), second.bytes()));
        }
        return Optional.empty();
    }

    /** Follows a reference (loading and caching the object); any other object, and {@code null}, is returned as is. */
    public PdfObject resolve(PdfObject object) {
        requireOpen();
        return resolver.deref(object);
    }

    /** The stream's bytes after its /Filter chain; unsupported filters raise {@link UnsupportedPdfFilterException}. */
    public byte[] decode(PdfStream stream) {
        requireOpen();
        return resolver.decode(stream);
    }

    /**
     * The stream's bytes after its general-purpose filters, stopping before the first image codec (DCT, JPX, CCITT,
     * JBIG2) or unknown filter; see {@link PdfPartialDecode}.
     */
    public PdfPartialDecode decodePartially(PdfStream stream) {
        requireOpen();
        return resolver.decodePartially(stream);
    }

    PdfObjectResolver resolver() {
        return resolver;
    }

    void requireOpen() {
        if (closed) {
            throw new IllegalStateException("The PDF document is closed");
        }
    }

    public boolean isClosed() {
        return closed;
    }

    @Override
    public void close() {
        if (!closed) {
            closed = true;
            source.close();
        }
    }
}
