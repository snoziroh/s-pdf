package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfNumber;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Lays indirect objects out as a classic PDF 1.7 file: header, body, cross-reference table, trailer, startxref, EOF.
 * Offsets are the byte positions actually written, never computed separately.
 */
public final class PdfFileWriter {

    private static final String DEFAULT_VERSION = "1.7";
    /** Four bytes above 127 tell transfer tools the file is binary (ISO 32000-1 section 7.5.2). */
    private static final byte[] BINARY_MARKER = {'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'};

    private PdfFileWriter() {
    }

    /**
     * @param objects numbered 1..n without gaps or duplicates, in any order; written in number order
     * @param root    the document catalog
     * @param info    the document information dictionary, or {@code null}
     */
    public static void write(List<PdfIndirectObject> objects, PdfIndirectReference root,
                             PdfIndirectReference info, OutputStream out) throws IOException {
        write(objects, root, info, DEFAULT_VERSION, out);
    }

    /** As {@link #write(List, PdfIndirectReference, PdfIndirectReference, OutputStream)} with an explicit header version such as "1.4" or "2.0". */
    public static void write(List<PdfIndirectObject> objects, PdfIndirectReference root,
                             PdfIndirectReference info, String version, OutputStream out) throws IOException {
        Objects.requireNonNull(version, "version");
        if (!version.matches("\\d\\.\\d")) {
            throw new IllegalArgumentException("PDF version must look like 1.7: " + version);
        }
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(out, "out");
        List<PdfIndirectObject> ordered = objects.stream()
                .sorted(Comparator.comparingInt(object -> object.reference().number()))
                .toList();
        for (int i = 0; i < ordered.size(); i++) {
            PdfIndirectReference reference = ordered.get(i).reference();
            if (reference.number() != i + 1) {
                throw new IllegalArgumentException(
                        "Object numbers must run 1..n without gaps or duplicates; expected " + (i + 1)
                                + " but found " + reference.number());
            }
            if (reference.generation() != 0) {
                throw new IllegalArgumentException("Only generation 0 is supported for a newly written file");
            }
        }
        if (root.number() > ordered.size() || (info != null && info.number() > ordered.size())) {
            throw new IllegalArgumentException("The trailer references an object that is not in the file");
        }

        CountingOutputStream counted = new CountingOutputStream(out);
        counted.write(("%PDF-" + version + "\n").getBytes(StandardCharsets.US_ASCII));
        counted.write(BINARY_MARKER);

        long[] offsets = new long[ordered.size()];
        for (int i = 0; i < ordered.size(); i++) {
            PdfIndirectObject object = ordered.get(i);
            offsets[i] = counted.position();
            counted.write((object.reference().number() + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
            PdfObjectSerializer.write(object.object(), counted);
            counted.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
        }

        long xrefOffset = counted.position();
        StringBuilder xref = new StringBuilder("xref\n0 ").append(ordered.size() + 1).append('\n');
        // Each entry is exactly 20 bytes: 10-digit offset, space, 5-digit generation, space, type, space, LF.
        xref.append("0000000000 65535 f \n");
        for (long offset : offsets) {
            xref.append("%010d 00000 n \n".formatted(offset));
        }
        PdfDictionary.Builder trailer = PdfDictionary.builder()
                .put("Size", PdfNumber.of(ordered.size() + 1))
                .put("Root", root);
        if (info != null) {
            trailer.put("Info", info);
        }
        xref.append("trailer\n").append(PdfObjectSerializer.toText(trailer.build())).append('\n');
        xref.append("startxref\n").append(xrefOffset).append("\n%%EOF\n");
        counted.write(xref.toString().getBytes(StandardCharsets.US_ASCII));
        counted.flush();
    }
}
