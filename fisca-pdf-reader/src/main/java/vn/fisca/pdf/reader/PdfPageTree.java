package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfRectangle;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Walks the /Pages tree depth-first without recursion, enforcing the structural limits: no node visited twice (which
 * also rules out cycles), bounded depth, bounded page count. The /Count entries are not trusted: the page list is what
 * the walk actually finds.
 */
final class PdfPageTree {

    private record Inherited(PdfObject mediaBox, PdfObject cropBox, PdfObject rotate, PdfObject resources) {

        static final Inherited NONE = new Inherited(null, null, null, null);

        Inherited overriddenBy(PdfDictionary node) {
            return new Inherited(pick(node, "MediaBox", mediaBox), pick(node, "CropBox", cropBox),
                    pick(node, "Rotate", rotate), pick(node, "Resources", resources));
        }

        private static PdfObject pick(PdfDictionary node, String key, PdfObject inherited) {
            PdfObject own = node.get(key);
            return own != null ? own : inherited;
        }
    }

    private record Pending(PdfObject entry, Inherited inherited, int depth) {
    }

    private final PdfReadDocument document;
    private final PdfObjectResolver resolver;
    private final PdfReadLimits limits;

    PdfPageTree(PdfReadDocument document, PdfObjectResolver resolver, PdfReadLimits limits) {
        this.document = document;
        this.resolver = resolver;
        this.limits = limits;
    }

    List<PdfPageView> load(PdfObject pagesEntry) {
        if (pagesEntry == null) {
            throw new MalformedPdfException("The catalog has no /Pages");
        }
        List<PdfPageView> pages = new ArrayList<>();
        Set<Integer> seen = new HashSet<>();
        Deque<Pending> stack = new ArrayDeque<>();
        stack.push(new Pending(pagesEntry, Inherited.NONE, 1));
        while (!stack.isEmpty()) {
            Pending pending = stack.pop();
            if (pending.depth() > limits.maxPageTreeDepth()) {
                throw new MalformedPdfException("Page tree is nested deeper than " + limits.maxPageTreeDepth());
            }
            PdfIndirectReference reference = pending.entry() instanceof PdfIndirectReference ref ? ref : null;
            if (reference != null && !seen.add(reference.number())) {
                throw new MalformedPdfException("Page tree node " + reference.number()
                        + " is reachable twice (cycle or shared node)");
            }
            PdfObject object = resolver.deref(pending.entry());
            if (!(object instanceof PdfDictionary node)) {
                throw new MalformedPdfException("Page tree entry is not a dictionary"
                        + (reference != null ? " (object " + reference.number() + ")" : ""));
            }
            PdfObject kids = resolver.deref(node.get("Kids"));
            String type = node.get("Type") instanceof PdfName name ? name.value() : null;
            boolean isPages = "Pages".equals(type) || (type == null && kids instanceof PdfArray);
            Inherited inherited = pending.inherited().overriddenBy(node);
            if (isPages) {
                if (!(kids instanceof PdfArray kidArray)) {
                    throw new MalformedPdfException("Page tree node has no /Kids array");
                }
                List<PdfObject> items = kidArray.items();
                for (int i = items.size() - 1; i >= 0; i--) {
                    stack.push(new Pending(items.get(i), inherited, pending.depth() + 1));
                }
            } else if (type == null || "Page".equals(type)) {
                if (pages.size() >= limits.maxPages()) {
                    throw new PdfReadLimitExceededException("More than " + limits.maxPages() + " pages");
                }
                pages.add(buildPage(pages.size(), reference, node, inherited));
            } else {
                throw new MalformedPdfException("Unexpected /Type /" + type + " in the page tree");
            }
        }
        return List.copyOf(pages);
    }

    private PdfPageView buildPage(int index, PdfIndirectReference reference, PdfDictionary node, Inherited inherited) {
        PdfRectangle mediaBox = rectangle(inherited.mediaBox(), "MediaBox", index);
        if (mediaBox == null) {
            mediaBox = PdfPageView.DEFAULT_MEDIA_BOX;
        }
        PdfRectangle cropBox = rectangle(inherited.cropBox(), "CropBox", index);
        if (cropBox == null) {
            cropBox = mediaBox;
        }
        PdfDictionary resources = resolver.deref(inherited.resources()) instanceof PdfDictionary dictionary
                ? dictionary : PdfDictionary.empty();
        return new PdfPageView(document, index, reference, node, mediaBox, cropBox, rotation(inherited.rotate(), index),
                resources);
    }

    private PdfRectangle rectangle(PdfObject entry, String what, int page) {
        PdfObject resolved = resolver.deref(entry);
        if (resolved == null || resolved == PdfNull.INSTANCE) {
            return null;
        }
        if (!(resolved instanceof PdfArray array) || array.size() != 4) {
            throw new MalformedPdfException("Page " + page + " /" + what + " is not an array of four numbers");
        }
        double[] values = new double[4];
        for (int i = 0; i < 4; i++) {
            values[i] = PdfValues.requireDouble(resolver.deref(array.items().get(i)), "Page " + page + " /" + what + " entry");
        }
        return new PdfRectangle(values[0], values[1], values[2], values[3]);
    }

    private int rotation(PdfObject entry, int page) {
        PdfObject resolved = resolver.deref(entry);
        if (resolved == null || resolved == PdfNull.INSTANCE) {
            return 0;
        }
        long degrees = PdfValues.requireLong(resolved, "Page " + page + " /Rotate");
        if (degrees % 90 != 0) {
            throw new MalformedPdfException("Page " + page + " /Rotate " + degrees + " is not a multiple of 90");
        }
        return (int) (((degrees % 360) + 360) % 360);
    }
}
