package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Style of one border edge.
 *
 * @param width border width
 * @param lineStyle border line style
 * @param color border colour
 */
public record BorderStyle(
        LayoutUnit width,
        BorderLineStyle lineStyle,
        Color color
) {

    public BorderStyle {
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(lineStyle, "lineStyle must not be null");
        Objects.requireNonNull(color, "color must not be null");
    }

    /**
     * Creates a border with no visible line.
     *
     * @return empty border style
     */
    public static BorderStyle none() {
        return new BorderStyle(
                LayoutUnit.ZERO,
                BorderLineStyle.NONE,
                Color.TRANSPARENT
        );
    }
}