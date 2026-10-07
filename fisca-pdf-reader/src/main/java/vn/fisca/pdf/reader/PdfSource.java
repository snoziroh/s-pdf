package vn.fisca.pdf.reader;

/**
 * Read-only random access to the bytes of one PDF. Offsets are zero-based and ranges beyond {@link #length()} are
 * errors, not short reads. Implementations raise {@link PdfSourceException} for I/O failures and
 * {@link MalformedPdfException} for out-of-range requests (which only malformed offsets can cause).
 */
public interface PdfSource extends AutoCloseable {

    long length();

    /** The unsigned byte (0..255) at {@code offset}. */
    int readByte(long offset);

    /** Fills {@code target[off, off+len)} from {@code offset}; the whole range must lie inside the source. */
    void read(long offset, byte[] target, int off, int len);

    @Override
    void close();
}
