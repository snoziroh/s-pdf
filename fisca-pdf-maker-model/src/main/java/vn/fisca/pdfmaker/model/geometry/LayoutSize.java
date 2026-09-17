package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable width and height in layout units.
 *
 * @param width width
 * @param height height
 */
public record LayoutSize(
        LayoutUnit width,
        LayoutUnit height
) {

    /**
     * Zero-sized geometry.
     */
    public static final LayoutSize ZERO =
            new LayoutSize(LayoutUnit.ZERO, LayoutUnit.ZERO);

    /**
     * Creates a layout size.
     */
    public LayoutSize {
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
     * Determines whether either dimension is zero.
     *
     * @return {@code true} when width or height is zero
     */
    public boolean isEmpty() {
        return width.isZero() || height.isZero();
    }
}