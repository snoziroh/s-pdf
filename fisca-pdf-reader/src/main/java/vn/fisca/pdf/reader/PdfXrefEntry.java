package vn.fisca.pdf.reader;

/**
 * One cross-reference entry.
 *
 * <ul>
 *   <li>FREE: the object is deleted/unused.
 *   <li>IN_USE: the object starts at byte {@code offset}; {@code generation} is its generation number.
 *   <li>COMPRESSED: the object lives in object stream number {@code offset} at position {@code generation} (the
 *       field is reused as the index; generation is always 0 for compressed objects).
 * </ul>
 *
 * Byte offsets are {@code long}; they are never narrowed.
 */
public record PdfXrefEntry(Type type, int objectNumber, long offset, int generation) {

    public enum Type { FREE, IN_USE, COMPRESSED }

    public static PdfXrefEntry free(int objectNumber, int generation) {
        return new PdfXrefEntry(Type.FREE, objectNumber, 0, generation);
    }

    public static PdfXrefEntry inUse(int objectNumber, long offset, int generation) {
        return new PdfXrefEntry(Type.IN_USE, objectNumber, offset, generation);
    }

    public static PdfXrefEntry compressed(int objectNumber, int objectStreamNumber, int index) {
        return new PdfXrefEntry(Type.COMPRESSED, objectNumber, objectStreamNumber, index);
    }

    /** For COMPRESSED entries: the number of the containing object stream. */
    public int objectStreamNumber() {
        return (int) offset;
    }

    /** For COMPRESSED entries: the position inside the object stream. */
    public int indexInObjectStream() {
        return generation;
    }
}
