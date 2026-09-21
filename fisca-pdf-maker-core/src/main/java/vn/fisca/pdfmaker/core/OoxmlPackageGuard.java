package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.Deflater;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Minimal safety checks run on an OOXML package before Apache POI opens it.
 *
 * <p>Every entry is inflated once while counting real bytes, so the checks do
 * not trust sizes declared in ZIP headers. XML parts must not declare a
 * DOCTYPE, which rules out entity expansion attacks regardless of parser
 * settings.</p>
 */
final class OoxmlPackageGuard {

    /**
     * Built-in limits. Entry count and total size are left open here because
     * {@link Limits#restrictedBy(RenderOptions)} applies the caller's options.
     */
    static final Limits DEFAULT_LIMITS = new Limits(
            Integer.MAX_VALUE,
            100L * 1024 * 1024,
            Long.MAX_VALUE,
            100,
            10L * 1024 * 1024
    );

    /** Bytes of each XML part searched for a DOCTYPE in the prolog. */
    private static final int PROLOG_BYTES = 4_096;

    /**
     * Deepest element nesting accepted in an XML part. Real documents stay
     * far below it — a table nested twelve deep inside a paragraph is about
     * 60 levels — while every walker over the document recurses per level,
     * so a part nested 100,000 deep overflowed the stack with a
     * StackOverflowError instead of failing as an exception.
     */
    static final int MAX_XML_DEPTH = 512;

    /** OLE2 compound file signature. */
    private static final byte[] COMPOUND_FILE = {
            (byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1
    };

    /** Name of the stream an encrypted OOXML file keeps its package in, as stored (UTF-16LE). */
    private static final byte[] ENCRYPTED_PACKAGE = "EncryptedPackage".getBytes(StandardCharsets.UTF_16LE);

    private final Limits limits;

    OoxmlPackageGuard(Limits limits) {
        this.limits = limits;
    }

    /**
     * Whether the bytes are an Office document saved with a password: an OLE2
     * compound file holding an {@code EncryptedPackage} stream instead of a
     * ZIP package.
     */
    static boolean isEncryptedPackage(byte[] content) {
        if (content.length < COMPOUND_FILE.length) {
            return false;
        }

        for (int index = 0; index < COMPOUND_FILE.length; index++) {
            if (content[index] != COMPOUND_FILE[index]) {
                return false;
            }
        }

        outer:
        for (int start = 0; start + ENCRYPTED_PACKAGE.length <= content.length; start++) {
            for (int index = 0; index < ENCRYPTED_PACKAGE.length; index++) {
                if (content[start + index] != ENCRYPTED_PACKAGE[index]) {
                    continue outer;
                }
            }

            return true;
        }

        return false;
    }

    static boolean looksLikeZip(byte[] content) {
        return content.length >= 4
                && content[0] == 0x50
                && content[1] == 0x4B
                && content[2] == 0x03
                && content[3] == 0x04;
    }

    /**
     * Inflates every entry of a ZIP package and enforces the limits.
     *
     * @param content package bytes starting with a ZIP local header
     * @throws DocumentSecurityException when a limit is exceeded
     * @throws ImportException when the ZIP structure is unreadable
     */
    void inspect(byte[] content)
            throws DocumentSecurityException, ImportException {
        int entries = 0;
        long total = 0;
        byte[] buffer = new byte[65_536];
        byte[] prolog = new byte[PROLOG_BYTES];

        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(content)
        )) {
            ZipEntry entry;

            while ((entry = zip.getNextEntry()) != null) {
                entries++;

                if (entries > limits.maxEntries()) {
                    throw new RenderLimitExceededException(
                            RenderLimitExceededException.Limit.PACKAGE_ENTRIES,
                            "Package has more than "
                                    + limits.maxEntries() + " entries"
                    );
                }

                RenderBudget.checkpoint();

                String name = entry.getName();
                boolean xml = isXmlPart(name);
                long entryBytes = 0;
                int prologLength = 0;
                int read;
                NestingDepth depth = xml ? new NestingDepth() : null;

                while ((read = zip.read(buffer)) != -1) {
                    if (depth != null && depth.exceeded(buffer, read, MAX_XML_DEPTH)) {
                        throw new DocumentSecurityException(
                                "XML part '" + name + "' has elements nested more than "
                                        + MAX_XML_DEPTH + " levels deep"
                        );
                    }

                    if (xml && prologLength < PROLOG_BYTES) {
                        int copied = Math.min(
                                read,
                                PROLOG_BYTES - prologLength
                        );
                        System.arraycopy(
                                buffer, 0, prolog, prologLength, copied
                        );
                        prologLength += copied;
                    }

                    entryBytes += read;
                    total += read;

                    // Total first: the entry limit never exceeds it, so a caller's size limit is reported as such.
                    if (total > limits.maxTotalBytes()) {
                        throw new RenderLimitExceededException(
                                RenderLimitExceededException.Limit.UNCOMPRESSED_BYTES,
                                "Package expands beyond "
                                        + limits.maxTotalBytes() + " bytes"
                        );
                    }

                    if (entryBytes > limits.maxEntryBytes()) {
                        throw new DocumentSecurityException(
                                "Package entry '" + name
                                        + "' expands beyond "
                                        + limits.maxEntryBytes() + " bytes"
                        );
                    }

                    if (total > limits.ratioCheckThresholdBytes()
                            && total / content.length
                            > limits.maxExpansionRatio()) {
                        throw new DocumentSecurityException(
                                "Package expands more than "
                                        + limits.maxExpansionRatio()
                                        + " times its compressed size"
                        );
                    }
                }

                if (xml && declaresDoctype(prolog, prologLength)) {
                    throw new DocumentSecurityException(
                            "XML part '" + name
                                    + "' declares a DOCTYPE, which is not "
                                    + "allowed in OOXML packages"
                    );
                }
            }
        } catch (IOException | IllegalArgumentException exception) {
            throw new ImportException(
                    "Input is not a readable ZIP package",
                    exception
            );
        }

        if (entries == 0) {
            throw new ImportException(
                    "Input is not a readable ZIP package: no entries"
            );
        }
    }

    /**
     * Opens a POI document, reporting malformed package content uniformly.
     *
     * <p>POI rejects any entry deflated below
     * {@code ZipSecureFile.getMinInflateRatio()} of its inflated size, which a
     * large single-colour image falls under. {@link #inspect} has already
     * inflated every entry and enforced this library's own entry, total and
     * expansion limits, so POI's heuristic only costs us documents that both
     * Word and LibreOffice convert. Lowering POI's threshold is not an option
     * because it is static and JVM-wide, shared with whatever else the host
     * application reads; instead a package POI blames on the ratio is repacked
     * without compression and opened once more.</p>
     */
    static <T> T open(String format, byte[] content, Opener<T> opener)
            throws ImportException {
        try {
            return opener.open(content);
        } catch (IOException | RuntimeException exception) {
            if (!blamesInflateRatio(exception)) {
                throw importFailure(format, exception);
            }

            try {
                return opener.open(repack(content));
            } catch (IOException | RuntimeException retry) {
                throw importFailure(format, retry);
            }
        }
    }

    private static ImportException importFailure(
            String format,
            Throwable cause
    ) {
        return new ImportException(
                "Input is not a readable " + format + " package: "
                        + cause.getMessage(),
                cause
        );
    }

    /**
     * Reports whether POI stopped because an entry deflated too well. POI
     * signals this with a message rather than a distinct exception type.
     */
    private static boolean blamesInflateRatio(Throwable thrown) {
        for (Throwable cause = thrown;
             cause != null;
             cause = cause.getCause() == cause ? null : cause.getCause()) {
            String message = cause.getMessage();

            if (message != null && message.contains("Zip bomb detected")) {
                return true;
            }
        }

        return false;
    }

    /**
     * Rewrites every entry with {@link Deflater#NO_COMPRESSION}, so no entry
     * is smaller than its contents and POI's ratio check cannot fire.
     */
    private static byte[] repack(byte[] content) throws IOException {
        ByteArrayOutputStream repacked = new ByteArrayOutputStream(
                content.length
        );

        try (ZipInputStream zip = new ZipInputStream(
                new ByteArrayInputStream(content)
        );
             ZipOutputStream output = new ZipOutputStream(repacked)) {
            output.setLevel(Deflater.NO_COMPRESSION);

            ZipEntry entry;
            byte[] buffer = new byte[65_536];

            while ((entry = zip.getNextEntry()) != null) {
                RenderBudget.checkpoint();
                output.putNextEntry(new ZipEntry(entry.getName()));

                int read;

                while ((read = zip.read(buffer)) != -1) {
                    output.write(buffer, 0, read);
                }

                output.closeEntry();
            }
        }

        return repacked.toByteArray();
    }

    private static boolean isXmlPart(String name) {
        String lower = name.toLowerCase(Locale.ROOT);

        return lower.endsWith(".xml") || lower.endsWith(".rels");
    }

    private static boolean declaresDoctype(byte[] prolog, int length) {
        String text;

        if (length >= 2
                && (prolog[0] == (byte) 0xFE || prolog[0] == (byte) 0xFF)) {
            text = new String(
                    prolog,
                    0,
                    length,
                    prolog[0] == (byte) 0xFE
                            ? StandardCharsets.UTF_16BE
                            : StandardCharsets.UTF_16LE
            );
        } else {
            text = new String(prolog, 0, length, StandardCharsets.UTF_8);
        }

        return text.contains("<!DOCTYPE");
    }

    /**
     * Tracks element nesting over the raw bytes of an XML part, chunk by
     * chunk, without parsing: a start tag opens a level unless it closes
     * itself, an end tag closes one. Comments, processing instructions,
     * CDATA and quoted attribute values are skipped so a '&gt;' or '/' inside
     * them does not count.
     */
    static final class NestingDepth {

        private int depth;
        private boolean inTag;
        private boolean endTag;
        private boolean special;
        private byte quote;
        private byte previous;
        private int tagLength;

        boolean exceeded(byte[] buffer, int length, int limit) {
            for (int index = 0; index < length; index++) {
                byte value = buffer[index];

                if (!inTag) {
                    if (value == '<') {
                        inTag = true;
                        endTag = false;
                        special = false;
                        quote = 0;
                        tagLength = 0;
                    }
                } else if (quote != 0) {
                    if (value == quote) {
                        quote = 0;
                    }
                } else if (tagLength == 0 && (value == '/' || value == '?' || value == '!')) {
                    endTag = value == '/';
                    special = value != '/';
                    tagLength++;
                } else if (value == '>' && (!special || previous == '-' || previous == '?' || previous == ']')) {
                    inTag = false;

                    if (endTag) {
                        depth--;
                    } else if (!special && previous != '/' && ++depth > limit) {
                        return true;
                    }
                } else {
                    if (!special && (value == '"' || value == '\'')) {
                        quote = value;
                    }

                    tagLength++;
                }

                previous = value;
            }

            return false;
        }
    }

    @FunctionalInterface
    interface Opener<T> {
        T open(byte[] content) throws IOException;
    }

    /**
     * Expansion limits applied to one package.
     *
     * @param maxEntries maximum number of ZIP entries
     * @param maxEntryBytes maximum inflated size of one entry
     * @param maxTotalBytes maximum inflated size of all entries
     * @param maxExpansionRatio maximum inflated/compressed ratio of the package
     * @param ratioCheckThresholdBytes inflated size below which the ratio is
     *                                 not enforced
     */
    record Limits(
            int maxEntries,
            long maxEntryBytes,
            long maxTotalBytes,
            int maxExpansionRatio,
            long ratioCheckThresholdBytes
    ) {

        /** Narrows entry count and inflated size to the caller's options. */
        Limits restrictedBy(RenderOptions options) {
            return new Limits(
                    Math.min(maxEntries, options.maxPackageEntries()),
                    Math.min(maxEntryBytes, options.maxUncompressedBytes()),
                    Math.min(maxTotalBytes, options.maxUncompressedBytes()),
                    maxExpansionRatio,
                    ratioCheckThresholdBytes
            );
        }
    }
}
