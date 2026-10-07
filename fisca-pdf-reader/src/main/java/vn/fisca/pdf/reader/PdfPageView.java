package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfRectangle;
import vn.fisca.pdf.core.PdfStream;

import java.util.ArrayList;
import java.util.List;

/**
 * A read-only view of one leaf of the page tree, with the inheritable attributes (/MediaBox, /CropBox, /Rotate,
 * /Resources) already resolved from the nearest ancestor. Content streams are exposed as stored objects; nothing is
 * interpreted. A view is only usable while its document is open.
 */
public final class PdfPageView {

    /** US Letter, used when neither the page nor any ancestor has a /MediaBox (what common viewers do). */
    static final PdfRectangle DEFAULT_MEDIA_BOX = new PdfRectangle(0, 0, 612, 792);

    private final PdfReadDocument document;
    private final int index;
    private final PdfIndirectReference reference;
    private final PdfDictionary dictionary;
    private final PdfRectangle mediaBox;
    private final PdfRectangle cropBox;
    private final int rotation;
    private final PdfDictionary resources;

    PdfPageView(PdfReadDocument document, int index, PdfIndirectReference reference, PdfDictionary dictionary,
                PdfRectangle mediaBox, PdfRectangle cropBox, int rotation, PdfDictionary resources) {
        this.document = document;
        this.index = index;
        this.reference = reference;
        this.dictionary = dictionary;
        this.mediaBox = mediaBox;
        this.cropBox = cropBox;
        this.rotation = rotation;
        this.resources = resources;
    }

    /** Zero-based position in document order. */
    public int index() {
        return index;
    }

    /** The reference of the page object, or {@code null} for a page embedded directly in /Kids. */
    public PdfIndirectReference reference() {
        return reference;
    }

    /** The page's own dictionary (without inherited attributes). */
    public PdfDictionary dictionary() {
        return dictionary;
    }

    public PdfRectangle mediaBox() {
        return mediaBox;
    }

    /** The /CropBox, which defaults to the media box when absent. */
    public PdfRectangle cropBox() {
        return cropBox;
    }

    /** Clockwise display rotation in degrees: 0, 90, 180 or 270. */
    public int rotation() {
        return rotation;
    }

    /** The /Resources dictionary (inherited if needed); empty when there is none. References inside are not resolved. */
    public PdfDictionary resources() {
        return resources;
    }

    /**
     * The page's /Contents as stored streams, in drawing order: none, one, or several. Use
     * {@link PdfReadDocument#decode(PdfStream)} for the decoded bytes.
     */
    public List<PdfStream> contentStreams() {
        document.requireOpen();
        PdfObject contents = document.resolve(dictionary.get("Contents"));
        List<PdfStream> streams = new ArrayList<>();
        if (contents == null || contents == PdfNull.INSTANCE) {
            return streams;
        }
        if (contents instanceof PdfStream stream) {
            streams.add(stream);
        } else if (contents instanceof PdfArray array) {
            for (PdfObject item : array.items()) {
                PdfObject resolved = document.resolve(item);
                if (resolved instanceof PdfStream stream) {
                    streams.add(stream);
                } else if (resolved != PdfNull.INSTANCE) {
                    throw new MalformedPdfException("Page " + index + " /Contents array holds a non-stream");
                }
            }
        } else {
            throw new MalformedPdfException("Page " + index + " /Contents is neither a stream nor an array");
        }
        return streams;
    }
}
