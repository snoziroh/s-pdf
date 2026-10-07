package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfBoolean;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfNull;
import vn.fisca.pdf.core.PdfNumber;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Parses direct objects (and references) from a {@link PdfTokenizer}. Stream bodies and {@code n g obj} wrappers are
 * the resolver's concern.
 *
 * <p>Dictionary policy: a duplicate key keeps the last value (as most viewers do); an entry whose value is
 * {@code null} is dropped, because ISO 32000-1 7.3.9 defines it as equivalent to an absent entry.
 */
final class PdfObjectParser {

    private final PdfTokenizer tokenizer;
    private final PdfReadLimits limits;

    PdfObjectParser(PdfTokenizer tokenizer, PdfReadLimits limits) {
        this.tokenizer = tokenizer;
        this.limits = limits;
    }

    PdfTokenizer tokenizer() {
        return tokenizer;
    }

    PdfObject parseObject() {
        return parseObject(tokenizer.next(), 0);
    }

    /** Parses an object whose first token has already been read (used by callers that peeked at the keyword). */
    PdfObject parseObject(PdfToken first) {
        return parseObject(first, 0);
    }

    private PdfObject parseObject(PdfToken token, int depth) {
        if (depth > limits.maxNestingDepth()) {
            throw new MalformedPdfException("Objects nested deeper than " + limits.maxNestingDepth() + " at offset " + token.offset());
        }
        switch (token.type()) {
            case NUMBER:
                return parseNumberOrReference(token);
            case NAME:
                return PdfName.of(token.text());
            case STRING, HEX_STRING:
                return PdfString.ofBytes(token.bytes());
            case TRUE:
                return PdfBoolean.TRUE;
            case FALSE:
                return PdfBoolean.FALSE;
            case NULL:
                return PdfNull.INSTANCE;
            case ARRAY_START:
                return parseArray(token, depth);
            case DICT_START:
                return parseDictionary(token, depth);
            case EOF:
                throw new MalformedPdfException("Unexpected end of file while reading an object (offset " + token.offset() + ")");
            default:
                throw new MalformedPdfException("Unexpected token " + token + " where an object was expected");
        }
    }

    private PdfObject parseArray(PdfToken start, int depth) {
        List<PdfObject> items = new ArrayList<>();
        while (true) {
            PdfToken token = tokenizer.next();
            if (token.type() == PdfToken.Type.ARRAY_END) {
                return new PdfArray(items);
            }
            if (token.type() == PdfToken.Type.EOF) {
                throw new MalformedPdfException("Unterminated array starting at offset " + start.offset());
            }
            if (items.size() >= limits.maxArrayEntries()) {
                throw new PdfReadLimitExceededException("Array with more than " + limits.maxArrayEntries()
                        + " entries at offset " + start.offset());
            }
            items.add(parseObject(token, depth + 1));
        }
    }

    private PdfDictionary parseDictionary(PdfToken start, int depth) {
        PdfDictionary.Builder builder = PdfDictionary.builder();
        int count = 0;
        while (true) {
            PdfToken key = tokenizer.next();
            if (key.type() == PdfToken.Type.DICT_END) {
                return builder.build();
            }
            if (key.type() == PdfToken.Type.EOF) {
                throw new MalformedPdfException("Unterminated dictionary starting at offset " + start.offset());
            }
            if (key.type() != PdfToken.Type.NAME) {
                throw new MalformedPdfException("Dictionary key at offset " + key.offset() + " is not a name: " + key);
            }
            if (++count > limits.maxDictionaryEntries()) {
                throw new PdfReadLimitExceededException("Dictionary with more than " + limits.maxDictionaryEntries()
                        + " entries at offset " + start.offset());
            }
            PdfObject value = parseObject(tokenizer.next(), depth + 1);
            if (value == PdfNull.INSTANCE) {
                builder.remove(key.text());
            } else {
                builder.put(key.text(), value);
            }
        }
    }

    private PdfObject parseNumberOrReference(PdfToken first) {
        if (first.isUnsignedInteger()) {
            PdfCursor cursor = tokenizer.cursor();
            long mark = cursor.position();
            PdfToken second = tokenizer.next();
            if (second.isUnsignedInteger()) {
                PdfToken third = tokenizer.next();
                if (third.type() == PdfToken.Type.R) {
                    return toReference(first, second);
                }
            }
            cursor.seek(mark);
        }
        return toNumber(first);
    }

    private PdfObject toReference(PdfToken number, PdfToken generation) {
        long n = parseUnsigned(number);
        long g = parseUnsigned(generation);
        if (g > PdfIndirectReference.MAX_GENERATION) {
            throw new MalformedPdfException("Generation number " + g + " out of range at offset " + generation.offset());
        }
        if (n > limits.maxObjects()) {
            throw new MalformedPdfException("Object number " + n + " is beyond the object limit at offset " + number.offset());
        }
        if (n == 0) {
            return PdfNull.INSTANCE; // a reference to the free object 0 is null
        }
        return new PdfIndirectReference((int) n, (int) g);
    }

    private static PdfNumber toNumber(PdfToken token) {
        try {
            return new PdfNumber(new BigDecimal(token.text()));
        } catch (NumberFormatException e) {
            throw new MalformedPdfException("Malformed number at offset " + token.offset(), e);
        }
    }

    static long parseUnsigned(PdfToken token) {
        String text = token.text();
        if (text.length() > 18) {
            throw new MalformedPdfException("Integer too large at offset " + token.offset());
        }
        return Long.parseLong(text);
    }
}
