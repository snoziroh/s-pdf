package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Draws an axis-aligned rectangle.
 *
 * @param x left coordinate
 * @param y top coordinate
 * @param width rectangle width
 * @param height rectangle height
 * @param paint fill/stroke operation
 */
public record DrawRectangle(
        LayoutUnit x,
        LayoutUnit y,
        LayoutUnit width,
        LayoutUnit height,
        ShapePaint paint
) implements DrawingCommand {

    public DrawRectangle {
        Objects.requireNonNull(x, "x must not be null");
        Objects.requireNonNull(y, "y must not be null");
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(height, "height must not be null");
        Objects.requireNonNull(paint, "paint must not be null");

        if (!width.isPositive()) {
            throw new IllegalArgumentException(
                    "Rectangle width must be greater than zero"
            );
        }

        if (!height.isPositive()) {
            throw new IllegalArgumentException(
                    "Rectangle height must be greater than zero"
            );
        }
    }
}