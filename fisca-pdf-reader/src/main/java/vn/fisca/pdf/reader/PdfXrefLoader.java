package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Finds {@code startxref} and walks the cross-reference chain from the newest revision back through /Prev,
 * understanding classic tables, cross-reference streams and hybrid files (/XRefStm). The newest revision wins.
 */
final class PdfXrefLoader {

    /** Result of loading: the merged table plus the merged trailer. */
    record Loaded(PdfXrefTable table, PdfDictionary trailer, int revisions) {
    }

    private static final int START_XREF_WINDOW = 2048;
    private static final String[] TRAILER_KEYS = {"Root", "Info", "ID", "Encrypt", "Size"};

    private final PdfSource source;
    private final PdfReadLimits limits;
    private final PdfObjectReader objectReader;
    private final PdfStreamDecoder decoder;

    PdfXrefLoader(PdfSource source, PdfReadLimits limits) {
        this.source = source;
        this.limits = limits;
        this.objectReader = new PdfObjectReader(source, limits);
        this.decoder = new PdfStreamDecoder(limits);
    }

    Loaded load() {
        PdfXrefTable table = new PdfXrefTable();
        List<PdfDictionary> trailers = new ArrayList<>();
        Set<Long> visited = new HashSet<>();
        long next = findStartXref();
        int sections = 0;
        while (next >= 0) {
            sections = enter(visited, sections, next);
            Section section = readSection(next);
            rejectEncryption(section.trailer);
            trailers.add(section.trailer);
            List<PdfXrefEntry> hybrid = List.of();
            if (section.hybridOffset >= 0) {
                sections = enter(visited, sections, section.hybridOffset);
                Section stream = readStreamSection(section.hybridOffset);
                rejectEncryption(stream.trailer);
                hybrid = stream.entries;
            }
            addSection(table, section.entries, hybrid);
            next = prevOffset(section.trailer);
        }
        PdfDictionary trailer = mergeTrailers(trailers);
        if (!(trailer.get("Root") instanceof PdfIndirectReference)) {
            throw new MalformedPdfException("Trailer has no /Root reference");
        }
        Long size = PdfValues.asLong(trailer.get("Size"));
        if (size == null || size < 1 || size > (long) limits.maxObjects() + 1) {
            throw new MalformedPdfException("Trailer /Size is missing or out of range");
        }
        return new Loaded(table, trailer, trailers.size());
    }

    private int enter(Set<Long> visited, int sections, long offset) {
        if (!visited.add(offset)) {
            throw new MalformedPdfException("Cross-reference chain loops back to offset " + offset);
        }
        if (sections + 1 > limits.maxXrefSections()) {
            throw new PdfReadLimitExceededException("More than " + limits.maxXrefSections() + " cross-reference sections");
        }
        return sections + 1;
    }

    private static void rejectEncryption(PdfDictionary trailer) {
        if (trailer.get("Encrypt") != null) {
            throw new EncryptedPdfNotSupportedException("The PDF is encrypted (trailer has /Encrypt); encrypted PDFs are not supported");
        }
    }

    private long prevOffset(PdfDictionary trailer) {
        PdfObject prev = trailer.get("Prev");
        if (prev == null) {
            return -1;
        }
        Long offset = PdfValues.asLong(prev);
        if (offset == null || offset < 0 || offset >= source.length()) {
            throw new MalformedPdfException("Trailer /Prev is not a valid offset");
        }
        return offset;
    }

    private static PdfDictionary mergeTrailers(List<PdfDictionary> newestFirst) {
        PdfDictionary.Builder merged = newestFirst.get(0).toBuilder();
        for (PdfDictionary older : newestFirst.subList(1, newestFirst.size())) {
            for (String key : TRAILER_KEYS) {
                PdfObject value = older.get(key);
                if (value != null && merged.build().get(key) == null) {
                    merged.put(key, value);
                }
            }
        }
        return merged.build();
    }

    /** Within one revision classic entries win, then /XRefStm entries, then (for hidden objects) classic free entries. */
    private static void addSection(PdfXrefTable table, List<PdfXrefEntry> entries, List<PdfXrefEntry> hybrid) {
        for (PdfXrefEntry entry : entries) {
            if (entry.type() != PdfXrefEntry.Type.FREE) {
                table.addIfAbsent(entry);
            }
        }
        for (PdfXrefEntry entry : hybrid) {
            table.addIfAbsent(entry);
        }
        for (PdfXrefEntry entry : entries) {
            if (entry.type() == PdfXrefEntry.Type.FREE) {
                table.addIfAbsent(entry);
            }
        }
    }

    long findStartXref() {
        long length = source.length();
        int window = (int) Math.min(START_XREF_WINDOW, length);
        byte[] tail = new byte[window];
        source.read(length - window, tail, 0, window);
        byte[] keyword = {'s', 't', 'a', 'r', 't', 'x', 'r', 'e', 'f'};
        int found = -1;
        for (int i = window - keyword.length; i >= 0 && found < 0; i--) {
            boolean match = true;
            for (int j = 0; j < keyword.length && match; j++) {
                match = tail[i + j] == keyword[j];
            }
            if (match) {
                found = i;
            }
        }
        if (found < 0) {
            throw new MalformedPdfException("'startxref' not found in the last " + window + " bytes of the file");
        }
        PdfCursor cursor = new PdfCursor(source, length - window + found + keyword.length);
        PdfToken number = new PdfTokenizer(cursor, limits).next();
        if (!number.isUnsignedInteger()) {
            throw new MalformedPdfException("'startxref' is not followed by an offset");
        }
        long offset = PdfObjectParser.parseUnsigned(number);
        if (offset >= length) {
            throw new MalformedPdfException("startxref offset " + offset + " is outside the file (length " + length + ")");
        }
        return offset;
    }

    /** One revision's cross-reference: its trailer, its entries, and the /XRefStm offset of a hybrid file (or -1). */
    private record Section(PdfDictionary trailer, List<PdfXrefEntry> entries, long hybridOffset) {
    }

    private Section readSection(long offset) {
        PdfCursor cursor = new PdfCursor(source, offset);
        PdfTokenizer tokenizer = new PdfTokenizer(cursor, limits);
        PdfToken first = tokenizer.next();
        if (first.isKeyword("xref")) {
            return readClassic(tokenizer);
        }
        if (first.isUnsignedInteger()) {
            return readStreamSection(offset);
        }
        throw new MalformedPdfException("No cross-reference table or stream at offset " + offset);
    }

    private Section readClassic(PdfTokenizer tokenizer) {
        List<PdfXrefEntry> entries = new ArrayList<>();
        while (true) {
            PdfToken token = tokenizer.next();
            if (token.isKeyword("trailer")) {
                break;
            }
            PdfToken count = tokenizer.next();
            if (!token.isUnsignedInteger() || !count.isUnsignedInteger()) {
                throw new MalformedPdfException("Malformed cross-reference subsection header at offset " + token.offset());
            }
            long start = PdfObjectParser.parseUnsigned(token);
            long n = PdfObjectParser.parseUnsigned(count);
            if (n > limits.maxObjects() || PdfSources.add(start, n) - 1 > limits.maxObjects()) {
                throw new PdfReadLimitExceededException("Cross-reference subsection " + start + " " + n + " exceeds the object limit");
            }
            for (long i = 0; i < n; i++) {
                PdfToken offset = tokenizer.next();
                PdfToken generation = tokenizer.next();
                PdfToken type = tokenizer.next();
                if (!offset.isUnsignedInteger() || !generation.isUnsignedInteger()
                        || !(type.isKeyword("n") || type.isKeyword("f"))) {
                    throw new MalformedPdfException("Malformed cross-reference entry at offset " + offset.offset());
                }
                long fileOffset = PdfObjectParser.parseUnsigned(offset);
                long gen = PdfObjectParser.parseUnsigned(generation);
                boolean free = type.isKeyword("f") || fileOffset == 0;
                if (gen > PdfIndirectReference.MAX_GENERATION) {
                    if (!free) {
                        throw new MalformedPdfException("Generation " + gen + " out of range in cross-reference entry");
                    }
                    // Some writers (Pillow among them) put 65536 on the head of the free list; the number on a free
                    // entry only matters if the object is ever reused, so clamp it rather than reject the file.
                    gen = PdfIndirectReference.MAX_GENERATION;
                }
                int number = (int) (start + i);
                if (free) {
                    entries.add(PdfXrefEntry.free(number, (int) gen));
                } else {
                    if (fileOffset >= source.length()) {
                        throw new MalformedPdfException("Cross-reference offset " + fileOffset + " for object " + number
                                + " is outside the file (length " + source.length() + ")");
                    }
                    entries.add(PdfXrefEntry.inUse(number, fileOffset, (int) gen));
                }
            }
        }
        PdfObject trailer = new PdfObjectParser(tokenizer, limits).parseObject();
        if (!(trailer instanceof PdfDictionary dictionary)) {
            throw new MalformedPdfException("Trailer is not a dictionary");
        }
        return new Section(dictionary, entries, hybridOffset(dictionary));
    }

    private long hybridOffset(PdfDictionary trailer) {
        PdfObject stm = trailer.get("XRefStm");
        if (stm == null) {
            return -1;
        }
        Long offset = PdfValues.asLong(stm);
        if (offset == null || offset < 0 || offset >= source.length()) {
            throw new MalformedPdfException("Trailer /XRefStm is not a valid offset");
        }
        return offset;
    }

    private Section readStreamSection(long offset) {
        PdfObjectReader.Found found = objectReader.read(offset, -1, 0, PdfXrefLoader::noIndirect);
        if (!(found.object() instanceof PdfStream stream)
                || !PdfName.of("XRef").equals(stream.dictionary().get("Type"))) {
            throw new MalformedPdfException("Object at offset " + offset + " is not a cross-reference stream");
        }
        return new Section(stream.dictionary(), decodeXrefStream(stream), -1);
    }

    private static PdfObject noIndirect(PdfObject object) {
        if (object instanceof PdfIndirectReference) {
            throw new MalformedPdfException("Indirect references are not allowed inside a cross-reference stream's own dictionary");
        }
        return object;
    }

    private List<PdfXrefEntry> decodeXrefStream(PdfStream stream) {
        PdfDictionary dictionary = stream.dictionary();
        if (!(dictionary.get("W") instanceof PdfArray w) || w.size() != 3) {
            throw new MalformedPdfException("Cross-reference stream /W must be an array of three integers");
        }
        int[] widths = new int[3];
        for (int i = 0; i < 3; i++) {
            Long width = PdfValues.asLong(w.items().get(i));
            if (width == null || width < 0 || width > 8) {
                throw new MalformedPdfException("Cross-reference stream /W entry out of range (0..8)");
            }
            widths[i] = (int) (long) width;
        }
        int entrySize = widths[0] + widths[1] + widths[2];
        if (entrySize == 0) {
            throw new MalformedPdfException("Cross-reference stream /W is all zero");
        }
        Long size = PdfValues.asLong(dictionary.get("Size"));
        if (size == null || size < 1 || size > (long) limits.maxObjects() + 1) {
            throw new MalformedPdfException("Cross-reference stream /Size is missing or out of range");
        }
        List<long[]> subsections = new ArrayList<>();
        if (dictionary.get("Index") == null) {
            subsections.add(new long[]{0, size});
        } else {
            if (!(dictionary.get("Index") instanceof PdfArray index) || index.size() % 2 != 0) {
                throw new MalformedPdfException("Cross-reference stream /Index must be an array of integer pairs");
            }
            for (int i = 0; i < index.size(); i += 2) {
                Long start = PdfValues.asLong(index.items().get(i));
                Long count = PdfValues.asLong(index.items().get(i + 1));
                if (start == null || count == null || start < 0 || count < 0) {
                    throw new MalformedPdfException("Cross-reference stream /Index holds a non-integer or negative value");
                }
                subsections.add(new long[]{start, count});
            }
        }
        byte[] data = decoder.decode(stream, PdfXrefLoader::noIndirect);
        long position = 0;
        List<PdfXrefEntry> entries = new ArrayList<>();
        for (long[] subsection : subsections) {
            long start = subsection[0];
            long count = subsection[1];
            if (count > limits.maxObjects() || PdfSources.add(start, count) - 1 > limits.maxObjects()) {
                throw new PdfReadLimitExceededException("Cross-reference stream subsection exceeds the object limit");
            }
            long end = PdfSources.add(position, PdfSources.multiply(count, entrySize));
            if (end > data.length) {
                throw new MalformedPdfException("Cross-reference stream data is shorter than /Index and /W require");
            }
            for (long i = 0; i < count; i++) {
                long type = widths[0] == 0 ? 1 : field(data, position, widths[0]);
                long second = field(data, position + widths[0], widths[1]);
                long third = field(data, position + widths[0] + widths[1], widths[2]);
                position += entrySize;
                long number = start + i;
                if (number < 1 && type != 0) {
                    throw new MalformedPdfException("Cross-reference stream marks object 0 as in use");
                }
                if (number == 0) {
                    continue;
                }
                if (type == 0) {
                    entries.add(PdfXrefEntry.free((int) number, (int) Math.min(third, PdfIndirectReference.MAX_GENERATION)));
                } else if (type == 1) {
                    if (second < 0 || second >= source.length() || third < 0 || third > PdfIndirectReference.MAX_GENERATION) {
                        throw new MalformedPdfException("Cross-reference stream entry for object " + number + " is out of range");
                    }
                    entries.add(second == 0 ? PdfXrefEntry.free((int) number, 0)
                            : PdfXrefEntry.inUse((int) number, second, (int) third));
                } else if (type == 2) {
                    if (second < 1 || second > limits.maxObjects() || third < 0 || third > limits.maxObjectStreamObjects()) {
                        throw new MalformedPdfException("Cross-reference stream compressed entry for object " + number
                                + " is out of range");
                    }
                    entries.add(PdfXrefEntry.compressed((int) number, (int) second, (int) third));
                }
                // Unknown types are treated as references to the null object, as the specification says.
            }
        }
        return entries;
    }

    private static long field(byte[] data, long position, int width) {
        long value = 0;
        for (int i = 0; i < width; i++) {
            value = value << 8 | (data[(int) position + i] & 0xFF);
        }
        if (value < 0) {
            throw new MalformedPdfException("Cross-reference stream field overflows");
        }
        return value;
    }
}
