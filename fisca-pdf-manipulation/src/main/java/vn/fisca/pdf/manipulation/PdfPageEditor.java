package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfRectangle;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.extract.PdfTextEraser;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfVersion;
import vn.fisca.pdf.writer.PdfImageXObjects;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Consumer;

/**
 * Adds content before and after the original content of one page of a {@link PdfOutputDocument}, without touching the
 * original streams.
 *
 * <p><b>Composition.</b> {@code /Contents} becomes the array {@code [underlays..., q, original streams..., Q,
 * overlays...]}: the original streams are referenced as they are (never decoded, concatenated or rewritten) and are
 * bracketed by {@code q}/{@code Q}, so whatever state they leave behind (CTM, colours, clip, ExtGState) is gone before an
 * overlay starts. Every added stream is itself {@code q ... Q}. Underlays keep their insertion order and sit under the
 * original; overlays keep theirs and the later one is on top. Text extraction follows stream order, so underlay text is
 * extracted before the page's own text. The one exception is {@link #eraseText}, which replaces the original streams
 * with a rewritten copy.
 *
 * <p><b>Resources.</b> Copy-on-write: the first time the page needs a new resource its {@code /Resources} becomes a
 * private direct dictionary, and only the category being changed ({@code /Font}, {@code /XObject}, {@code /ExtGState})
 * is cloned; every entry still points at the shared objects, and other pages that shared the old dictionary are not
 * affected. New names are {@code FiscaF1..}, {@code FiscaIm1..}, {@code FiscaGS1..}, skipping any name already present.
 */
public final class PdfPageEditor {

    private final PdfOutputDocument output;
    private final int index;
    private final int number;
    private final PdfPageGeometry geometry;
    private List<PdfObject> original;
    private final List<PdfIndirectReference> underlays = new ArrayList<>();
    private final List<PdfIndirectReference> overlays = new ArrayList<>();
    private final Map<String, Map<PdfIndirectReference, PdfName>> assigned = new LinkedHashMap<>();
    private final Map<String, Integer> counters = new HashMap<>();
    private boolean ownsResources;
    private boolean drawing;

    PdfPageEditor(PdfOutputDocument output, int index, int number) {
        this.output = output;
        this.index = index;
        this.number = number;
        PdfDictionary page = page();
        this.geometry = readGeometry(page);
        this.original = originalContents(page);
    }

    public int pageIndex() {
        return index;
    }

    public PdfPageGeometry geometry() {
        return geometry;
    }

    /** Draws beneath the original content, in raw page coordinates. */
    public void underlay(Consumer<PdfOverlayCanvas> drawing) {
        add(PdfLayer.UNDERLAY, PdfCoordinateSpace.RAW, drawing);
    }

    /** Draws above the original content, in raw page coordinates. */
    public void overlay(Consumer<PdfOverlayCanvas> drawing) {
        add(PdfLayer.OVERLAY, PdfCoordinateSpace.RAW, drawing);
    }

    public void add(PdfLayer layer, PdfCoordinateSpace space, Consumer<PdfOverlayCanvas> drawing) {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(space, "space");
        Objects.requireNonNull(drawing, "drawing");
        if (this.drawing) {
            throw new IllegalStateException("An overlay callback must not edit the page it is drawing on");
        }
        List<PdfIndirectReference> target = layer == PdfLayer.UNDERLAY ? underlays : overlays;
        if (underlays.size() + overlays.size() >= output.limits().maxOverlayStreamsPerPage()) {
            throw new PdfImportLimitExceededException("A page may get at most "
                    + output.limits().maxOverlayStreamsPerPage() + " added content streams");
        }
        PdfObject pageBefore = output.objectAt(number);
        Map<String, Map<PdfIndirectReference, PdfName>> namesBefore = copyNames();
        Map<String, Integer> countersBefore = new HashMap<>(counters);
        boolean ownedBefore = ownsResources;
        this.drawing = true;
        try {
            PdfOverlayCanvas canvas = new PdfOverlayCanvas(this, space);
            drawing.accept(canvas);
            target.add(output.addContentStream(canvas.finish()));
            recompose();
        } catch (RuntimeException e) {
            output.replaceObject(number, pageBefore);
            assigned.clear();
            assigned.putAll(namesBefore);
            counters.clear();
            counters.putAll(countersBefore);
            ownsResources = ownedBefore;
            throw e;
        } finally {
            this.drawing = false;
        }
    }

    /**
     * Removes for real the text drawn inside {@code regions} (display space of the source page: points, origin at the
     * top-left of the crop box as displayed, y down), so it can be neither seen nor copied nor found by search; the
     * rest of the page is kept as it was, other text at its exact position. The original content streams are replaced
     * by one rewritten stream; forms that held removed text are drawn from new copies, so other pages that share them
     * keep their text. Call it before or after adding overlays, but at most once per page is typical.
     *
     * @param source     the document this page was imported from
     * @param sourcePage the page of {@code source} this page is a copy of
     * @return how many glyphs were removed; 0 leaves the page untouched
     */
    public int eraseText(PdfReadDocument source, int sourcePage, List<PdfTextEraser.Region> regions) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(regions, "regions");
        if (drawing) {
            throw new IllegalStateException("An overlay callback must not edit the page it is drawing on");
        }
        PdfTextEraser.Rewrite rewrite = new PdfTextEraser(source).erase(sourcePage, regions);
        if (rewrite == null) {
            return 0;
        }
        PdfObject pageBefore = output.objectAt(number);
        List<PdfObject> originalBefore = original;
        boolean ownedBefore = ownsResources;
        try {
            PdfDictionary resources = dictionary(page().get("Resources"));
            for (Map.Entry<String, PdfTextEraser.FormCopy> form : rewrite.forms().entrySet()) {
                putResource("XObject", PdfName.of(form.getKey()), copyForm(source, form.getValue(), resources));
            }
            original = List.of(addContent(PdfDictionary.empty(), rewrite.content()));
            recompose();
            return rewrite.erased();
        } catch (RuntimeException e) {
            output.replaceObject(number, pageBefore);
            original = originalBefore;
            ownsResources = ownedBefore;
            throw e;
        }
    }

    private PdfIndirectReference copyForm(PdfReadDocument source, PdfTextEraser.FormCopy copy,
                                          PdfDictionary parentResources) {
        PdfIndirectReference imported = output.importer().importObject(source, copy.source());
        if (!(output.resolveLocal(imported) instanceof PdfStream form)) {
            throw new PdfManipulationException("Form XObject " + copy.source() + " could not be copied");
        }
        PdfDictionary dictionary = form.dictionary().toBuilder()
                .remove("Length").remove("Filter").remove("DecodeParms").remove("DL").build();
        if (!copy.content().forms().isEmpty()) {
            // A form without /Resources uses its parent's; the copy then gets its own, so the new names can go there
            PdfObject own = dictionary.get("Resources");
            PdfDictionary resources = own != null ? dictionary(own) : parentResources;
            PdfDictionary xobjects = dictionary(resources.get("XObject"));
            PdfDictionary.Builder added = xobjects.toBuilder();
            for (Map.Entry<String, PdfTextEraser.FormCopy> inner : copy.content().forms().entrySet()) {
                added.put(PdfName.of(inner.getKey()), copyForm(source, inner.getValue(), resources));
            }
            dictionary = dictionary.with("Resources", resources.with("XObject", added.build()));
        }
        return addContent(dictionary, copy.content().content());
    }

    private PdfIndirectReference addContent(PdfDictionary dictionary, byte[] content) {
        return output.addObject(PdfStream.of(dictionary.with("Filter", PdfName.of("FlateDecode")),
                PdfImageXObjects.deflate(content)));
    }

    // ---- resources -------------------------------------------------------------------------------------------------

    PdfOverlayFont canonicalFont(PdfOverlayFont font) {
        return output.canonicalFont(font);
    }

    PdfName fontName(PdfOverlayFont canonical) {
        return resource("Font", "FiscaF", output.fontReference(canonical));
    }

    PdfName imageName(PdfOverlayImage image) {
        return resource("XObject", "FiscaIm", output.imageReference(image));
    }

    PdfName graphicsStateName(boolean fill, double alpha) {
        return resource("ExtGState", "FiscaGS", output.alphaReference(fill, alpha));
    }

    void checkTextLength(int length) {
        if ((long) length > output.limits().maxAddedContentBytes() / 4) {
            throw new PdfImportLimitExceededException("Text of " + length + " characters exceeds the added-content limit");
        }
    }

    private PdfName resource(String category, String prefix, PdfIndirectReference target) {
        Map<PdfIndirectReference, PdfName> names = assigned.computeIfAbsent(category, key -> new LinkedHashMap<>());
        PdfName existing = names.get(target);
        if (existing != null) {
            return existing;
        }
        PdfDictionary page = page();
        PdfDictionary resources = dictionary(page.get("Resources"));
        PdfDictionary categoryDictionary = dictionary(resources.get(category));
        int counter = counters.getOrDefault(category, 0);
        PdfName name;
        do {
            name = PdfName.of(prefix + (++counter));
        } while (categoryDictionary.entries().containsKey(name));
        counters.put(category, counter);
        PdfDictionary updatedCategory = categoryDictionary.toBuilder().put(name, target).build();
        PdfDictionary updatedResources = resources.with(category, updatedCategory);
        output.replaceObject(number, page.with("Resources", updatedResources));
        ownsResources = true;
        names.put(target, name);
        return name;
    }

    private void putResource(String category, PdfName name, PdfIndirectReference target) {
        PdfDictionary page = page();
        PdfDictionary resources = dictionary(page.get("Resources"));
        PdfDictionary categoryDictionary = dictionary(resources.get(category));
        PdfDictionary updated = categoryDictionary.toBuilder().put(name, target).build();
        output.replaceObject(number, page.with("Resources", resources.with(category, updated)));
        ownsResources = true;
    }

    private PdfDictionary dictionary(PdfObject value) {
        PdfObject resolved = output.resolveLocal(value);
        return resolved instanceof PdfDictionary dictionary ? dictionary : PdfDictionary.empty();
    }

    private Map<String, Map<PdfIndirectReference, PdfName>> copyNames() {
        Map<String, Map<PdfIndirectReference, PdfName>> copy = new LinkedHashMap<>();
        assigned.forEach((key, value) -> copy.put(key, new LinkedHashMap<>(value)));
        return copy;
    }

    // ---- contents --------------------------------------------------------------------------------------------------

    private void recompose() {
        List<PdfObject> sequence = new ArrayList<>(underlays);
        if (!original.isEmpty()) {
            sequence.add(output.saveStateStream());
            sequence.addAll(original);
            sequence.add(output.restoreStateStream());
        }
        sequence.addAll(overlays);
        output.replaceObject(number, page().with("Contents", new PdfArray(sequence)));
    }

    private PdfDictionary page() {
        return (PdfDictionary) output.objectAt(number);
    }

    private List<PdfObject> originalContents(PdfDictionary page) {
        PdfObject contents = page.get("Contents");
        PdfObject resolved = output.resolveLocal(contents);
        List<PdfObject> items = new ArrayList<>();
        if (resolved instanceof PdfStream && contents instanceof PdfIndirectReference reference) {
            items.add(reference);
        } else if (resolved instanceof PdfArray array) {
            for (PdfObject item : array.items()) {
                if (item instanceof PdfIndirectReference reference
                        && output.resolveLocal(reference) instanceof PdfStream) {
                    items.add(reference);
                }
            }
        }
        return items;
    }

    private PdfPageGeometry readGeometry(PdfDictionary page) {
        PdfRectangle media = rectangle(page.get("MediaBox"), new PdfRectangle(0, 0, 612, 792));
        PdfRectangle crop = rectangle(page.get("CropBox"), media);
        double llx = Math.max(crop.llx(), media.llx());
        double lly = Math.max(crop.lly(), media.lly());
        double urx = Math.min(crop.urx(), media.urx());
        double ury = Math.min(crop.ury(), media.ury());
        if (!(urx > llx) || !(ury > lly)) {
            crop = media;
        } else {
            crop = new PdfRectangle(llx, lly, urx, ury);
        }
        int rotation = 0;
        if (output.resolveLocal(page.get("Rotate")) instanceof PdfNumber number && number.isInteger()) {
            rotation = ((number.value().intValue() % 360) + 360) % 360;
            if (rotation % 90 != 0) {
                rotation = 0;
            }
        }
        double unit = 1;
        if (output.resolveLocal(page.get("UserUnit")) instanceof PdfNumber number && number.value().signum() > 0) {
            unit = number.value().doubleValue();
        }
        return new PdfPageGeometry(media, crop, rotation, unit);
    }

    private PdfRectangle rectangle(PdfObject value, PdfRectangle fallback) {
        if (output.resolveLocal(value) instanceof PdfArray array && array.size() == 4) {
            double[] v = new double[4];
            for (int i = 0; i < 4; i++) {
                if (!(output.resolveLocal(array.items().get(i)) instanceof PdfNumber number)) {
                    return fallback;
                }
                v[i] = number.value().doubleValue();
            }
            return new PdfRectangle(Math.min(v[0], v[2]), Math.min(v[1], v[3]), Math.max(v[0], v[2]),
                    Math.max(v[1], v[3]));
        }
        return fallback;
    }

    /** The version the added content needs: transparency (ExtGState alpha, soft masks) is PDF 1.4. */
    static final PdfVersion TRANSPARENCY = new PdfVersion(1, 4);
}
