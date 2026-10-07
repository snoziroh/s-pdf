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
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.writer.PdfDocumentWriter;
import vn.fisca.pdf.writer.PdfFileWriter;
import vn.fisca.pdf.writer.PdfImageXObjects;

import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Map;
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
    private final Map<Integer, PdfPageEditor> editors = new HashMap<>();
    private final Map<String, FontEntry> fonts = new LinkedHashMap<>();
    private final List<FontEntry> embeddedFonts = new ArrayList<>();
    private final Map<String, PdfIndirectReference> images = new HashMap<>();
    private final Map<String, PdfIndirectReference> alphaStates = new HashMap<>();
    /** Null until something sets or reads the metadata; then written as /Info. */
    private Map<PdfName, PdfObject> info;
    private PdfIndirectReference saveStateStream;
    private PdfIndirectReference restoreStateStream;
    private long streamBytes;
    private long fontBytes;
    private long imageBytes;
    private long contentBytes;
    private PdfVersion version;

    private record FontEntry(PdfOverlayFont font, PdfIndirectReference reference) {
    }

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

    /** Takes the basic /Info fields of {@code source} (the merge policy); see {@link PdfImportPolicy}. */
    public void copyInfoFrom(PdfReadDocument source) {
        PdfDocumentInfo sourceInfo = source.info();
        info = new LinkedHashMap<>();
        for (String key : INFO_KEYS) {
            if (source.resolve(sourceInfo.raw().get(key)) instanceof PdfString string) {
                info.put(PdfName.of(key), string);
            }
        }
        info.put(PdfName.of("Producer"), PdfString.ofLatin1(PRODUCER));
    }

    /**
     * Takes every text/number/name/boolean /Info entry of {@code source}, custom keys and /Producer included (the
     * editing policy: nothing is lost unless the caller removes it). Entries of other types are dropped with a warning.
     */
    public void copyInfoPreserving(PdfReadDocument source) {
        info = new LinkedHashMap<>();
        source.info().raw().entries().forEach((key, value) -> {
            PdfObject resolved = source.resolve(value);
            if (resolved instanceof PdfString || resolved instanceof PdfName || resolved instanceof PdfNumber
                    || resolved instanceof PdfBoolean) {
                info.put(key, resolved);
            } else {
                warn("Info entry /" + key.value() + " was dropped (not a simple value)");
            }
        });
    }

    /** The /Info editor; creates an empty dictionary when none was taken from a source. */
    public PdfMetadataEditor metadata() {
        if (info == null) {
            info = new LinkedHashMap<>();
        }
        return new PdfMetadataEditor(info);
    }

    /** Raises the header version to at least {@code candidate} (alias of {@link #raiseVersion}). */
    public void requireVersion(PdfVersion candidate) {
        raiseVersion(candidate);
    }

    /** The editor of output page {@code index} (0-based); created on first use and then reused. */
    public PdfPageEditor page(int index) {
        if (index < 0 || index >= pageRefs.size()) {
            throw new IllegalArgumentException("Page " + index + " is outside an output of " + pageRefs.size() + " pages");
        }
        return editors.computeIfAbsent(index, i -> new PdfPageEditor(this, i, pageRefs.get(i).number()));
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

    PdfManipulationLimits limits() {
        return limits;
    }

    PdfObject objectAt(int number) {
        return objects.get(number - 1);
    }

    void replaceObject(int number, PdfObject object) {
        objects.set(number - 1, object);
    }

    /** A reference followed inside this document; anything else is returned as is, a dangling reference as null. */
    PdfObject resolveLocal(PdfObject object) {
        if (object instanceof PdfIndirectReference reference) {
            return reference.number() >= 1 && reference.number() <= objects.size() ? objects.get(reference.number() - 1) : null;
        }
        return object;
    }

    PdfIndirectReference addContentStream(byte[] content) {
        contentBytes += content.length;
        if (contentBytes > limits.maxAddedContentBytes()) {
            throw new PdfImportLimitExceededException("Added content would exceed " + limits.maxAddedContentBytes() + " bytes");
        }
        return addObject(PdfStream.of(PdfDictionary.empty(), content));
    }

    PdfIndirectReference saveStateStream() {
        if (saveStateStream == null) {
            saveStateStream = addObject(PdfStream.of(PdfDictionary.empty(), "q\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        }
        return saveStateStream;
    }

    PdfIndirectReference restoreStateStream() {
        if (restoreStateStream == null) {
            restoreStateStream = addObject(PdfStream.of(PdfDictionary.empty(), "Q\n".getBytes(java.nio.charset.StandardCharsets.US_ASCII)));
        }
        return restoreStateStream;
    }

    /** One font object per standard name / per TTF content in this document; returns the instance that owns the CIDs. */
    PdfOverlayFont canonicalFont(PdfOverlayFont font) {
        FontEntry entry = fonts.get(font.key());
        if (entry == null) {
            if (font.isEmbedded()) {
                fontBytes += font.embeddedBytes();
                if (fontBytes > limits.maxEmbeddedFontBytes()) {
                    throw new PdfImportLimitExceededException("Added fonts would exceed " + limits.maxEmbeddedFontBytes() + " bytes");
                }
                entry = new FontEntry(font, reserve());
                embeddedFonts.add(entry);
            } else {
                entry = new FontEntry(font, addObject(PdfDictionary.builder()
                        .putName("Type", "Font")
                        .putName("Subtype", "Type1")
                        .putName("BaseFont", font.standard().baseFont())
                        .putName("Encoding", "WinAnsiEncoding")
                        .build()));
            }
            fonts.put(font.key(), entry);
        }
        return entry.font();
    }

    PdfIndirectReference fontReference(PdfOverlayFont canonical) {
        return fonts.get(canonical.key()).reference();
    }

    PdfIndirectReference imageReference(PdfOverlayImage image) {
        PdfIndirectReference existing = images.get(image.key());
        if (existing != null) {
            return existing;
        }
        imageBytes += image.storedBytes();
        if (imageBytes > limits.maxEmbeddedImageBytes()) {
            throw new PdfImportLimitExceededException("Added images would exceed " + limits.maxEmbeddedImageBytes() + " bytes");
        }
        PdfIndirectReference reference;
        if (image.isJpeg()) {
            reference = addObject(PdfImageXObjects.jpeg(image.width(), image.height(), image.jpegComponents(), image.jpeg()));
        } else {
            PdfImageXObjects.Image made = PdfImageXObjects.rgb(image.width(), image.height(), image.rgb(), image.alpha());
            PdfStream stream = made.image();
            if (made.softMask() != null) {
                PdfIndirectReference mask = addObject(made.softMask());
                stream = stream.withDictionary(stream.dictionary().with("SMask", mask));
                requireVersion(PdfPageEditor.TRANSPARENCY);
            }
            reference = addObject(stream);
        }
        images.put(image.key(), reference);
        return reference;
    }

    PdfIndirectReference alphaReference(boolean fill, double alpha) {
        if (!Double.isFinite(alpha) || alpha < 0 || alpha > 1) {
            throw new IllegalArgumentException("Opacity must be within [0,1]: " + alpha);
        }
        PdfNumber value = PdfNumber.of(alpha);
        requireVersion(PdfPageEditor.TRANSPARENCY);
        return alphaStates.computeIfAbsent((fill ? "ca " : "CA ") + value.toPdf(), key -> addObject(
                PdfDictionary.builder().putName("Type", "ExtGState").put(fill ? "ca" : "CA", value).build()));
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
        List<PdfObject> work = new ArrayList<>(objects);
        work.set(CATALOG - 1, PdfDictionary.builder()
                .putName("Type", "Catalog")
                .put("Pages", new PdfIndirectReference(PAGES))
                .build());
        work.set(PAGES - 1, PdfDictionary.builder()
                .putName("Type", "Pages")
                .put("Kids", new PdfArray(new ArrayList<PdfObject>(pageRefs)))
                .put("Count", PdfNumber.of(pageRefs.size()))
                .build());
        PdfDictionary.Builder infoBuilder = PdfDictionary.builder();
        if (info == null) {
            infoBuilder.put("Producer", PdfString.ofLatin1(PRODUCER));
        } else {
            info.forEach(infoBuilder::put);
        }
        work.set(INFO - 1, infoBuilder.build());
        PdfDocumentWriter.ObjectSink sink = new PdfDocumentWriter.ObjectSink() {
            @Override
            public PdfIndirectReference add(PdfObject object) {
                work.add(object);
                return new PdfIndirectReference(work.size());
            }

            @Override
            public PdfIndirectReference addStream(PdfDictionary dictionary, byte[] data) {
                return add(PdfStream.of(dictionary.with("Filter", PdfName.of("FlateDecode")),
                        PdfImageXObjects.deflate(data)));
            }
        };
        for (FontEntry entry : embeddedFonts) {
            work.set(entry.reference().number() - 1, entry.font().trueTypeFont().build(sink));
        }
        PdfVersion written = version == null ? DEFAULT_VERSION : version;
        try {
            PdfFileWriter.write(new Compactor(work).compact(), new PdfIndirectReference(CATALOG),
                    new PdfIndirectReference(INFO), written.toString(), out);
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
    private static final class Compactor {

        private final List<PdfObject> objects;
        private final int[] renumbered;
        private final ArrayDeque<Integer> queue = new ArrayDeque<>();
        private int next;

        Compactor(List<PdfObject> objects) {
            this.objects = objects;
            this.renumbered = new int[objects.size() + 1];
        }

        List<PdfIndirectObject> compact() {
            assign(CATALOG);
            assign(PAGES);
            assign(INFO);
            List<PdfIndirectObject> result = new ArrayList<>();
            while (!queue.isEmpty()) {
                int old = queue.poll();
                PdfObject rewritten = rewrite(objects.get(old - 1));
                result.add(new PdfIndirectObject(new PdfIndirectReference(renumbered[old]), rewritten));
            }
            return result;
        }

        private int assign(int old) {
            if (isDead(old)) {
                return 0;
            }
            if (renumbered[old] == 0) {
                renumbered[old] = ++next;
                queue.add(old);
            }
            return renumbered[old];
        }

        private boolean isDead(int number) {
            return number < 1 || number > objects.size() || objects.get(number - 1) == null;
        }

        private PdfObject rewrite(PdfObject object) {
            return switch (object) {
                case PdfIndirectReference reference -> {
                    int target = assign(reference.number());
                    yield target == 0 ? PdfNull.INSTANCE : new PdfIndirectReference(target);
                }
                case PdfArray array -> {
                    if (!array.items().isEmpty() && array.items().get(0) instanceof PdfIndirectReference first
                            && isDead(first.number())) {
                        yield PdfNull.INSTANCE;
                    }
                    List<PdfObject> items = new ArrayList<>(array.size());
                    for (PdfObject item : array.items()) {
                        items.add(rewrite(item));
                    }
                    yield new PdfArray(items);
                }
                case PdfDictionary dictionary -> rewriteDictionary(dictionary);
                case PdfStream stream -> stream.withDictionary(rewriteDictionary(stream.dictionary()));
                default -> object;
            };
        }

        private PdfDictionary rewriteDictionary(PdfDictionary dictionary) {
            PdfDictionary.Builder builder = PdfDictionary.builder();
            dictionary.entries().forEach((key, value) -> builder.put(key, rewrite(value)));
            return builder.build();
        }
    }
}
