package vn.fisca.pdfmaker.model.style;

import java.util.Objects;

/**
 * Border styles for the four edges of a rectangular box.
 *
 * @param top top border
 * @param right right border
 * @param bottom bottom border
 * @param left left border
 */
public record BoxBorders(
        BorderStyle top,
        BorderStyle right,
        BorderStyle bottom,
        BorderStyle left
) {

    public BoxBorders {
        Objects.requireNonNull(top, "top must not be null");
        Objects.requireNonNull(right, "right must not be null");
        Objects.requireNonNull(bottom, "bottom must not be null");
        Objects.requireNonNull(left, "left must not be null");
    }

    /**
     * Creates the same border for every edge.
     *
     * @param border border to use on all sides
     * @return uniform borders
     */
    public static BoxBorders uniform(BorderStyle border) {
        Objects.requireNonNull(border, "border must not be null");
        return new BoxBorders(border, border, border, border);
    }

    /**
     * Creates four non-visible borders.
     *
     * @return empty borders
     */
    public static BoxBorders none() {
        BorderStyle none = BorderStyle.none();
        return uniform(none);
    }
}