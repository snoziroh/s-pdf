package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.reader.PdfPageView;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.UnsupportedPdfFeatureException;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.WeakHashMap;

/**
 * Copies the object graph reachable from a source object or page into a {@link PdfOutputDocument}, without
 * interpreting content streams, fonts or images:
 *
 * <ul>
 *   <li><b>Remapping</b>: every source reference becomes a destination reference. The mapping is keyed by
 *       (source document identity, object number, generation), so objects 12 0 of two different files never collide.</li>
 *   <li><b>Cycles / depth</b>: a destination slot is reserved and mapped <i>before</i> the object is copied, and the
 *       graph is walked breadth-first from a queue, so cycles end and depth costs no stack.</li>
 *   <li><b>Sharing</b>: one source object is copied once per importer however many pages reach it (fonts, images,
 *       ExtGStates, resource dictionaries).</li>
 *   <li><b>Raw streams</b>: stored bytes and the filter entries are copied untouched (no decode, so DCT/JPX/unknown
 *       filters import fine); /Length is dropped and recomputed by the writer.</li>
 *   <li><b>Ownership</b>: stream bytes are copied into the destination while importing, so the source may be closed
 *       right after {@code importPage} returns.</li>
 *   <li><b>Page tree isolation</b>: /Page and /Pages objects reached through generic references (annotation /P,
 *       destinations) are never copied; they resolve to the destination page when that page is imported and to null
 *       otherwise. The source page tree is therefore never dragged along.</li>
 * </ul>
 *
 * Not thread-safe. A source document is held weakly (identity), only to key its mappings.
 */
public final class PdfObjectImporter {

    /** Page entries that belong to the document the page left, not to the page. */
    private static final Set<String> NOT_COPIED = Set.of("Type", "Parent", "Annots", "StructParents", "B");
    private static final List<String> INHERITED = List.of("Resources", "MediaBox", "CropBox", "Rotate");
    private static final int MAX_INHERITANCE_HOPS = 256;

    private final PdfOutputDocument destination;
    private final PdfImportPolicy policy;
    private final PdfManipulationLimits limits;
    private final Map<PdfReadDocument, SourceState> sources = new WeakHashMap<>();

    public PdfObjectImporter(PdfOutputDocument destination, PdfImportPolicy policy, PdfManipulationLimits limits) {
        this.destination = Objects.requireNonNull(destination, "destination");
        this.policy = Objects.requireNonNull(policy, "policy");
        this.limits = Objects.requireNonNull(limits, "limits");
    }

    /** What is known about one source: where its objects went and which of its objects are pages. */
    private static final class SourceState {
        final Map<Long, Integer> mapping = new HashMap<>();
        Set<Long> pageKeys;
    }

    private static long key(PdfIndirectReference reference) {
        return ((long) reference.number() << 16) | reference.generation();
    }

    private SourceState state(PdfReadDocument source) {
        SourceState state = sources.get(source);
        if (state == null) {
            state = new SourceState();
            sources.put(source, state);
            destination.raiseVersion(source.version());
            source.catalog().version().ifPresent(destination::raiseVersion);
        }
        if (state.pageKeys == null) {
            Set<Long> keys = new HashSet<>();
            for (PdfPageView page : source.pages()) {
                if (page.reference() != null) {
                    keys.add(key(page.reference()));
                }
            }
            state.pageKeys = keys;
        }
        return state;
    }

    /**
     * Copies the object {@code reference} designates, and everything reachable from it, returning its destination
     * reference. A page object is not copied (use {@link #importPage}).
     */
    public PdfIndirectReference importObject(PdfReadDocument source, PdfIndirectReference reference) {
        Objects.requireNonNull(reference, "reference");
        Session session = new Session(source);
        PdfIndirectReference result = session.map(reference, 0);
        session.drain();
        session.checkOptionalContent();
        return result;
    }

    /**
     * Copies page {@code index} of {@code source} as a new page whose /Parent is the destination page tree, with
     * inherited /Resources, /MediaBox, /CropBox and /Rotate materialized on the page itself. The caller (normally
     * {@link PdfOutputDocument#importPage}) adds the result to the page tree.
     */
    public PdfIndirectReference importPage(PdfReadDocument source, int index) {
        Session session = new Session(source);
        PdfPageView view = source.page(index);
        PdfDictionary page = view.dictionary();

        int number = pageSlot(session.state, view);
        PdfDictionary.Builder out = PdfDictionary.builder()
                .putName("Type", "Page")
                .put("Parent", destination.pagesReference());
        for (Map.Entry<PdfName, PdfObject> entry : page.entries().entrySet()) {
            if (!NOT_COPIED.contains(entry.getKey().value())) {
                out.put(entry.getKey(), session.copyValue(entry.getValue()));
            }
        }
        for (String inheritable : INHERITED) {
            if (page.get(inheritable) == null) {
                PdfObject inherited = inheritedRaw(source, page, inheritable);
                if (inherited != null) {
                    out.put(inheritable, session.copyValue(inherited));
                } else if (inheritable.equals("MediaBox")) {
                    out.put("MediaBox", PdfArray.ofNumbers(view.mediaBox().llx(), view.mediaBox().lly(),
                            view.mediaBox().urx(), view.mediaBox().ury()));
                }
            }
        }
        PdfObject annots = copyAnnotations(source, session, page, index);
        if (annots != null) {
            out.put("Annots", annots);
        }
        session.drain();
        session.checkOptionalContent();
        destination.set(number, out.build());
        return new PdfIndirectReference(number);
    }

    /** The destination number for a page: the slot a link already reserved, else a fresh one (a repeat import is distinct). */
    private int pageSlot(SourceState state, PdfPageView view) {
        PdfIndirectReference reference = view.reference();
        if (reference != null) {
            Integer existing = state.mapping.get(key(reference));
            if (existing != null && !destination.isFilled(existing)) {
                return existing;
            }
            int fresh = destination.reserve().number();
            if (existing == null) {
                state.mapping.put(key(reference), fresh);
            }
            return fresh;
        }
        return destination.reserve().number();
    }

    private PdfObject copyAnnotations(PdfReadDocument source, Session session, PdfDictionary page, int index) {
        if (!(source.resolve(page.get("Annots")) instanceof PdfArray annotations)) {
            return null;
        }
        List<PdfObject> kept = new ArrayList<>();
        for (PdfObject item : annotations.items()) {
            PdfObject resolved = source.resolve(item);
            if (!(resolved instanceof PdfDictionary annotation)) {
                continue;
            }
            if (PdfName.of("Widget").equals(source.resolve(annotation.get("Subtype")))) {
                if (policy.forms() == PdfImportPolicy.FormPolicy.REJECT) {
                    throw new UnsupportedPdfFeatureException("Page " + index
                            + " has form-field widgets; AcroForm is not imported (policy FormPolicy.REJECT)");
                }
                destination.warn("Form-field widgets were dropped (AcroForm is not imported)");
                continue;
            }
            kept.add(session.copyValue(item));
        }
        return new PdfArray(kept);
    }

    /** The nearest ancestor's own value of an inheritable entry, as stored (so a shared dictionary stays shared). */
    private static PdfObject inheritedRaw(PdfReadDocument source, PdfDictionary page, String key) {
        PdfObject parent = page.get("Parent");
        for (int hops = 0; hops < MAX_INHERITANCE_HOPS; hops++) {
            if (!(source.resolve(parent) instanceof PdfDictionary node)) {
                return null;
            }
            PdfObject value = node.get(key);
            if (value != null && source.resolve(value) != PdfNull.INSTANCE) {
                return value;
            }
            parent = node.get("Parent");
        }
        return null;
    }

    /** One import call: the queue of objects still to copy, with the state of one source. */
    private final class Session {

        private record Pending(PdfIndirectReference source, int number, int depth) {
        }

        final PdfReadDocument source;
        final SourceState state;
        private final ArrayDeque<Pending> queue = new ArrayDeque<>();
        private boolean optionalContent;
        private int currentDepth;

        Session(PdfReadDocument source) {
            Objects.requireNonNull(source, "source");
            this.source = source;
            this.state = state(source);
        }

        PdfIndirectReference map(PdfIndirectReference reference, int depth) {
            Integer existing = state.mapping.get(key(reference));
            if (existing != null) {
                return new PdfIndirectReference(existing);
            }
            if (depth > limits.maxImportDepth()) {
                throw new PdfImportLimitExceededException(
                        "A reference chain is deeper than " + limits.maxImportDepth() + " objects");
            }
            PdfIndirectReference created = destination.reserve();
            state.mapping.put(key(reference), created.number());
            queue.add(new Pending(reference, created.number(), depth));
            return created;
        }

        void drain() {
            while (!queue.isEmpty()) {
                Pending pending = queue.poll();
                currentDepth = pending.depth() + 1;
                if (state.pageKeys.contains(key(pending.source()))) {
                    continue; // a page: the slot stays empty until that page itself is imported
                }
                PdfObject object = source.resolve(pending.source());
                if (object instanceof PdfDictionary dictionary && isTreeNode(dictionary)) {
                    destination.warn("A reference to a page-tree object was dropped");
                    destination.set(pending.number(), PdfNull.INSTANCE);
                } else if (object instanceof PdfStream stream) {
                    destination.set(pending.number(), copyStream(stream));
                } else {
                    destination.set(pending.number(), copyValue(object));
                }
            }
        }

        private boolean isTreeNode(PdfDictionary dictionary) {
            PdfObject type = dictionary.get("Type");
            return PdfName.of("Pages").equals(type) || PdfName.of("Page").equals(type);
        }

        void checkOptionalContent() {
            if (!optionalContent) {
                return;
            }
            if (policy.optionalContent() == PdfImportPolicy.OptionalContentPolicy.REJECT) {
                throw new UnsupportedPdfFeatureException(
                        "The page uses optional content (layers); catalog /OCProperties is not imported "
                                + "(policy OptionalContentPolicy.REJECT)");
            }
            destination.warn("Optional content (layers) was copied without /OCProperties and shows as visible");
            optionalContent = false;
        }

        private PdfStream copyStream(PdfStream stream) {
            PdfDictionary stored = stream.dictionary();
            if (stored.get("OC") != null && source.resolve(stored.get("OC")) != PdfNull.INSTANCE) {
                optionalContent = true;
            }
            PdfDictionary.Builder builder = PdfDictionary.builder();
            stored.entries().forEach((name, value) -> {
                if (!name.value().equals("Length")) {
                    builder.put(name, copyValue(value));
                }
            });
            return stream.withDictionary(builder.build());
        }

        PdfObject copyValue(PdfObject value) {
            return copy(value);
        }

        private PdfObject copy(PdfObject value) {
            return switch (value) {
                case PdfIndirectReference reference -> map(reference, currentDepth);
                case PdfArray array -> {
                    List<PdfObject> items = new ArrayList<>(array.size());
                    for (PdfObject item : array.items()) {
                        items.add(copy(item));
                    }
                    yield new PdfArray(items);
                }
                case PdfDictionary dictionary -> copyDictionary(dictionary);
                case PdfStream stream -> copyStream(stream);
                default -> value;
            };
        }

        private PdfDictionary copyDictionary(PdfDictionary dictionary) {
            PdfObject type = source.resolve(dictionary.get("Type"));
            if (PdfName.of("OCG").equals(type) || PdfName.of("OCMD").equals(type)
                    || (dictionary.get("OC") != null && source.resolve(dictionary.get("OC")) != PdfNull.INSTANCE)) {
                optionalContent = true;
            }
            PdfObject subtype = source.resolve(dictionary.get("Subtype"));
            boolean link = PdfName.of("Link").equals(subtype);
            boolean goTo = PdfName.of("GoTo").equals(source.resolve(dictionary.get("S")));
            PdfDictionary.Builder builder = PdfDictionary.builder();
            for (Map.Entry<PdfName, PdfObject> entry : dictionary.entries().entrySet()) {
                String name = entry.getKey().value();
                if (name.equals("StructParent")) {
                    continue;
                }
                if (link && name.equals("Dest") && isNamedDestination(entry.getValue())) {
                    destination.warn("A link to a named destination was cleared (names are not imported)");
                    continue;
                }
                if (goTo && name.equals("D") && isNamedDestination(entry.getValue())) {
                    destination.warn("A GoTo action to a named destination was cleared (names are not imported)");
                    builder.put(entry.getKey(), PdfNull.INSTANCE);
                    continue;
                }
                builder.put(entry.getKey(), copy(entry.getValue()));
            }
            return builder.build();
        }

        private boolean isNamedDestination(PdfObject value) {
            PdfObject resolved = source.resolve(value);
            return resolved instanceof PdfName || resolved instanceof PdfString;
        }
    }
}
