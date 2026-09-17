package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable rectangle in the logical top-left coordinate system.
 *
 * @param x left coordinate
 * @param y top coordinate
 * @param width rectangle width
 * @param height rectangle height
 */
public record LayoutRectangle(
        LayoutUnit x,
        LayoutUnit y,
        LayoutUnit width,
        LayoutUnit height
) {

    /**
     * Creates a layout rectangle.
     */
    public LayoutRectangle {
        Objects.requireNonNull(x, "x must not be null");
        Objects.requireNonNull(y, "y must not be null");
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(height, "height must not be null");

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
     * Creates a rectangle from an origin and size.
     *
     * @param origin rectangle origin
     * @param size rectangle size
     * @return rectangle
     */
    public static LayoutRectangle of(
            LayoutPoint origin,
            LayoutSize size
    ) {
        Objects.requireNonNull(origin, "origin must not be null");
        Objects.requireNonNull(size, "size must not be null");

        return new LayoutRectangle(
                origin.x(),
                origin.y(),
                size.width(),
                size.height()
        );
    }

    /**
     * Returns the origin of this rectangle.
     *
     * @return origin
     */
    public LayoutPoint origin() {
        return new LayoutPoint(x, y);
    }

    /**
     * Returns the size of this rectangle.
     *
     * @return size
     */
    public LayoutSize size() {
        return new LayoutSize(width, height);
    }

    /**
     * Returns the right edge.
     *
     * @return x plus width
     */
    public LayoutUnit right() {
        return x.plus(width);
    }

    /**
     * Returns the bottom edge.
     *
     * @return y plus height
     */
    public LayoutUnit bottom() {
        return y.plus(height);
    }

    /**
     * Determines whether this rectangle has zero width or height.
     *
     * @return {@code true} when empty
     */
    public boolean isEmpty() {
        return width.isZero() || height.isZero();
    }
}