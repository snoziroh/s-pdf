package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable point in the logical layout coordinate system.
 *
 * <p>The logical coordinate origin is the top-left. X increases to the right
 * and Y increases downward.</p>
 *
 * @param x horizontal coordinate
 * @param y vertical coordinate
 */
public record LayoutPoint(
        LayoutUnit x,
        LayoutUnit y
) {

    /**
     * Coordinate origin.
     */
    public static final LayoutPoint ORIGIN =
            new LayoutPoint(LayoutUnit.ZERO, LayoutUnit.ZERO);

    /**
     * Creates a layout point.
     */
    public LayoutPoint {
        Objects.requireNonNull(x, "x must not be null");
        Objects.requireNonNull(y, "y must not be null");
    }

    /**
     * Translates this point.
     *
     * @param deltaX horizontal offset
     * @param deltaY vertical offset
     * @return translated point
     */
    public LayoutPoint translate(
            LayoutUnit deltaX,
            LayoutUnit deltaY
    ) {
        Objects.requireNonNull(deltaX, "deltaX must not be null");
        Objects.requireNonNull(deltaY, "deltaY must not be null");

        return new LayoutPoint(
                x.plus(deltaX),
                y.plus(deltaY)
        );
    }
}