package vn.fisca.pdf.core;

import java.util.Arrays;
import java.util.Objects;

/**
 * A PDF stream. {@code data} is the bytes exactly as stored in the file (already encoded if the dictionary names a
 * /Filter). The writer fills in /Length, so the dictionary must not carry one.
 */
public final class PdfStream implements PdfObject {

    private final PdfDictionary dictionary;
    private final byte[] data;

    private PdfStream(PdfDictionary dictionary, byte[] data) {
        this.dictionary = dictionary;
        this.data = data;
    }

    public static PdfStream of(PdfDictionary dictionary, byte[] data) {
        Objects.requireNonNull(dictionary, "dictionary");
        Objects.requireNonNull(data, "data");
        if (dictionary.get("Length") != null) {
            throw new IllegalArgumentException("/Length is computed by the writer and must not be set");
        }
        return new PdfStream(dictionary, data.clone());
    }

    public PdfDictionary dictionary() {
        return dictionary;
    }

    public byte[] data() {
        return data.clone();
    }

    public int length() {
        return data.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PdfStream stream && dictionary.equals(stream.dictionary)
                && Arrays.equals(data, stream.data);
    }

    @Override
    public int hashCode() {
        return 31 * dictionary.hashCode() + Arrays.hashCode(data);
    }

    @Override
    public String toString() {
        return "PdfStream" + dictionary + "[" + data.length + " bytes]";
    }
}
