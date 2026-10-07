package vn.fisca.pdf.reader;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;

/**
 * Pull tokenizer over a {@link PdfCursor}: one token per call, never the whole file at once. Stream bodies are not
 * tokenized; the object parser reads them by length after the {@code stream} keyword.
 */
final class PdfTokenizer {

    private static final int MAX_NUMBER_LEXEME = 64;
    private static final int MAX_KEYWORD_LENGTH = 256;

    private final PdfCursor cursor;
    private final PdfReadLimits limits;

    PdfTokenizer(PdfCursor cursor, PdfReadLimits limits) {
        this.cursor = cursor;
        this.limits = limits;
    }

    PdfCursor cursor() {
        return cursor;
    }

    PdfToken next() {
        cursor.skipWhitespace();
        long start = cursor.position();
        int c = cursor.peek();
        if (c < 0) {
            return PdfToken.of(PdfToken.Type.EOF, start);
        }
        switch (c) {
            case '[':
                cursor.read();
                return PdfToken.of(PdfToken.Type.ARRAY_START, start);
            case ']':
                cursor.read();
                return PdfToken.of(PdfToken.Type.ARRAY_END, start);
            case '<':
                cursor.read();
                if (cursor.peek() == '<') {
                    cursor.read();
                    return PdfToken.of(PdfToken.Type.DICT_START, start);
                }
                return new PdfToken(PdfToken.Type.HEX_STRING, start, null, readHexString());
            case '>':
                cursor.read();
                if (cursor.peek() == '>') {
                    cursor.read();
                    return PdfToken.of(PdfToken.Type.DICT_END, start);
                }
                throw new MalformedPdfException("Stray '>' at offset " + start);
            case '(':
                cursor.read();
                return new PdfToken(PdfToken.Type.STRING, start, null, readLiteralString());
            case '/':
                cursor.read();
                return new PdfToken(PdfToken.Type.NAME, start, readName(), null);
            case ')', '{', '}':
                throw new MalformedPdfException("Unexpected delimiter '" + (char) c + "' at offset " + start);
            default:
                return readWord(start);
        }
    }

    private PdfToken readWord(long start) {
        StringBuilder word = new StringBuilder();
        while (PdfCursor.isRegular(cursor.peek())) {
            if (word.length() >= MAX_KEYWORD_LENGTH) {
                throw new MalformedPdfException("Overlong token at offset " + start);
            }
            word.append((char) cursor.read());
        }
        String text = word.toString();
        if (looksNumeric(text.charAt(0))) {
            if (!isNumber(text)) {
                throw new MalformedPdfException("Malformed number '" + abbreviate(text) + "' at offset " + start);
            }
            return new PdfToken(PdfToken.Type.NUMBER, start, text, null);
        }
        PdfToken.Type type = switch (text) {
            case "true" -> PdfToken.Type.TRUE;
            case "false" -> PdfToken.Type.FALSE;
            case "null" -> PdfToken.Type.NULL;
            case "obj" -> PdfToken.Type.OBJ;
            case "endobj" -> PdfToken.Type.ENDOBJ;
            case "stream" -> PdfToken.Type.STREAM;
            case "endstream" -> PdfToken.Type.ENDSTREAM;
            case "R" -> PdfToken.Type.R;
            default -> PdfToken.Type.KEYWORD;
        };
        return new PdfToken(type, start, text, null);
    }

    private static boolean looksNumeric(char first) {
        return (first >= '0' && first <= '9') || first == '+' || first == '-' || first == '.';
    }

    /** {@code [+-]? digits* [. digits*]} with at least one digit: 123, -123, +4, 12.34, -.5, 5. */
    static boolean isNumber(String text) {
        if (text.length() > MAX_NUMBER_LEXEME) {
            return false;
        }
        int i = 0;
        if (text.charAt(0) == '+' || text.charAt(0) == '-') {
            i++;
        }
        int digits = 0;
        boolean dot = false;
        for (; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c >= '0' && c <= '9') {
                digits++;
            } else if (c == '.' && !dot) {
                dot = true;
            } else {
                return false;
            }
        }
        return digits > 0;
    }

    private String readName() {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        long start = cursor.position();
        while (PdfCursor.isRegular(cursor.peek())) {
            int c = cursor.read();
            if (c == '#') {
                int high = hexValue(cursor.read());
                int low = hexValue(cursor.read());
                if (high < 0 || low < 0) {
                    throw new MalformedPdfException("Malformed #-escape in name at offset " + start);
                }
                c = high << 4 | low;
                if (c == 0) {
                    throw new MalformedPdfException("Name contains #00 at offset " + start);
                }
            }
            out.write(c);
            if (out.size() > limits.maxStringBytes()) {
                throw new PdfReadLimitExceededException("Name longer than " + limits.maxStringBytes() + " bytes at offset " + start);
            }
        }
        byte[] bytes = out.toByteArray();
        try {
            return StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return new String(bytes, StandardCharsets.ISO_8859_1);
        }
    }

    private byte[] readHexString() {
        long start = cursor.position();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int pending = -1;
        while (true) {
            int c = cursor.read();
            if (c < 0) {
                throw new MalformedPdfException("Unterminated hex string starting at offset " + start);
            }
            if (c == '>') {
                break;
            }
            if (PdfCursor.isWhitespace(c)) {
                continue;
            }
            int value = hexValue(c);
            if (value < 0) {
                throw new MalformedPdfException("Invalid character in hex string at offset " + (cursor.position() - 1));
            }
            if (pending < 0) {
                pending = value;
            } else {
                out.write(pending << 4 | value);
                pending = -1;
                checkStringSize(out, start);
            }
        }
        if (pending >= 0) {
            out.write(pending << 4);
        }
        checkStringSize(out, start);
        return out.toByteArray();
    }

    private byte[] readLiteralString() {
        long start = cursor.position();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int depth = 1;
        while (true) {
            int c = cursor.read();
            if (c < 0) {
                throw new MalformedPdfException("Unterminated string starting at offset " + start);
            }
            switch (c) {
                case '(' -> {
                    depth++;
                    if (depth > limits.maxNestingDepth()) {
                        throw new MalformedPdfException("String parentheses nested deeper than " + limits.maxNestingDepth()
                                + " at offset " + start);
                    }
                    out.write(c);
                }
                case ')' -> {
                    depth--;
                    if (depth == 0) {
                        return out.toByteArray();
                    }
                    out.write(c);
                }
                case '\\' -> readEscape(out, start);
                case '\r' -> {
                    // A bare CR or CRLF inside a string is one line feed (ISO 32000-1 7.3.4.2).
                    if (cursor.peek() == '\n') {
                        cursor.read();
                    }
                    out.write('\n');
                }
                default -> out.write(c);
            }
            checkStringSize(out, start);
        }
    }

    private void readEscape(ByteArrayOutputStream out, long start) {
        int c = cursor.read();
        switch (c) {
            case -1 -> throw new MalformedPdfException("Unterminated string starting at offset " + start);
            case 'n' -> out.write('\n');
            case 'r' -> out.write('\r');
            case 't' -> out.write('\t');
            case 'b' -> out.write('\b');
            case 'f' -> out.write('\f');
            case '\r' -> {
                if (cursor.peek() == '\n') {
                    cursor.read();
                }
            }
            case '\n' -> {
            }
            case '0', '1', '2', '3', '4', '5', '6', '7' -> {
                int value = c - '0';
                for (int i = 0; i < 2; i++) {
                    int next = cursor.peek();
                    if (next < '0' || next > '7') {
                        break;
                    }
                    value = value * 8 + (cursor.read() - '0');
                }
                out.write(value & 0xFF);
            }
            default -> out.write(c); // \( \) \\ and any unknown escape: the backslash is ignored
        }
    }

    private void checkStringSize(ByteArrayOutputStream out, long start) {
        if (out.size() > limits.maxStringBytes()) {
            throw new PdfReadLimitExceededException("String longer than " + limits.maxStringBytes() + " bytes at offset " + start);
        }
    }

    static int hexValue(int c) {
        if (c >= '0' && c <= '9') {
            return c - '0';
        }
        if (c >= 'A' && c <= 'F') {
            return c - 'A' + 10;
        }
        if (c >= 'a' && c <= 'f') {
            return c - 'a' + 10;
        }
        return -1;
    }

    private static String abbreviate(String text) {
        return text.length() <= 24 ? text : text.substring(0, 24) + "...";
    }
}
