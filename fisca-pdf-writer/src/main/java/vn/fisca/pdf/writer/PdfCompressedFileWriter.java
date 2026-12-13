package vn.fisca.pdf.writer;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectObject;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.zip.Deflater;

/**
 * Writes a complete PDF 1.5+ file whose non-stream objects are packed into compressed object streams and whose
 * cross-reference table is a compressed cross-reference stream (ISO 32000-1 sections 7.5.7 and 7.5.8). The result is
 * usually markedly smaller than {@link PdfFileWriter}'s classic layout for object-heavy files. Streams themselves are
 * written as given.
 */
public final class PdfCompressedFileWriter {

    /** Objects per object stream: small enough for viewers to load lazily, large enough to compress well. */
    static final int OBJECTS_PER_STREAM = 100;

    private static final byte[] BINARY_MARKER = {'%', (byte) 0xE2, (byte) 0xE3, (byte) 0xCF, (byte) 0xD3, '\n'};

    private PdfCompressedFileWriter() {
    }

    /**
     * @param objects numbered 1..n without gaps or duplicates, generation 0
     * @param root    the document catalog
     * @param info    the document information dictionary, or {@code null}
     * @param id      the trailer /ID array, or {@code null}
     * @param version header version, at least 1.5 (object streams need it)
     */
    public static void write(List<PdfIndirectObject> objects, PdfIndirectReference root, PdfIndirectReference info,
                             PdfArray id, String version, OutputStream out) throws IOException {
        Objects.requireNonNull(root, "root");
        Objects.requireNonNull(out, "out");
        Objects.requireNonNull(version, "version");
        if (!version.matches("\\d\\.\\d") || version.compareTo("1.5") < 0) {
            throw new IllegalArgumentException("Object streams need PDF 1.5 or later: " + version);
        }
        List<PdfIndirectObject> ordered = objects.stream()
                .sorted(Comparator.comparingInt(object -> object.reference().number()))
                .toList();
        for (int i = 0; i < ordered.size(); i++) {
            PdfIndirectReference reference = ordered.get(i).reference();
            if (reference.number() != i + 1 || reference.generation() != 0) {
                throw new IllegalArgumentException("Objects must be numbered 1..n with generation 0; found "
                        + reference.number() + " " + reference.generation() + " at position " + (i + 1));
            }
        }
        int n = ordered.size();
        if (root.number() > n || (info != null && info.number() > n)) {
            throw new IllegalArgumentException("The trailer references an object that is not in the file");
        }

        // Plan: which objects go into which object stream.
        List<List<PdfIndirectObject>> batches = new ArrayList<>();
        List<PdfIndirectObject> batch = new ArrayList<>();
        for (PdfIndirectObject object : ordered) {
            if (object.object() instanceof PdfStream) {
                continue;
            }
            batch.add(object);
            if (batch.size() == OBJECTS_PER_STREAM) {
                batches.add(batch);
                batch = new ArrayList<>();
            }
        }
        if (!batch.isEmpty()) {
            batches.add(batch);
        }
        int firstObjectStream = n + 1;
        int xrefNumber = n + batches.size() + 1;
        int size = xrefNumber + 1;
        long[] field2 = new long[size];
        int[] field3 = new int[size];
        int[] type = new int[size];

        CountingOutputStream counted = new CountingOutputStream(out);
        counted.write(("%PDF-" + version + "\n").getBytes(StandardCharsets.US_ASCII));
        counted.write(BINARY_MARKER);

        for (PdfIndirectObject object : ordered) {
            if (object.object() instanceof PdfStream) {
                int number = object.reference().number();
                type[number] = 1;
                field2[number] = counted.position();
                writeObject(counted, number, object.object());
            }
        }
        for (int b = 0; b < batches.size(); b++) {
            int streamNumber = firstObjectStream + b;
            List<PdfIndirectObject> members = batches.get(b);
            ByteArrayOutputStream body = new ByteArrayOutputStream();
            StringBuilder header = new StringBuilder();
            for (int i = 0; i < members.size(); i++) {
                PdfIndirectObject member = members.get(i);
                int number = member.reference().number();
                type[number] = 2;
                field2[number] = streamNumber;
                field3[number] = i;
                header.append(number).append(' ').append(body.size()).append(' ');
                PdfObjectSerializer.write(member.object(), body);
                body.write('\n');
            }
            byte[] head = header.append('\n').toString().getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream plain = new ByteArrayOutputStream(head.length + body.size());
            plain.write(head);
            body.writeTo(plain);
            PdfStream objectStream = PdfStream.of(PdfDictionary.builder()
                    .putName("Type", "ObjStm")
                    .putInt("N", members.size())
                    .putInt("First", head.length)
                    .putName("Filter", "FlateDecode")
                    .build(), deflate(plain.toByteArray()));
            type[streamNumber] = 1;
            field2[streamNumber] = counted.position();
            writeObject(counted, streamNumber, objectStream);
        }

        long xrefOffset = counted.position();
        type[xrefNumber] = 1;
        field2[xrefNumber] = xrefOffset;
        type[0] = 0;
        field3[0] = 65535;
        int offsetBytes = xrefOffset > 0xFFFFFFFFL ? 8 : 4;
        int rowLength = 1 + offsetBytes + 2;
        byte[] rows = new byte[size * rowLength];
        for (int i = 0; i < size; i++) {
            int at = i * rowLength;
            rows[at] = (byte) type[i];
            for (int k = 0; k < offsetBytes; k++) {
                rows[at + 1 + k] = (byte) (field2[i] >>> (8 * (offsetBytes - 1 - k)));
            }
            rows[at + 1 + offsetBytes] = (byte) (field3[i] >>> 8);
            rows[at + 2 + offsetBytes] = (byte) field3[i];
        }
        PdfDictionary.Builder xref = PdfDictionary.builder()
                .putName("Type", "XRef")
                .putInt("Size", size)
                .put("W", PdfArray.of(PdfNumber.of(1), PdfNumber.of(offsetBytes), PdfNumber.of(2)))
                .put("Root", root)
                .putName("Filter", "FlateDecode")
                .put("DecodeParms", PdfDictionary.builder().putInt("Predictor", 12)
                        .putInt("Columns", rowLength).build());
        if (info != null) {
            xref.put("Info", info);
        }
        if (id != null) {
            xref.put("ID", id);
        }
        writeObject(counted, xrefNumber, PdfStream.of(xref.build(), deflate(pngUp(rows, rowLength))));
        counted.write(("startxref\n" + xrefOffset + "\n%%EOF\n").getBytes(StandardCharsets.US_ASCII));
        counted.flush();
    }

    private static void writeObject(OutputStream out, int number, PdfObject object) throws IOException {
        out.write((number + " 0 obj\n").getBytes(StandardCharsets.US_ASCII));
        PdfObjectSerializer.write(object, out);
        out.write("\nendobj\n".getBytes(StandardCharsets.US_ASCII));
    }

    /** PNG "Up" prediction on every row (predictor 12): each row starts with filter type 2. */
    static byte[] pngUp(byte[] rows, int rowLength) {
        int count = rows.length / rowLength;
        byte[] out = new byte[count * (rowLength + 1)];
        for (int r = 0; r < count; r++) {
            out[r * (rowLength + 1)] = 2;
            for (int c = 0; c < rowLength; c++) {
                int above = r == 0 ? 0 : rows[(r - 1) * rowLength + c];
                out[r * (rowLength + 1) + 1 + c] = (byte) (rows[r * rowLength + c] - above);
            }
        }
        return out;
    }

    /** Deflates at the highest compression level. */
    public static byte[] deflate(byte[] data) {
        Deflater deflater = new Deflater(Deflater.BEST_COMPRESSION);
        try {
            deflater.setInput(data);
            deflater.finish();
            ByteArrayOutputStream out = new ByteArrayOutputStream(Math.max(64, data.length / 2));
            byte[] buffer = new byte[64 * 1024];
            while (!deflater.finished()) {
                int length = deflater.deflate(buffer);
                out.write(buffer, 0, length);
            }
            return out.toByteArray();
        } finally {
            deflater.end();
        }
    }
}
