package vn.fisca.pdf.reader;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.Objects;

/**
 * A {@link PdfSource} over a file, read with positional {@link FileChannel} reads: nothing is loaded up front, only
 * the ranges the parser asks for. Optionally deletes the file on close (used for spooled input streams).
 */
public final class PathPdfSource implements PdfSource {

    private final FileChannel channel;
    private final Path path;
    private final boolean deleteOnClose;
    private final long length;
    private long bytesRead;
    private boolean closed;

    public PathPdfSource(Path path) {
        this(path, false);
    }

    PathPdfSource(Path path, boolean deleteOnClose) {
        this.path = Objects.requireNonNull(path, "path");
        this.deleteOnClose = deleteOnClose;
        try {
            this.channel = FileChannel.open(path, StandardOpenOption.READ);
            this.length = channel.size();
        } catch (IOException e) {
            throw new PdfSourceException("Cannot open " + path + ": " + e.getMessage(), e);
        }
    }

    @Override
    public long length() {
        return length;
    }

    /** Total bytes requested from the file so far; lets tests prove that opening does not read the whole file. */
    public long bytesRead() {
        return bytesRead;
    }

    @Override
    public int readByte(long offset) {
        byte[] one = new byte[1];
        read(offset, one, 0, 1);
        return one[0] & 0xFF;
    }

    @Override
    public void read(long offset, byte[] target, int off, int len) {
        if (closed) {
            throw new IllegalStateException("The PDF source is closed");
        }
        PdfSources.checkRange(offset, len, length);
        Objects.checkFromIndexSize(off, len, target.length);
        ByteBuffer buffer = ByteBuffer.wrap(target, off, len);
        long position = offset;
        try {
            while (buffer.hasRemaining()) {
                int n = channel.read(buffer, position);
                if (n < 0) {
                    throw new PdfSourceException("Unexpected end of " + path + " at " + position);
                }
                position += n;
            }
        } catch (IOException e) {
            throw new PdfSourceException("Cannot read " + path + ": " + e.getMessage(), e);
        }
        bytesRead += len;
    }

    @Override
    public void close() {
        if (closed) {
            return;
        }
        closed = true;
        try {
            channel.close();
        } catch (IOException ignored) {
            // nothing useful to do
        }
        if (deleteOnClose) {
            try {
                Files.deleteIfExists(path);
            } catch (IOException ignored) {
                // best effort; the file lives in the temp directory
            }
        }
    }
}
