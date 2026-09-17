package vn.fisca.pdfmaker.importer.spi;

import vn.fisca.pdfmaker.api.DocumentFormat;

import java.util.Objects;

/**
 * Immutable input supplied to a {@link DocumentImporter}.
 *
 * <p>The request contains a format that has already been resolved by the
 * format-detection or orchestration layer. Importers therefore do not perform
 * document-format detection themselves.</p>
 *
 * <p>The document bytes are defensively copied on construction and when
 * accessed.</p>
 *
 * @param content raw source-document bytes
 * @param format resolved concrete document format
 * @param sourceName optional source name, usually the original file name;
 *                   may be {@code null}
 */
public record ImportRequest(
        byte[] content,
        DocumentFormat format,
        String sourceName
) {

    /**
     * Creates an immutable importer request.
     */
    public ImportRequest {
        Objects.requireNonNull(
                content,
                "content must not be null"
        );

        Objects.requireNonNull(
                format,
                "format must not be null"
        );

        if (content.length == 0) {
            throw new IllegalArgumentException(
                    "content must not be empty"
            );
        }

        if (format == DocumentFormat.AUTO) {
            throw new IllegalArgumentException(
                    "Importer request format must be resolved; "
                            + "AUTO is not allowed"
            );
        }

        if (format == DocumentFormat.UNKNOWN) {
            throw new IllegalArgumentException(
                    "Importer request format must be known; "
                            + "UNKNOWN is not allowed"
            );
        }

        content = content.clone();
        sourceName = normalizeSourceName(sourceName);
    }

    /**
     * Returns a defensive copy of the source-document bytes.
     *
     * @return copied document bytes
     */
    @Override
    public byte[] content() {
        return content.clone();
    }

    private static String normalizeSourceName(
            String sourceName
    ) {
        if (sourceName == null) {
            return null;
        }

        String normalized = sourceName.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }
}