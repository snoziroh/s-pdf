package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Draws a straight line between two fixed coordinates.
 *
 * @param startX start x coordinate
 * @param startY start y coordinate
 * @param endX end x coordinate
 * @param endY end y coordinate
 * @param stroke stroke properties
 */
public record DrawLine(
        LayoutUnit startX,
        LayoutUnit startY,
        LayoutUnit endX,
        LayoutUnit endY,
        StrokeStyle stroke
) implements DrawingCommand {

    public DrawLine {
        Objects.requireNonNull(startX, "startX must not be null");
        Objects.requireNonNull(startY, "startY must not be null");
        Objects.requireNonNull(endX, "endX must not be null");
        Objects.requireNonNull(endY, "endY must not be null");
        Objects.requireNonNull(stroke, "stroke must not be null");
    }
}