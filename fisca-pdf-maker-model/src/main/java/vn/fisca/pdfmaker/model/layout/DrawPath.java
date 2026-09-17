package vn.fisca.pdfmaker.model.layout;

import java.util.List;
import java.util.Objects;

/**
 * Draws an arbitrary vector path.
 *
 * @param segments ordered path segments
 * @param paint fill/stroke operation
 * @param fillRule rule used when determining the interior of a filled path
 */
public record DrawPath(
        List<PathSegment> segments,
        ShapePaint paint,
        FillRule fillRule
) implements DrawingCommand {

    /**
     * Path fill rule.
     */
    public enum FillRule {

        /**
         * Non-zero winding-number rule.
         */
        NON_ZERO,

        /**
         * Even-odd rule.
         */
        EVEN_ODD
    }

    public DrawPath {
        Objects.requireNonNull(segments, "segments must not be null");
        Objects.requireNonNull(paint, "paint must not be null");
        Objects.requireNonNull(fillRule, "fillRule must not be null");

        if (segments.isEmpty()) {
            throw new IllegalArgumentException(
                    "Path segments must not be empty"
            );
        }

        segments = List.copyOf(segments);

        if (!(segments.getFirst() instanceof PathSegment.MoveTo)) {
            throw new IllegalArgumentException(
                    "The first path segment must be MoveTo"
            );
        }
    }
}