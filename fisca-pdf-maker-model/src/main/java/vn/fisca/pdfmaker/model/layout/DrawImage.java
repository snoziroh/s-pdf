package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Draws an image into an exact rectangular area.
 *
 * @param imageResourceId image resource identifier
 * @param x left coordinate
 * @param y top coordinate
 * @param width rendered width
 * @param height rendered height
 */
public record DrawImage(
        ImageResourceId imageResourceId,
        LayoutUnit x,
        LayoutUnit y,
        LayoutUnit width,
        LayoutUnit height
) implements DrawingCommand {

    public DrawImage {
        Objects.requireNonNull(
                imageResourceId,
                "imageResourceId must not be null"
        );
        Objects.requireNonNull(x, "x must not be null");
        Objects.requireNonNull(y, "y must not be null");
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(height, "height must not be null");

        if (!width.isPositive()) {
            throw new IllegalArgumentException(
                    "Image width must be greater than zero"
            );
        }

        if (!height.isPositive()) {
            throw new IllegalArgumentException(
                    "Image height must be greater than zero"
            );
        }
    }
}