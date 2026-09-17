package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.style.Color;

import java.util.Objects;

/**
 * Paint operation applied to a vector shape.
 */
public sealed interface ShapePaint
        permits ShapePaint.Fill,
        ShapePaint.Stroke,
        ShapePaint.FillAndStroke {

    /**
     * Fill-only paint.
     *
     * @param color fill colour
     */
    record Fill(Color color) implements ShapePaint {

        public Fill {
            Objects.requireNonNull(color, "color must not be null");
        }
    }

    /**
     * Stroke-only paint.
     *
     * @param stroke stroke properties
     */
    record Stroke(StrokeStyle stroke) implements ShapePaint {

        public Stroke {
            Objects.requireNonNull(stroke, "stroke must not be null");
        }
    }

    /**
     * Combined fill and stroke paint.
     *
     * @param fillColor fill colour
     * @param stroke stroke properties
     */
    record FillAndStroke(
            Color fillColor,
            StrokeStyle stroke
    ) implements ShapePaint {

        public FillAndStroke {
            Objects.requireNonNull(
                    fillColor,
                    "fillColor must not be null"
            );
            Objects.requireNonNull(
                    stroke,
                    "stroke must not be null"
            );
        }
    }
}