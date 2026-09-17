package vn.fisca.pdfmaker.model.layout;

import java.util.Objects;

/**
 * Stable identifier of an image resource contained in a paged document.
 *
 * @param value identifier value
 */
public record ImageResourceId(String value) {

    public ImageResourceId {
        Objects.requireNonNull(value, "value must not be null");

        value = value.trim();

        if (value.isEmpty()) {
            throw new IllegalArgumentException(
                    "Image resource identifier must not be blank"
            );
        }
    }
}