package vn.fisca.pdf.reader;

/**
 * A positioned, buffered view over a {@link PdfSource}: the tokenizer reads through this so it never needs the whole
 * file in memory. Not thread-safe; each parse uses its own cursor.
 */
final class PdfCursor {

    private static final int BUFFER_SIZE = 8192;

    private final PdfSource source;
    private final long length;
    private final byte[] buffer = new byte[BUFFER_SIZE];
    private long bufferStart = -1;
    private int bufferLength;
    private long position;

    PdfCursor(PdfSource source, long position) {
        this.source = source;
        this.length = source.length();
        seek(position);
    }

    long length() {
        return length;
    }

    long position() {
        return position;
    }

    void seek(long newPosition) {
        if (newPosition < 0 || newPosition > length) {
            throw new MalformedPdfException("Offset " + newPosition + " is outside the file (length " + length + ")");
        }
        position = newPosition;
    }

    boolean atEnd() {
        return position >= length;
    }

    /** The byte at the current position without consuming it, or -1 at the end. */
    int peek() {
        return peekAt(0);
    }

    /** The byte {@code ahead} positions after the current one, or -1 when past the end. */
    int peekAt(long ahead) {
        long target = position + ahead;
        if (target < 0 || target >= length) {
            return -1;
        }
        ensureBuffered(target);
        return buffer[(int) (target - bufferStart)] & 0xFF;
    }

    /** Consumes one byte; -1 at the end. */
    int read() {
        int value = peek();
        if (value >= 0) {
            position++;
        }
        return value;
    }

    void skip(long count) {
        seek(PdfSources.add(position, count));
    }

    /** Reads exactly {@code len} bytes (bypassing the buffer for large ranges). */
    byte[] readBytes(int len) {
        PdfSources.checkRange(position, len, length);
        byte[] out = new byte[len];
        source.read(position, out, 0, len);
        position += len;
        return out;
    }

    private void ensureBuffered(long target) {
        if (bufferStart >= 0 && target >= bufferStart && target < bufferStart + bufferLength) {
            return;
        }
        long start = target;
        int len = (int) Math.min(BUFFER_SIZE, length - start);
        source.read(start, buffer, 0, len);
        bufferStart = start;
        bufferLength = len;
    }

    static boolean isWhitespace(int c) {
        return c == 0 || c == 9 || c == 10 || c == 12 || c == 13 || c == 32;
    }

    static boolean isDelimiter(int c) {
        return c == '(' || c == ')' || c == '<' || c == '>' || c == '[' || c == ']' || c == '{' || c == '}'
                || c == '/' || c == '%';
    }

    static boolean isRegular(int c) {
        return c >= 0 && !isWhitespace(c) && !isDelimiter(c);
    }

    /** Skips whitespace and comments. */
    void skipWhitespace() {
        while (true) {
            int c = peek();
            if (c < 0) {
                return;
            }
            if (isWhitespace(c)) {
                position++;
            } else if (c == '%') {
                while (c >= 0 && c != 10 && c != 13) {
                    position++;
                    c = peek();
                }
            } else {
                return;
            }
        }
    }
}
