package vn.fisca.pdf.reader;

/** A view of a source that starts at the {@code %PDF-} header, so every file offset in the PDF is zero-based. */
final class OffsetPdfSource implements PdfSource {

    private final PdfSource delegate;
    private final long base;

    OffsetPdfSource(PdfSource delegate, long base) {
        this.delegate = delegate;
        this.base = base;
    }

    @Override
    public long length() {
        return delegate.length() - base;
    }

    @Override
    public int readByte(long offset) {
        PdfSources.checkRange(offset, 1, length());
        return delegate.readByte(base + offset);
    }

    @Override
    public void read(long offset, byte[] target, int off, int len) {
        PdfSources.checkRange(offset, len, length());
        delegate.read(base + offset, target, off, len);
    }

    @Override
    public void close() {
        delegate.close();
    }
}
