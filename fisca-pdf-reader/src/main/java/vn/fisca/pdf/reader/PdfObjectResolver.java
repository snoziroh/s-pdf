package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Resolves indirect references on demand: cross-reference lookup, parse at the offset (or out of an object stream),
 * cache. Parsed objects keep their inner references unresolved (lazy), so cyclic graphs such as Page -> Parent -> Kids
 * cost nothing; only a cycle in what resolving itself needs (an indirect /Length, an object stream) is detected and
 * reported. One resolver belongs to one document and is not thread-safe.
 */
public final class PdfObjectResolver implements Dereferencer {

    private static final int OBJECT_STREAM_CACHE = 16;

    private final PdfXrefTable xref;
    private final PdfReadLimits limits;
    private final PdfObjectReader objectReader;
    private final PdfStreamDecoder decoder;
    private final Map<Integer, PdfObject> cache = new HashMap<>();
    private final Set<Integer> inProgress = new HashSet<>();
    private final Map<Integer, ObjectStream> objectStreams = new LinkedHashMap<>(OBJECT_STREAM_CACHE, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<Integer, ObjectStream> eldest) {
            return size() > OBJECT_STREAM_CACHE;
        }
    };

    PdfObjectResolver(PdfSource source, PdfXrefTable xref, PdfReadLimits limits) {
        this.xref = xref;
        this.limits = limits;
        this.objectReader = new PdfObjectReader(source, limits);
        this.decoder = new PdfStreamDecoder(limits);
    }

    public PdfXrefTable xref() {
        return xref;
    }

    /** The object a reference designates; the null object when it is free, unknown, or has a stale generation. */
    public PdfObject resolve(PdfIndirectReference reference) {
        PdfObject current = reference;
        for (int hops = 0; current instanceof PdfIndirectReference ref; hops++) {
            if (hops > limits.maxNestingDepth()) {
                throw new MalformedPdfException("Chain of indirect objects that are themselves references is too long");
            }
            current = load(ref);
        }
        return current;
    }

    /** {@code object} itself unless it is a reference, in which case the designated object. {@code null} passes through. */
    @Override
    public PdfObject deref(PdfObject object) {
        return object instanceof PdfIndirectReference reference ? resolve(reference) : object;
    }

    byte[] decode(PdfStream stream) {
        return decoder.decode(stream, this);
    }

    PdfPartialDecode decodePartially(PdfStream stream) {
        return decoder.decodePartially(stream, this);
    }

    private PdfObject load(PdfIndirectReference reference) {
        int number = reference.number();
        PdfObject cached = cache.get(number);
        if (cached != null) {
            return generationMatches(reference) ? cached : PdfNull.INSTANCE;
        }
        PdfXrefEntry entry = xref.get(number);
        if (entry == null || entry.type() == PdfXrefEntry.Type.FREE || !generationMatches(reference)) {
            return PdfNull.INSTANCE;
        }
        if (!inProgress.add(number)) {
            throw new MalformedPdfException("Object " + number + " cannot be loaded because loading it needs itself");
        }
        try {
            PdfObject object = entry.type() == PdfXrefEntry.Type.IN_USE ? readInUse(entry) : readCompressed(entry);
            cache.put(number, object);
            return object;
        } finally {
            inProgress.remove(number);
        }
    }

    private boolean generationMatches(PdfIndirectReference reference) {
        PdfXrefEntry entry = xref.get(reference.number());
        if (entry == null) {
            return false;
        }
        // Objects inside object streams always have generation 0; the entry's generation field is their index there.
        int generation = entry.type() == PdfXrefEntry.Type.COMPRESSED ? 0 : entry.generation();
        return reference.generation() == generation;
    }

    private PdfObject readInUse(PdfXrefEntry entry) {
        return objectReader.read(entry.offset(), entry.objectNumber(), entry.generation(), this).object();
    }

    private PdfObject readCompressed(PdfXrefEntry entry) {
        int streamNumber = entry.objectStreamNumber();
        PdfXrefEntry container = xref.get(streamNumber);
        if (container == null || container.type() != PdfXrefEntry.Type.IN_USE) {
            throw new MalformedPdfException("Object " + entry.objectNumber() + " claims to be in object stream "
                    + streamNumber + ", which is not a plain in-use object");
        }
        ObjectStream objectStream = objectStreams.get(streamNumber);
        if (objectStream == null) {
            PdfObject object = load(new PdfIndirectReference(streamNumber, container.generation()));
            if (!(object instanceof PdfStream stream)
                    || !PdfName.of("ObjStm").equals(stream.dictionary().get("Type"))) {
                throw new MalformedPdfException("Object " + streamNumber + " is not an object stream");
            }
            objectStream = parseObjectStream(stream);
            objectStreams.put(streamNumber, objectStream);
        }
        return objectStream.get(entry.objectNumber(), entry.indexInObjectStream());
    }

    private ObjectStream parseObjectStream(PdfStream stream) {
        PdfDictionary dictionary = stream.dictionary();
        long count = PdfValues.requireLong(deref(dictionary.get("N")), "Object stream /N");
        long first = PdfValues.requireLong(deref(dictionary.get("First")), "Object stream /First");
        if (count < 0 || count > limits.maxObjectStreamObjects()) {
            throw new PdfReadLimitExceededException("Object stream /N " + count + " is out of range");
        }
        byte[] data = decode(stream);
        if (first < 0 || first > data.length) {
            throw new MalformedPdfException("Object stream /First is outside the stream data");
        }
        int n = (int) count;
        int[] numbers = new int[n];
        long[] offsets = new long[n];
        PdfCursor cursor = new PdfCursor(new ByteArrayPdfSource(data), 0);
        PdfTokenizer tokenizer = new PdfTokenizer(cursor, limits);
        for (int i = 0; i < n; i++) {
            PdfToken number = tokenizer.next();
            PdfToken offset = tokenizer.next();
            if (!number.isUnsignedInteger() || !offset.isUnsignedInteger()) {
                throw new MalformedPdfException("Malformed object stream header (entry " + i + ")");
            }
            long objectNumber = PdfObjectParser.parseUnsigned(number);
            long objectOffset = PdfObjectParser.parseUnsigned(offset);
            if (objectNumber < 1 || objectNumber > limits.maxObjects() || PdfSources.add(first, objectOffset) >= data.length) {
                throw new MalformedPdfException("Object stream header entry " + i + " is out of range");
            }
            numbers[i] = (int) objectNumber;
            offsets[i] = first + objectOffset;
        }
        return new ObjectStream(data, numbers, offsets);
    }

    private final class ObjectStream {

        private final byte[] data;
        private final int[] numbers;
        private final long[] offsets;

        ObjectStream(byte[] data, int[] numbers, long[] offsets) {
            this.data = data;
            this.numbers = numbers;
            this.offsets = offsets;
        }

        PdfObject get(int objectNumber, int index) {
            int position = index;
            if (position < 0 || position >= numbers.length || numbers[position] != objectNumber) {
                position = -1;
                for (int i = 0; i < numbers.length; i++) {
                    if (numbers[i] == objectNumber) {
                        position = i;
                        break;
                    }
                }
                if (position < 0) {
                    throw new MalformedPdfException("Object " + objectNumber + " is not in the object stream that should hold it");
                }
            }
            PdfCursor cursor = new PdfCursor(new ByteArrayPdfSource(data), offsets[position]);
            return new PdfObjectParser(new PdfTokenizer(cursor, limits), limits).parseObject();
        }
    }
}
