package vn.fisca.pdfmaker.layout.core;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Rectangular area available to a layout operation.
 *
 * <p>Coordinates use the project-wide logical coordinate system:
 * top-left origin, positive x to the right and positive y downward.</p>
 *
 * @param x left coordinate
 * @param y top coordinate
 * @param width available width
 * @param height available height
 */
public record LayoutArea(
        LayoutUnit x,
        LayoutUnit y,
        LayoutUnit width,
        LayoutUnit height
) {

    public LayoutArea {
        Objects.requireNonNull(
                x,
                "x must not be null"
        );

        Objects.requireNonNull(
                y,
                "y must not be null"
        );

        Objects.requireNonNull(
                width,
                "width must not be null"
        );

        Objects.requireNonNull(
                height,
                "height must not be null"
        );

        if (width.isNegative()) {
            throw new IllegalArgumentException(
                    "width must not be negative"
            );
        }

        if (height.isNegative()) {
            throw new IllegalArgumentException(
                    "height must not be negative"
            );
        }
    }

    /**
     * Determines whether no two-dimensional content can be placed.
     *
     * @return {@code true} when width or height is zero
     */
    public boolean isEmpty() {
        return width.isZero()
                || height.isZero();
    }

    /**
     * Returns the coordinate immediately after the right edge.
     *
     * @return right edge coordinate
     */
    public LayoutUnit right() {
        return x.plus(width);
    }

    /**
     * Returns the coordinate immediately after the bottom edge.
     *
     * @return bottom edge coordinate
     */
    public LayoutUnit bottom() {
        return y.plus(height);
    }
}