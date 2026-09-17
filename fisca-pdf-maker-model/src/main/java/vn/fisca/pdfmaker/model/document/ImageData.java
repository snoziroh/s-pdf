package vn.fisca.pdfmaker.model.document;

import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable embedded image payload used by logical document nodes.
 *
 * <p>This class contains no renderer-specific image object. Source bytes are
 * preserved so that image decoding can be performed by an appropriate later
 * stage without leaking parser or renderer implementation types into the
 * logical model.</p>
 */
public final class ImageData {

    private final byte[] content;
    private final String mediaType;
    private final String altText;

    /**
     * Creates immutable image data.
     *
     * @param content encoded image bytes
     * @param mediaType image media type such as {@code image/png}
     * @param altText optional alternative text
     */
    public ImageData(
            byte[] content,
            String mediaType,
            String altText
    ) {
        if (content == null) {
            throw new IllegalArgumentException(
                    "content must not be null"
            );
        }

        if (content.length == 0) {
            throw new IllegalArgumentException(
                    "content must not be empty"
            );
        }

        if (mediaType == null || mediaType.isBlank()) {
            throw new IllegalArgumentException(
                    "mediaType must not be null or blank"
            );
        }

        String normalizedMediaType = mediaType.trim();

        if (!normalizedMediaType.startsWith("image/")) {
            throw new IllegalArgumentException(
                    "mediaType must be an image media type"
            );
        }

        this.content = Arrays.copyOf(
                content,
                content.length
        );

        this.mediaType = normalizedMediaType;
        this.altText = normalizeOptionalValue(altText);
    }

    /**
     * Returns a defensive copy of the encoded image bytes.
     *
     * @return image bytes
     */
    public byte[] content() {
        return Arrays.copyOf(
                content,
                content.length
        );
    }

    /**
     * Returns the encoded image size in bytes.
     *
     * @return byte count
     */
    public int contentSize() {
        return content.length;
    }

    /**
     * Returns the image media type.
     *
     * @return image media type
     */
    public String mediaType() {
        return mediaType;
    }

    /**
     * Returns alternative text when supplied.
     *
     * @return optional alternative text
     */
    public Optional<String> altText() {
        return Optional.ofNullable(altText);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }

        if (!(other instanceof ImageData that)) {
            return false;
        }

        return Arrays.equals(content, that.content)
                && mediaType.equals(that.mediaType)
                && Objects.equals(altText, that.altText);
    }

    @Override
    public int hashCode() {
        int result = Arrays.hashCode(content);
        result = 31 * result + mediaType.hashCode();
        result = 31 * result + Objects.hashCode(altText);
        return result;
    }

    @Override
    public String toString() {
        return "ImageData[contentSize="
                + content.length
                + ", mediaType="
                + mediaType
                + ", altText="
                + altText
                + "]";
    }

    private static String normalizeOptionalValue(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        return normalized.isEmpty()
                ? null
                : normalized;
    }
}