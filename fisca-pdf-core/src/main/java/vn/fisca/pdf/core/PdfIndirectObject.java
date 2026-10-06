package vn.fisca.pdf.core;

import java.util.Objects;

/** A numbered object as it appears in a file body: {@code n g obj ... endobj}. Not itself a value inside other objects. */
public record PdfIndirectObject(PdfIndirectReference reference, PdfObject object) {

    public PdfIndirectObject {
        Objects.requireNonNull(reference, "reference");
        Objects.requireNonNull(object, "object");
        if (object instanceof PdfIndirectReference) {
            throw new IllegalArgumentException("An indirect object cannot directly be a reference");
        }
    }
}
