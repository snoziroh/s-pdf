package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable top, right, bottom and left insets.
 *
 * @param top top inset
 * @param right right inset
 * @param bottom bottom inset
 * @param left left inset
 */
public record LayoutInsets(
        LayoutUnit top,
        LayoutUnit right,
        LayoutUnit bottom,
        LayoutUnit left
) {

    /**
     * Insets with all values set to zero.
     */
    public static final LayoutInsets ZERO =
            new LayoutInsets(
                    LayoutUnit.ZERO,
                    LayoutUnit.ZERO,
                    LayoutUnit.ZERO,
                    LayoutUnit.ZERO
            );

    /**
     * Creates layout insets.
     */
    public LayoutInsets {
        requireNonNegative(top, "top");
        requireNonNegative(right, "right");
        requireNonNegative(bottom, "bottom");
        requireNonNegative(left, "left");
    }

    /**
     * Creates equal insets on all four sides.
     *
     * @param value inset value
     * @return insets
     */
    public static LayoutInsets all(LayoutUnit value) {
        Objects.requireNonNull(value, "value must not be null");

        return new LayoutInsets(
                value,
                value,
                value,
                value
        );
    }

    /**
     * Creates vertical and horizontal insets.
     *
     * @param vertical top and bottom inset
     * @param horizontal left and right inset
     * @return insets
     */
    public static LayoutInsets symmetric(
            LayoutUnit vertical,
            LayoutUnit horizontal
    ) {
        Objects.requireNonNull(
                vertical,
                "vertical must not be null"
        );

        Objects.requireNonNull(
                horizontal,
                "horizontal must not be null"
        );

        return new LayoutInsets(
                vertical,
                horizontal,
                vertical,
                horizontal
        );
    }

    /**
     * Returns the total horizontal inset.
     *
     * @return left plus right
     */
    public LayoutUnit horizontal() {
        return left.plus(right);
    }

    /**
     * Returns the total vertical inset.
     *
     * @return top plus bottom
     */
    public LayoutUnit vertical() {
        return top.plus(bottom);
    }

    private static void requireNonNegative(
            LayoutUnit value,
            String name
    ) {
        Objects.requireNonNull(
                value,
                name + " must not be null"
        );

        if (value.isNegative()) {
            throw new IllegalArgumentException(
                    name + " must not be negative"
            );
        }
    }
}