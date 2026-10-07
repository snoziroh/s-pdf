package vn.fisca.pdf.reader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;

/**
 * Entry point for reading PDFs. Reading is random-access: a {@link Path} is opened with a file channel and only the
 * ranges the parser needs are read; an {@link InputStream} is first spooled (memory up to 8 MiB, then a temp file
 * that is deleted when the document is closed) because PDF cannot be parsed forward-only.
 *
 * <p>Input is treated as untrusted: every size is checked against {@link PdfReadLimits}, and every failure caused by
 * the file is a {@link PdfReadException} (never an IndexOutOfBounds, NumberFormat or StackOverflow).
 *
 * <p>Header policy: {@code %PDF-} is searched in the first {@link PdfReadLimits#maxHeaderSearch()} bytes (default
 * 1024); bytes before it are ignored and every file offset is relative to the header, as the specification says.
 * Versions 1.0-1.9 and 2.0 are accepted.
 */
public final class PdfReader {

    private static final int SPOOL_MEMORY_LIMIT = 8 << 20;
    private static final byte[] MAGIC = {'%', 'P', 'D', 'F', '-'};

    private PdfReader() {
    }

    public static PdfReadDocument open(Path path) {
        return open(path, PdfReadLimits.defaults());
    }

    public static PdfReadDocument open(Path path, PdfReadLimits limits) {
        Objects.requireNonNull(path, "path");
        return open(new PathPdfSource(path), limits);
    }

    public static PdfReadDocument open(byte[] bytes) {
        return open(bytes, PdfReadLimits.defaults());
    }

    public static PdfReadDocument open(byte[] bytes, PdfReadLimits limits) {
        Objects.requireNonNull(bytes, "bytes");
        return open(new ByteArrayPdfSource(bytes), limits);
    }

    public static PdfReadDocument open(InputStream in) {
        return open(in, PdfReadLimits.defaults());
    }

    /** Spools {@code in} (without closing it) and opens the result; the stream is read to its end. */
    public static PdfReadDocument open(InputStream in, PdfReadLimits limits) {
        Objects.requireNonNull(in, "in");
        return open(spool(in, limits), limits);
    }

    /** Opens any {@link PdfSource}; the returned document owns it and closes it with itself (or on failure). */
    public static PdfReadDocument open(PdfSource source, PdfReadLimits limits) {
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(limits, "limits");
        boolean opened = false;
        try {
            PdfReadDocument document = build(source, limits);
            opened = true;
            return document;
        } finally {
            if (!opened) {
                source.close();
            }
        }
    }

    private static PdfReadDocument build(PdfSource raw, PdfReadLimits limits) {
        if (raw.length() > limits.maxFileBytes()) {
            throw new PdfReadLimitExceededException("PDF of " + raw.length() + " bytes exceeds the limit of " + limits.maxFileBytes());
        }
        long headerOffset = findHeader(raw, limits);
        PdfVersion version = parseVersion(raw, headerOffset);
        PdfSource source = headerOffset == 0 ? raw : new OffsetPdfSource(raw, headerOffset);
        PdfXrefLoader.Loaded loaded = new PdfXrefLoader(source, limits).load();
        PdfObjectResolver resolver = new PdfObjectResolver(source, loaded.table(), limits);
        return new PdfReadDocument(source, version, limits, loaded, resolver);
    }

    private static long findHeader(PdfSource source, PdfReadLimits limits) {
        int window = (int) Math.min(source.length(), (long) limits.maxHeaderSearch() + MAGIC.length + 3);
        if (window < MAGIC.length + 3) {
            throw new MalformedPdfException("Not a PDF: file is too short for a header");
        }
        byte[] head = new byte[window];
        source.read(0, head, 0, window);
        for (int i = 0; i + MAGIC.length <= window && i < limits.maxHeaderSearch(); i++) {
            boolean match = true;
            for (int j = 0; j < MAGIC.length && match; j++) {
                match = head[i + j] == MAGIC[j];
            }
            if (match) {
                return i;
            }
        }
        throw new MalformedPdfException("Not a PDF: no %PDF- header in the first " + limits.maxHeaderSearch() + " bytes");
    }

    private static PdfVersion parseVersion(PdfSource source, long headerOffset) {
        int available = (int) Math.min(3, source.length() - headerOffset - MAGIC.length);
        if (available < 3) {
            throw new MalformedPdfException("Malformed PDF header: version is truncated");
        }
        int major = source.readByte(headerOffset + MAGIC.length);
        int dot = source.readByte(headerOffset + MAGIC.length + 1);
        int minor = source.readByte(headerOffset + MAGIC.length + 2);
        if (major < '0' || major > '9' || dot != '.' || minor < '0' || minor > '9') {
            throw new MalformedPdfException("Malformed PDF header: expected %PDF-M.m");
        }
        PdfVersion version = new PdfVersion(major - '0', minor - '0');
        boolean supported = version.major() == 1 || (version.major() == 2 && version.minor() == 0);
        if (!supported) {
            throw new UnsupportedPdfFeatureException("PDF version " + version + " is not supported (1.0-1.9 and 2.0 are)");
        }
        return version;
    }

    private static PdfSource spool(InputStream in, PdfReadLimits limits) {
        ByteArrayOutputStream memory = new ByteArrayOutputStream();
        Path temp = null;
        OutputStream file = null;
        long total = 0;
        boolean ok = false;
        try {
            byte[] buffer = new byte[64 * 1024];
            int n;
            while ((n = in.read(buffer)) >= 0) {
                total += n;
                if (total > limits.maxFileBytes()) {
                    throw new PdfReadLimitExceededException("PDF input exceeds the limit of " + limits.maxFileBytes() + " bytes");
                }
                if (file == null && total > SPOOL_MEMORY_LIMIT) {
                    temp = Files.createTempFile("fisca-pdf-", ".tmp");
                    file = Files.newOutputStream(temp);
                    memory.writeTo(file);
                    memory = null;
                }
                if (file != null) {
                    file.write(buffer, 0, n);
                } else {
                    memory.write(buffer, 0, n);
                }
            }
            if (file == null) {
                ok = true;
                return new ByteArrayPdfSource(memory.toByteArray());
            }
            file.close();
            file = null;
            PdfSource source = new PathPdfSource(temp, true);
            ok = true;
            return source;
        } catch (IOException e) {
            throw new PdfSourceException("Cannot read the PDF input: " + e.getMessage(), e);
        } finally {
            if (file != null) {
                try {
                    file.close();
                } catch (IOException ignored) {
                    // already failing or about to delete
                }
            }
            if (!ok && temp != null) {
                try {
                    Files.deleteIfExists(temp);
                } catch (IOException ignored) {
                    // best effort
                }
            }
        }
    }
}
