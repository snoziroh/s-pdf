package vn.fisca.pdf.writer;

import java.io.IOException;
import java.io.OutputStream;

/** Forwards to another stream and counts the bytes passed through, so offsets come from what was really written. */
final class CountingOutputStream extends OutputStream {

    private final OutputStream target;
    private long position;

    CountingOutputStream(OutputStream target) {
        this.target = target;
    }

    long position() {
        return position;
    }

    @Override
    public void write(int b) throws IOException {
        target.write(b);
        position++;
    }

    @Override
    public void write(byte[] bytes, int offset, int length) throws IOException {
        target.write(bytes, offset, length);
        position += length;
    }

    @Override
    public void flush() throws IOException {
        target.flush();
    }
}
