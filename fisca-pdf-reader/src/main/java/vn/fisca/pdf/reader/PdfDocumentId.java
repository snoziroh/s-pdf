package vn.fisca.pdf.reader;

import java.util.Arrays;

/** The trailer /ID pair as raw bytes: the permanent identifier and the identifier of the latest revision. */
public final class PdfDocumentId {

    private final byte[] first;
    private final byte[] second;

    PdfDocumentId(byte[] first, byte[] second) {
        this.first = first.clone();
        this.second = second.clone();
    }

    public byte[] first() {
        return first.clone();
    }

    public byte[] second() {
        return second.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PdfDocumentId id && Arrays.equals(first, id.first) && Arrays.equals(second, id.second);
    }

    @Override
    public int hashCode() {
        return 31 * Arrays.hashCode(first) + Arrays.hashCode(second);
    }
}
