package vn.fisca.pdf.manipulation;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.zip.Deflater;

/**
 * Hand-assembles PDFs byte by byte so each structure under test (classic xref, xref stream, object stream, hybrid,
 * incremental update) exists as an explicit fixture instead of whatever a writer happens to emit.
 */
final class TestPdf {

    static final String HEADER = "%PDF-1.7\n%âãÏÓ\n";

    private final TreeMap<Integer, byte[]> objects = new TreeMap<>();
    private String header = HEADER;

    static TestPdf create() {
        return new TestPdf();
    }

    TestPdf header(String header) {
        this.header = header;
        return this;
    }

    /** Body is everything between {@code n 0 obj\n} and {@code \nendobj}. */
    TestPdf obj(int number, String body) {
        objects.put(number, latin1(body));
        return this;
    }

    TestPdf stream(int number, String dictionaryEntries, byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1("<< " + dictionaryEntries + " /Length " + data.length + " >>\nstream\n"));
        out.writeBytes(data);
        out.writeBytes(latin1("\nendstream"));
        objects.put(number, out.toByteArray());
        return this;
    }

    TestPdf flateStream(int number, String dictionaryEntries, byte[] plain) {
        return stream(number, dictionaryEntries + " /Filter /FlateDecode", deflate(plain));
    }

    /** A catalog (1), a page tree (2) and {@code count} pages (3...) each with its own content stream. */
    static TestPdf pages(int count) {
        TestPdf pdf = create();
        StringBuilder kids = new StringBuilder();
        for (int i = 0; i < count; i++) {
            int page = 3 + 2 * i;
            kids.append(page).append(" 0 R ");
            pdf.obj(page, "<< /Type /Page /Parent 2 0 R /Contents " + (page + 1) + " 0 R >>");
            pdf.stream(page + 1, "", latin1("0 0 m " + (i + 10) + " 20 l S"));
        }
        pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
        pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count " + count + " /MediaBox [0 0 200 300] /Rotate 90 >>");
        return pdf;
    }

    int maxObject() {
        return objects.lastKey();
    }

    /** Classic xref table with one subsection per run of consecutive object numbers (gaps become free/omitted). */
    byte[] classic(String trailerEntries) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1(header));
        Map<Integer, Long> offsets = new TreeMap<>();
        writeObjects(out, offsets);
        long xrefOffset = out.size();
        out.writeBytes(latin1(xrefTable(offsets, true)));
        out.writeBytes(latin1("trailer\n<< /Size " + (maxObject() + 1) + " " + trailerEntries + " >>\nstartxref\n"
                + xrefOffset + "\n%%EOF\n"));
        return out.toByteArray();
    }

    /**
     * Hybrid file: a classic table lists the plain objects, the compressed ones are marked free there and described by
     * an xref stream that the trailer's /XRefStm points to.
     */
    byte[] hybrid(int root, int objectStreamNumber, int xrefStreamNumber, int... compressed) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1(header));
        TreeMap<Integer, byte[]> plain = new TreeMap<>(objects);
        byte[] packed = packObjectStream(plain, compressed);
        Map<Integer, Long> offsets = new TreeMap<>();
        writeObjects(out, plain, offsets);
        offsets.put(objectStreamNumber, (long) out.size());
        out.writeBytes(latin1(objectStreamNumber + " 0 obj\n"));
        out.writeBytes(streamBody("/Type /ObjStm /N " + compressed.length + " /First " + firstOffset(compressed, objects)
                + " /Filter /FlateDecode", deflate(packed)));
        out.writeBytes(latin1("\nendobj\n"));
        long xrefStreamOffset = out.size();
        ByteArrayOutputStream entries = new ByteArrayOutputStream();
        int index = 0;
        StringBuilder indexArray = new StringBuilder();
        for (int number : compressed) {
            indexArray.append(number).append(" 1 ");
            entries.writeBytes(new byte[]{2, 0, 0, 0, (byte) objectStreamNumber, 0, (byte) index++});
        }
        out.writeBytes(latin1(xrefStreamNumber + " 0 obj\n"));
        out.writeBytes(streamBody("/Type /XRef /Size " + (xrefStreamNumber + 1) + " /W [1 4 2] /Index [" + indexArray + "]",
                entries.toByteArray()));
        out.writeBytes(latin1("\nendobj\n"));
        long xrefOffset = out.size();
        Map<Integer, Long> listed = new TreeMap<>(offsets);
        StringBuilder table = new StringBuilder(xrefTable(listed, true));
        // the compressed objects are listed as free in the classic table so old readers ignore them
        StringBuilder free = new StringBuilder();
        for (int number : compressed) {
            free.append(number).append(" 1\n0000000000 00000 f \n");
        }
        out.writeBytes(latin1(table + free.toString()));
        out.writeBytes(latin1("trailer\n<< /Size " + (xrefStreamNumber + 1) + " /Root " + root + " 0 R /XRefStm "
                + xrefStreamOffset + " >>\nstartxref\n" + xrefOffset + "\n%%EOF\n"));
        return out.toByteArray();
    }

    /**
     * Cross-reference stream file. Objects listed in {@code compressed} go into one /ObjStm (number max+1); the xref
     * stream is max+2. {@code predictor} adds PNG "Up" prediction (/Predictor 12) like many real producers.
     */
    byte[] xrefStream(int root, boolean predictor, int... compressed) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1(header));
        int objStm = maxObject() + 1;
        int xrefObj = objStm + 1;
        TreeMap<Integer, byte[]> plain = new TreeMap<>(objects);
        byte[] packed = packObjectStream(plain, compressed);
        Map<Integer, Long> offsets = new TreeMap<>();
        writeObjects(out, plain, offsets);
        if (compressed.length > 0) {
            offsets.put(objStm, (long) out.size());
            out.writeBytes(latin1(objStm + " 0 obj\n"));
            out.writeBytes(streamBody("/Type /ObjStm /N " + compressed.length + " /First "
                    + firstOffset(compressed, objects) + " /Filter /FlateDecode", deflate(packed)));
            out.writeBytes(latin1("\nendobj\n"));
        }
        long xrefOffset = out.size();
        offsets.put(xrefObj, xrefOffset);
        int size = xrefObj + 1;
        int columns = 1 + 4 + 2;
        byte[] rows = new byte[size * columns];
        for (int n = 0; n < size; n++) {
            int base = n * columns;
            if (n == 0) {
                rows[base + 6] = (byte) 0xFF; // free, generation 65535 (low byte only; /W [1 4 2])
                rows[base + 5] = (byte) 0xFF;
                continue;
            }
            int slot = indexOf(compressed, n);
            if (slot >= 0) {
                rows[base] = 2;
                put(rows, base + 1, 4, objStm);
                put(rows, base + 5, 2, slot);
            } else if (offsets.containsKey(n)) {
                rows[base] = 1;
                put(rows, base + 1, 4, offsets.get(n));
            } // else free (type 0, zeros)
        }
        String dictionary = "/Type /XRef /Size " + size + " /W [1 4 2] /Root " + root + " 0 R";
        byte[] stored;
        if (predictor) {
            dictionary += " /DecodeParms << /Predictor 12 /Columns " + columns + " >>";
            stored = deflate(pngUp(rows, columns));
        } else {
            stored = deflate(rows);
        }
        out.writeBytes(latin1(xrefObj + " 0 obj\n"));
        out.writeBytes(streamBody(dictionary + " /Filter /FlateDecode", stored));
        out.writeBytes(latin1("\nendobj\nstartxref\n" + xrefOffset + "\n%%EOF\n"));
        return out.toByteArray();
    }

    /** Appends an incremental update: {@code replacements} supersede or add objects; /Prev points at the old xref. */
    static byte[] incrementalUpdate(byte[] base, Map<Integer, String> replacements, int root, String extraTrailer) {
        String text = new String(base, StandardCharsets.ISO_8859_1);
        int at = text.lastIndexOf("startxref");
        long prev = Long.parseLong(text.substring(at + 9, text.indexOf('\n', at + 10)).trim());
        int size = 0;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(base);
        Map<Integer, Long> offsets = new TreeMap<>();
        for (Map.Entry<Integer, String> entry : replacements.entrySet()) {
            offsets.put(entry.getKey(), (long) out.size());
            out.writeBytes(latin1(entry.getKey() + " 0 obj\n" + entry.getValue() + "\nendobj\n"));
            size = Math.max(size, entry.getKey());
        }
        long xrefOffset = out.size();
        out.writeBytes(latin1(xrefTable(offsets, false)));
        int totalSize = Math.max(size + 1, sizeOf(text));
        out.writeBytes(latin1("trailer\n<< /Size " + totalSize + " /Root " + root + " 0 R /Prev " + prev + " "
                + extraTrailer + " >>\nstartxref\n" + xrefOffset + "\n%%EOF\n"));
        return out.toByteArray();
    }

    private static int sizeOf(String text) {
        int at = text.lastIndexOf("/Size ");
        int end = at + 6;
        while (Character.isDigit(text.charAt(end))) {
            end++;
        }
        return Integer.parseInt(text.substring(at + 6, end));
    }

    private void writeObjects(ByteArrayOutputStream out, Map<Integer, Long> offsets) {
        writeObjects(out, objects, offsets);
    }

    private static void writeObjects(ByteArrayOutputStream out, Map<Integer, byte[]> toWrite, Map<Integer, Long> offsets) {
        for (Map.Entry<Integer, byte[]> entry : toWrite.entrySet()) {
            offsets.put(entry.getKey(), (long) out.size());
            out.writeBytes(latin1(entry.getKey() + " 0 obj\n"));
            out.writeBytes(entry.getValue());
            out.writeBytes(latin1("\nendobj\n"));
        }
    }

    private static String xrefTable(Map<Integer, Long> offsets, boolean withFreeHead) {
        StringBuilder xref = new StringBuilder("xref\n");
        List<Integer> numbers = new ArrayList<>(offsets.keySet());
        if (withFreeHead) {
            xref.append("0 1\n0000000000 65535 f \n");
        }
        int i = 0;
        while (i < numbers.size()) {
            int start = numbers.get(i);
            int end = i;
            while (end + 1 < numbers.size() && numbers.get(end + 1) == numbers.get(end) + 1) {
                end++;
            }
            xref.append(start).append(' ').append(end - i + 1).append('\n');
            for (int k = i; k <= end; k++) {
                xref.append("%010d 00000 n \n".formatted(offsets.get(numbers.get(k))));
            }
            i = end + 1;
        }
        return xref.toString();
    }

    private static byte[] packObjectStream(TreeMap<Integer, byte[]> plain, int[] compressed) {
        StringBuilder header = new StringBuilder();
        ByteArrayOutputStream bodies = new ByteArrayOutputStream();
        for (int number : compressed) {
            byte[] body = plain.remove(number);
            header.append(number).append(' ').append(bodies.size()).append(' ');
            bodies.writeBytes(body);
            bodies.writeBytes(latin1("\n"));
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1(header.toString()));
        out.writeBytes(bodies.toByteArray());
        return out.toByteArray();
    }

    private static int firstOffset(int[] compressed, Map<Integer, byte[]> objects) {
        StringBuilder header = new StringBuilder();
        int offset = 0;
        for (int number : compressed) {
            header.append(number).append(' ').append(offset).append(' ');
            offset += objects.get(number).length + 1;
        }
        return header.length();
    }

    private static int indexOf(int[] values, int wanted) {
        for (int i = 0; i < values.length; i++) {
            if (values[i] == wanted) {
                return i;
            }
        }
        return -1;
    }

    private static void put(byte[] target, int at, int width, long value) {
        for (int i = width - 1; i >= 0; i--) {
            target[at + i] = (byte) value;
            value >>= 8;
        }
    }

    static byte[] pngUp(byte[] rows, int columns) {
        int count = rows.length / columns;
        byte[] out = new byte[count * (columns + 1)];
        for (int r = 0; r < count; r++) {
            out[r * (columns + 1)] = 2;
            for (int c = 0; c < columns; c++) {
                int current = rows[r * columns + c] & 0xFF;
                int above = r == 0 ? 0 : rows[(r - 1) * columns + c] & 0xFF;
                out[r * (columns + 1) + 1 + c] = (byte) (current - above);
            }
        }
        return out;
    }

    private static byte[] streamBody(String dictionaryEntries, byte[] data) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.writeBytes(latin1("<< " + dictionaryEntries + " /Length " + data.length + " >>\nstream\n"));
        out.writeBytes(data);
        out.writeBytes(latin1("\nendstream"));
        return out.toByteArray();
    }

    static byte[] deflate(byte[] plain) {
        Deflater deflater = new Deflater();
        deflater.setInput(plain);
        deflater.finish();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buffer = new byte[4096];
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer));
        }
        deflater.end();
        return out.toByteArray();
    }

    static byte[] latin1(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }
}
