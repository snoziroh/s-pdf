package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfObject;

/** Turns an object that may be an indirect reference into the object it designates (non-references pass through). */
@FunctionalInterface
interface Dereferencer {

    /** @return the resolved object, {@code null} when {@code object} is {@code null} */
    PdfObject deref(PdfObject object);
}
