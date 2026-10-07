package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;

import java.util.Optional;

/** The document catalog (trailer /Root). A read-only view: the dictionary is immutable. */
public final class PdfCatalog {

    private final PdfReadDocument document;
    private final PdfIndirectReference reference;
    private final PdfDictionary dictionary;

    PdfCatalog(PdfReadDocument document, PdfIndirectReference reference, PdfDictionary dictionary) {
        this.document = document;
        this.reference = reference;
        this.dictionary = dictionary;
    }

    public PdfIndirectReference reference() {
        return reference;
    }

    /** The raw catalog dictionary; inner references are not resolved. */
    public PdfDictionary dictionary() {
        return dictionary;
    }

    /** The value of {@code key} with a reference resolved, or {@code null} when absent. */
    public PdfObject get(String key) {
        return document.resolve(dictionary.get(key));
    }

    /** The /Version entry, which may raise the version given by the file header. */
    public Optional<PdfVersion> version() {
        if (get("Version") instanceof PdfName name) {
            String value = name.value();
            int dot = value.indexOf('.');
            if (dot > 0 && dot < value.length() - 1) {
                try {
                    return Optional.of(new PdfVersion(Integer.parseInt(value.substring(0, dot)),
                            Integer.parseInt(value.substring(dot + 1))));
                } catch (NumberFormatException ignored) {
                    // fall through: an unparsable /Version is treated as absent
                }
            }
        }
        return Optional.empty();
    }
}
