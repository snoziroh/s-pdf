package vn.fisca.pdf.core;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Objects;

/** A PDF string: a sequence of bytes. How they are interpreted (PDFDocEncoding, UTF-16BE, font code) is the caller's. */
public final class PdfString implements PdfObject {

    private final byte[] bytes;

    private PdfString(byte[] bytes) {
        this.bytes = bytes;
    }

    public static PdfString ofBytes(byte[] bytes) {
        return new PdfString(Objects.requireNonNull(bytes, "bytes").clone());
    }

    /** ISO-8859-1 text, for ASCII metadata and standard-font text; characters above U+00FF are rejected. */
    public static PdfString ofLatin1(String text) {
        Objects.requireNonNull(text, "text");
        for (int i = 0; i < text.length(); i++) {
            if (text.charAt(i) > 0xFF) {
                throw new IllegalArgumentException(
                        "Character U+%04X at index %d is not representable in ISO-8859-1".formatted((int) text.charAt(i), i));
            }
        }
        return new PdfString(text.getBytes(StandardCharsets.ISO_8859_1));
    }

    public byte[] bytes() {
        return bytes.clone();
    }

    public int length() {
        return bytes.length;
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof PdfString string && Arrays.equals(bytes, string.bytes);
    }

    @Override
    public int hashCode() {
        return Arrays.hashCode(bytes);
    }

    @Override
    public String toString() {
        return "PdfString" + Arrays.toString(bytes);
    }
}
