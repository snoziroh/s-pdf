package vn.fisca.pdf.reader;

import java.util.Objects;

/** A {@link PdfSource} over a byte array (not copied; the caller must not modify it while reading). */
public final class ByteArrayPdfSource implements PdfSource {

    private final byte[] data;

    public ByteArrayPdfSource(byte[] data) {
        this.data = Objects.requireNonNull(data, "data");
    }

    @Override
    public long length() {
        return data.length;
    }

    @Override
    public int readByte(long offset) {
        PdfSources.checkRange(offset, 1, data.length);
        return data[(int) offset] & 0xFF;
    }

    @Override
    public void read(long offset, byte[] target, int off, int len) {
        PdfSources.checkRange(offset, len, data.length);
        System.arraycopy(data, (int) offset, target, off, len);
    }

    @Override
    public void close() {
    }
}
