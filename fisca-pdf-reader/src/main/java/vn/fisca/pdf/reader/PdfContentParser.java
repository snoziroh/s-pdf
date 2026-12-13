package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Pull parser for decoded content streams (ISO 32000-1 section 7.8.2): operands followed by an operator, one
 * {@link PdfContentOperation} per {@link #next()} call. Inline images are read whole, including their binary data.
 *
 * <p>Content streams in the wild are often slightly broken, and a viewer keeps drawing what it can. The parser does the
 * same: a malformed token or a stray delimiter is skipped and counted in {@link #recoveredErrors()}, operands are
 * limited to {@link #MAX_OPERANDS} per operator, and an unterminated string or inline image ends the stream.
 */
public final class PdfContentParser {

    public static final int MAX_OPERANDS = 10_000;

    private final PdfTokenizer tokenizer;
    private final PdfObjectParser parser;
    private final PdfCursor cursor;
    private final byte[] content;
    private int recoveredErrors;
    private boolean finished;

    public PdfContentParser(byte[] content) {
        this(content, PdfReadLimits.defaults());
    }

    public PdfContentParser(byte[] content, PdfReadLimits limits) {
        this.content = Objects.requireNonNull(content, "content");
        this.cursor = new PdfCursor(new ByteArrayPdfSource(content), 0);
        this.tokenizer = new PdfTokenizer(cursor, limits);
        this.parser = new PdfObjectParser(tokenizer, limits);
    }

    /** Parses all operations at once. */
    public static List<PdfContentOperation> parseAll(byte[] content) {
        PdfContentParser parser = new PdfContentParser(content);
        List<PdfContentOperation> result = new ArrayList<>();
        for (PdfContentOperation op = parser.next(); op != null; op = parser.next()) {
            result.add(op);
        }
        return result;
    }

    /** Errors skipped so far (malformed tokens, stray delimiters, operand overflow). */
    public int recoveredErrors() {
        return recoveredErrors;
    }

    /** The next operation, or {@code null} at the end of the stream. Trailing operands without operator are dropped. */
    public PdfContentOperation next() {
        if (finished) {
            return null;
        }
        List<PdfObject> operands = new ArrayList<>();
        while (true) {
            PdfToken token;
            try {
                token = tokenizer.next();
            } catch (MalformedPdfException e) {
                if (!recover()) {
                    return null;
                }
                continue;
            }
            switch (token.type()) {
                case EOF -> {
                    finished = true;
                    return null;
                }
                case KEYWORD -> {
                    if ("BI".equals(token.text())) {
                        PdfInlineImage image = readInlineImage();
                        if (image == null) {
                            finished = true;
                            return null;
                        }
                        return new PdfContentOperation("BI", List.of(), image, cursor.position());
                    }
                    return new PdfContentOperation(token.text(), operands, null, cursor.position());
                }
                case ARRAY_END, DICT_END, R, OBJ, ENDOBJ, STREAM, ENDSTREAM -> recoveredErrors++;
                default -> {
                    try {
                        PdfObject operand = parser.parseObject(token);
                        if (operands.size() < MAX_OPERANDS) {
                            operands.add(operand);
                        } else {
                            recoveredErrors++;
                        }
                    } catch (MalformedPdfException | PdfReadLimitExceededException e) {
                        if (!recover()) {
                            return null;
                        }
                    }
                }
            }
        }
    }

    /** After a lexical error: skip one byte if the cursor did not move past the offending character. */
    private boolean recover() {
        recoveredErrors++;
        if (cursor.peek() < 0) {
            finished = true;
            return false;
        }
        int c = cursor.peek();
        if (PdfCursor.isDelimiter(c) || !PdfCursor.isRegular(c)) {
            cursor.read();
        }
        return true;
    }

    private PdfInlineImage readInlineImage() {
        PdfDictionary.Builder dictionary = PdfDictionary.builder();
        while (true) {
            PdfToken token;
            try {
                token = tokenizer.next();
            } catch (MalformedPdfException e) {
                recoveredErrors++;
                return null;
            }
            if (token.type() == PdfToken.Type.EOF) {
                return null;
            }
            if (token.isKeyword("ID")) {
                break;
            }
            if (token.type() != PdfToken.Type.NAME) {
                recoveredErrors++;
                continue;
            }
            try {
                PdfObject value = parser.parseObject();
                dictionary.put(PdfName.of(token.text()), value);
            } catch (MalformedPdfException e) {
                recoveredErrors++;
            }
        }
        // A single white-space character follows ID; the data runs up to "EI" that stands alone.
        long start = cursor.position();
        if (start < content.length && PdfCursor.isWhitespace(content[(int) start] & 0xFF)) {
            start++;
        }
        int end = findEndOfInlineImage((int) start);
        if (end < 0) {
            return null;
        }
        byte[] data = java.util.Arrays.copyOfRange(content, (int) start, end);
        int ei = content[end] == 'E' ? end : end + 1;
        cursor.seek(Math.min(content.length, ei + 2L));
        return new PdfInlineImage(dictionary.build(), data);
    }

    /**
     * Index of the white space that precedes a stand-alone {@code EI}, or of the {@code E} itself if the data runs
     * right up to it; -1 if there is none.
     */
    private int findEndOfInlineImage(int from) {
        for (int i = from; i + 1 < content.length; i++) {
            if (content[i] == 'E' && content[i + 1] == 'I'
                    && (i == from || PdfCursor.isWhitespace(content[i - 1] & 0xFF))
                    && (i + 2 >= content.length || PdfCursor.isWhitespace(content[i + 2] & 0xFF)
                    || PdfCursor.isDelimiter(content[i + 2] & 0xFF))) {
                if (i > from && PdfCursor.isWhitespace(content[i - 1] & 0xFF)) {
                    return i - 1;
                }
                return i;
            }
        }
        return -1;
    }
}
