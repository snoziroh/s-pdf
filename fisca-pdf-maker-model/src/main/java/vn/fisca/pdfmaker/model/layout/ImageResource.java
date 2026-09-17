package vn.fisca.pdfmaker.model.layout;

import java.util.Objects;

/**
 * Immutable encoded image resource used by fixed-layout drawing commands.
 *
 * <p>The media type is a normalized resource attribute such as
 * {@code image/png} or {@code image/jpeg}. It is not tied to HTML, OOXML
 * or any renderer implementation.</p>
 *
 * @param id stable resource identifier
 * @param mediaType image media type
 * @param data encoded image bytes
 */
public record ImageResource(
        ImageResourceId id,
        String mediaType,
        byte[] data
) {

    public ImageResource {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(mediaType, "mediaType must not be null");
        Objects.requireNonNull(data, "data must not be null");

        mediaType = mediaType.trim().toLowerCase();

        if (mediaType.isEmpty()) {
            throw new IllegalArgumentException(
                    "mediaType must not be blank"
            );
        }

        if (!mediaType.startsWith("image/")) {
            throw new IllegalArgumentException(
                    "mediaType must be an image media type: " + mediaType
            );
        }

        if (data.length == 0) {
            throw new IllegalArgumentException(
                    "Image resource data must not be empty"
            );
        }

        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }
}