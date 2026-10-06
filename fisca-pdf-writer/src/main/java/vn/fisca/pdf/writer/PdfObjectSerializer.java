package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.core.PdfString;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

/** Writes PDF objects in their file syntax (ISO 32000-1 section 7.3). Output depends only on the input. */
public final class PdfObjectSerializer {

    private static final String DELIMITERS = "()<>[]{}/%";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();

    private PdfObjectSerializer() {
    }

    public static byte[] toBytes(PdfObject object) {
        java.io.ByteArrayOutputStream buffer = new java.io.ByteArrayOutputStream();
        try {
            write(object, buffer);
        } catch (IOException impossible) {
            throw new java.io.UncheckedIOException(impossible);
        }
        return buffer.toByteArray();
    }

    public static String toText(PdfObject object) {
        return new String(toBytes(object), StandardCharsets.ISO_8859_1);
    }

    /**
     * Writes one object. A stream is only valid as the body of an indirect object, so it is serialized here only when
     * it is the top-level object passed in; a stream nested inside an array or dictionary is rejected.
     */
    public static void write(PdfObject object, OutputStream out) throws IOException {
        if (object instanceof PdfStream stream) {
            writeStream(stream, out);
        } else {
            writeDirect(object, out);
        }
    }

    private static void writeDirect(PdfObject object, OutputStream out) throws IOException {
        switch (object) {
            case PdfNull ignored -> ascii(out, "null");
            case PdfBoolean bool -> ascii(out, bool.value() ? "true" : "false");
            case PdfNumber number -> ascii(out, number.toPdf());
            case PdfName name -> writeName(name, out);
            case PdfString string -> writeString(string, out);
            case PdfArray array -> writeArray(array, out);
            case PdfDictionary dictionary -> writeDictionary(dictionary, out);
            case PdfIndirectReference reference ->
                    ascii(out, reference.number() + " " + reference.generation() + " R");
            case PdfStream ignored -> throw new IllegalArgumentException(
                    "A stream must be an indirect object, not nested inside another object");
        }
    }

    static void writeName(PdfName name, OutputStream out) throws IOException {
        out.write('/');
        for (byte b : name.value().getBytes(StandardCharsets.UTF_8)) {
            int value = b & 0xFF;
            if (value > 0x20 && value < 0x7F && value != '#' && DELIMITERS.indexOf(value) < 0) {
                out.write(value);
            } else {
                out.write('#');
                out.write(HEX[value >> 4]);
                out.write(HEX[value & 0xF]);
            }
        }
    }

    /** Literal string syntax; bytes outside printable ASCII are written as three-digit octal escapes. */
    static void writeString(PdfString string, OutputStream out) throws IOException {
        out.write('(');
        for (byte b : string.bytes()) {
            int value = b & 0xFF;
            switch (value) {
                case '(', ')', '\\' -> {
                    out.write('\\');
                    out.write(value);
                }
                case '\n' -> ascii(out, "\\n");
                case '\r' -> ascii(out, "\\r");
                case '\t' -> ascii(out, "\\t");
                default -> {
                    if (value >= 0x20 && value < 0x7F) {
                        out.write(value);
                    } else {
                        out.write('\\');
                        out.write('0' + (value >> 6));
                        out.write('0' + ((value >> 3) & 7));
                        out.write('0' + (value & 7));
                    }
                }
            }
        }
        out.write(')');
    }

    private static void writeArray(PdfArray array, OutputStream out) throws IOException {
        out.write('[');
        boolean first = true;
        for (PdfObject item : array.items()) {
            if (!first) {
                out.write(' ');
            }
            first = false;
            writeDirect(item, out);
        }
        out.write(']');
    }

    private static void writeDictionary(PdfDictionary dictionary, OutputStream out) throws IOException {
        writeDictionary(dictionary, -1, out);
    }

    /** {@code length >= 0} appends a /Length entry, used for stream dictionaries. */
    private static void writeDictionary(PdfDictionary dictionary, int length, OutputStream out) throws IOException {
        ascii(out, "<<");
        for (Map.Entry<PdfName, PdfObject> entry : dictionary.entries().entrySet()) {
            out.write(' ');
            writeName(entry.getKey(), out);
            out.write(' ');
            writeDirect(entry.getValue(), out);
        }
        if (length >= 0) {
            ascii(out, " /Length " + length);
        }
        ascii(out, " >>");
    }

    private static void writeStream(PdfStream stream, OutputStream out) throws IOException {
        writeDictionary(stream.dictionary(), stream.length(), out);
        ascii(out, "\nstream\n");
        out.write(stream.data());
        ascii(out, "\nendstream");
    }

    private static void ascii(OutputStream out, String text) throws IOException {
        out.write(text.getBytes(StandardCharsets.US_ASCII));
    }
}
