package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.Color;

import java.util.Objects;

/**
 * Fixed-layout stroke properties.
 *
 * @param width stroke width
 * @param color stroke colour
 */
public record StrokeStyle(
        LayoutUnit width,
        Color color
) {

    public StrokeStyle {
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(color, "color must not be null");

        if (!width.isPositive()) {
            throw new IllegalArgumentException(
                    "Stroke width must be greater than zero"
            );
        }
    }
}