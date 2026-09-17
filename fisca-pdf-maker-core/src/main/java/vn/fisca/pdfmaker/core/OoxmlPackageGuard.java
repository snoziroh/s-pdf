package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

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

    private final Limits limits;

    OoxmlPackageGuard(Limits limits) {
        this.limits = limits;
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

                while ((read = zip.read(buffer)) != -1) {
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
     */
    static <T> T open(String format, Opener<T> opener)
            throws ImportException {
        try {
            return opener.open();
        } catch (IOException | RuntimeException exception) {
            throw new ImportException(
                    "Input is not a readable " + format + " package: "
                            + exception.getMessage(),
                    exception
            );
        }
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

    @FunctionalInterface
    interface Opener<T> {
        T open() throws IOException;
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
