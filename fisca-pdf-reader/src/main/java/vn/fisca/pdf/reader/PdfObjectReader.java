package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;

/** Reads one {@code n g obj ... endobj} (with its stream, if any) at a file offset. */
final class PdfObjectReader {

    /** What was found at an offset. */
    record Found(int number, int generation, PdfObject object) {
    }

    private final PdfSource source;
    private final PdfReadLimits limits;

    PdfObjectReader(PdfSource source, PdfReadLimits limits) {
        this.source = source;
        this.limits = limits;
    }

    /**
     * @param expectedNumber     the number the cross-reference promised, or -1 to accept any (xref streams)
     * @param expectedGeneration the generation promised (ignored when expectedNumber is -1)
     * @param deref              resolves an indirect /Length
     */
    Found read(long offset, int expectedNumber, int expectedGeneration, Dereferencer deref) {
        if (offset < 0 || offset >= source.length()) {
            throw new MalformedPdfException("Object offset " + offset + " is outside the file (length " + source.length() + ")");
        }
        PdfCursor cursor = new PdfCursor(source, offset);
        PdfTokenizer tokenizer = new PdfTokenizer(cursor, limits);
        PdfToken number = tokenizer.next();
        PdfToken generation = tokenizer.next();
        PdfToken keyword = tokenizer.next();
        if (!number.isUnsignedInteger() || !generation.isUnsignedInteger() || keyword.type() != PdfToken.Type.OBJ) {
            throw new MalformedPdfException("No 'n g obj' header at offset " + offset);
        }
        long n = PdfObjectParser.parseUnsigned(number);
        long g = PdfObjectParser.parseUnsigned(generation);
        if (n < 1 || n > limits.maxObjects() || g > PdfIndirectReference.MAX_GENERATION) {
            throw new MalformedPdfException("Object header " + n + " " + g + " out of range at offset " + offset);
        }
        if (expectedNumber >= 0 && (n != expectedNumber || g != expectedGeneration)) {
            throw new MalformedPdfException("Object header at offset " + offset + " is " + n + " " + g
                    + " but the cross-reference says " + expectedNumber + " " + expectedGeneration);
        }
        PdfObjectParser parser = new PdfObjectParser(tokenizer, limits);
        PdfObject object = parser.parseObject();
        PdfToken next = tokenizer.next();
        if (next.type() == PdfToken.Type.STREAM) {
            if (!(object instanceof PdfDictionary dictionary)) {
                throw new MalformedPdfException("'stream' after a non-dictionary object at offset " + next.offset());
            }
            object = readStream(cursor, tokenizer, dictionary, deref, offset);
        } else if (next.type() != PdfToken.Type.ENDOBJ) {
            throw new MalformedPdfException("Expected 'endobj' for object " + n + " " + g + " but found " + next);
        }
        return new Found((int) n, (int) g, object);
    }

    private PdfStream readStream(PdfCursor cursor, PdfTokenizer tokenizer, PdfDictionary dictionary,
                                 Dereferencer deref, long objectOffset) {
        int c = cursor.read();
        if (c == '\r') {
            if (cursor.peek() == '\n') {
                cursor.read();
            }
        } else if (c != '\n') {
            throw new MalformedPdfException("'stream' must be followed by an end-of-line (object at offset " + objectOffset + ")");
        }
        PdfObject lengthObject = deref.deref(dictionary.get("Length"));
        if (lengthObject == null) {
            throw new MalformedPdfException("Stream without /Length (object at offset " + objectOffset + ")");
        }
        Long length = PdfValues.asLong(lengthObject);
        if (length == null || length < 0) {
            throw new MalformedPdfException("Invalid stream /Length (object at offset " + objectOffset + ")");
        }
        if (length > limits.maxStreamBytes()) {
            throw new PdfReadLimitExceededException("Stream of " + length + " bytes exceeds the limit of " + limits.maxStreamBytes());
        }
        long dataStart = cursor.position();
        PdfSources.checkRange(dataStart, length, cursor.length());
        byte[] data = cursor.readBytes(PdfSources.toInt(length, "Stream"));
        PdfToken end = tokenizer.next();
        if (end.type() != PdfToken.Type.ENDSTREAM) {
            throw new MalformedPdfException("Stream /Length " + length + " does not end at 'endstream' (object at offset "
                    + objectOffset + ")");
        }
        PdfToken endObject = tokenizer.next();
        if (endObject.type() != PdfToken.Type.ENDOBJ) {
            throw new MalformedPdfException("Expected 'endobj' after endstream but found " + endObject);
        }
        return PdfStream.ofStored(dictionary, data);
    }
}
