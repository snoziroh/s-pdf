package vn.fisca.pdfmaker.model.style;

import java.util.Objects;

/**
 * Background fill of a box.
 *
 * @param fillColor background fill colour
 */
public record BackgroundStyle(Color fillColor) {

    public BackgroundStyle {
        Objects.requireNonNull(fillColor, "fillColor must not be null");
    }

    /**
     * Creates a transparent background.
     *
     * @return transparent background
     */
    public static BackgroundStyle none() {
        return new BackgroundStyle(Color.TRANSPARENT);
    }
}