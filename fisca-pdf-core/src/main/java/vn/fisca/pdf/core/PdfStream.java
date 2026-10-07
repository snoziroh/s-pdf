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

    /**
     * A stream exactly as read from a file: {@code data} is the stored bytes and the dictionary keeps the /Length it
     * had. Meant for the reader; a stream built this way is not meant to be handed to the writer, which computes its
     * own /Length.
     */
    public static PdfStream ofStored(PdfDictionary dictionary, byte[] data) {
        Objects.requireNonNull(dictionary, "dictionary");
        Objects.requireNonNull(data, "data");
        return new PdfStream(dictionary, data);
    }

    /**
     * The same stored bytes under another dictionary, without copying them (the bytes are never exposed mutably, so
     * sharing is safe). Like {@link #of}, the dictionary must not carry a /Length: the writer computes it. Used to move
     * a stream between documents without decoding or duplicating its payload.
     */
    public PdfStream withDictionary(PdfDictionary newDictionary) {
        Objects.requireNonNull(newDictionary, "dictionary");
        if (newDictionary.get("Length") != null) {
            throw new IllegalArgumentException("/Length is computed by the writer and must not be set");
        }
        return new PdfStream(newDictionary, data);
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
