package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * One segment of a fixed-layout vector path.
 *
 * <p>Quadratic curves can be converted to cubic curves by the layout or
 * importer layer before reaching this model.</p>
 */
public sealed interface PathSegment
        permits PathSegment.MoveTo,
        PathSegment.LineTo,
        PathSegment.CubicCurveTo,
        PathSegment.ClosePath {

    /**
     * Moves the current path position without drawing.
     *
     * @param x x coordinate
     * @param y y coordinate
     */
    record MoveTo(
            LayoutUnit x,
            LayoutUnit y
    ) implements PathSegment {

        public MoveTo {
            Objects.requireNonNull(x, "x must not be null");
            Objects.requireNonNull(y, "y must not be null");
        }
    }

    /**
     * Adds a straight line segment.
     *
     * @param x destination x coordinate
     * @param y destination y coordinate
     */
    record LineTo(
            LayoutUnit x,
            LayoutUnit y
    ) implements PathSegment {

        public LineTo {
            Objects.requireNonNull(x, "x must not be null");
            Objects.requireNonNull(y, "y must not be null");
        }
    }

    /**
     * Adds a cubic Bezier segment.
     *
     * @param control1X first control point x
     * @param control1Y first control point y
     * @param control2X second control point x
     * @param control2Y second control point y
     * @param endX destination x
     * @param endY destination y
     */
    record CubicCurveTo(
            LayoutUnit control1X,
            LayoutUnit control1Y,
            LayoutUnit control2X,
            LayoutUnit control2Y,
            LayoutUnit endX,
            LayoutUnit endY
    ) implements PathSegment {

        public CubicCurveTo {
            Objects.requireNonNull(
                    control1X,
                    "control1X must not be null"
            );
            Objects.requireNonNull(
                    control1Y,
                    "control1Y must not be null"
            );
            Objects.requireNonNull(
                    control2X,
                    "control2X must not be null"
            );
            Objects.requireNonNull(
                    control2Y,
                    "control2Y must not be null"
            );
            Objects.requireNonNull(endX, "endX must not be null");
            Objects.requireNonNull(endY, "endY must not be null");
        }
    }

    /**
     * Closes the current sub-path.
     */
    record ClosePath() implements PathSegment {
    }
}