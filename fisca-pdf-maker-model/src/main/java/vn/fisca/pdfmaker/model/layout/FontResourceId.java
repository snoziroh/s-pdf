package vn.fisca.pdfmaker.model.layout;

import java.util.Objects;

/**
 * Stable identifier of a font resource contained in a paged document.
 *
 * @param value identifier value
 */
public record FontResourceId(String value) {

    public FontResourceId {
        Objects.requireNonNull(value, "value must not be null");

        value = value.trim();

        if (value.isEmpty()) {
            throw new IllegalArgumentException(
                    "Font resource identifier must not be blank"
            );
        }
    }
}