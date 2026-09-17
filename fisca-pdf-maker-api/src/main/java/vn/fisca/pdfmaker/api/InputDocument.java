package vn.fisca.pdfmaker.api;

import java.util.Arrays;
import java.util.Optional;

/**
 * Immutable in-memory representation of an input document.
 *
 * <p>The document content is defensively copied on construction and when
 * accessed so that callers cannot mutate the document after it has been
 * supplied to the rendering pipeline.</p>
 *
 * <p>The file name and media type are optional hints. They must never be used
 * as the sole source of truth for document format detection.</p>
 */
public final class InputDocument {

    private final byte[] content;
    private final String fileName;
    private final String mediaType;

    /**
     * Creates an input document.
     *
     * @param content document bytes; must not be null or empty
     * @param fileName optional original file name
     * @param mediaType optional media type
     */
    public InputDocument(
            byte[] content,
            String fileName,
            String mediaType
    ) {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }

        if (content.length == 0) {
            throw new IllegalArgumentException("content must not be empty");
        }

        this.content = Arrays.copyOf(content, content.length);
        this.fileName = normalizeOptionalValue(fileName);
        this.mediaType = normalizeOptionalValue(mediaType);
    }

    /**
     * Creates an input document containing only document bytes.
     *
     * @param content document bytes
     * @return immutable input document
     */
    public static InputDocument of(byte[] content) {
        return new InputDocument(content, null, null);
    }

    /**
     * Creates an input document with an original file-name hint.
     *
     * @param content document bytes
     * @param fileName original file name
     * @return immutable input document
     */
    public static InputDocument of(byte[] content, String fileName) {
        return new InputDocument(content, fileName, null);
    }

    /**
     * Returns a defensive copy of the document bytes.
     *
     * @return document bytes
     */
    public byte[] content() {
        return Arrays.copyOf(content, content.length);
    }

    /**
     * Returns the number of bytes in the document.
     *
     * @return document size in bytes
     */
    public int size() {
        return content.length;
    }

    /**
     * Returns the original file name when supplied.
     *
     * @return optional original file name
     */
    public Optional<String> fileName() {
        return Optional.ofNullable(fileName);
    }

    /**
     * Returns the media type when supplied.
     *
     * @return optional media type
     */
    public Optional<String> mediaType() {
        return Optional.ofNullable(mediaType);
    }

    private static String normalizeOptionalValue(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        return normalized.isEmpty() ? null : normalized;
    }
}