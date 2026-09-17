package vn.fisca.pdfmaker.text;

import java.util.List;
import java.util.Objects;

/**
 * Immutable Unicode boundary analysis.
 *
 * @param graphemeBoundaries ordered UTF-16 grapheme boundaries, including
 *                           zero and source length
 * @param lineBreaks ordered line-break opportunities
 */
public record TextBoundaryAnalysis(
        List<Integer> graphemeBoundaries,
        List<LineBreakOpportunity> lineBreaks
) {

    public TextBoundaryAnalysis {
        Objects.requireNonNull(
                graphemeBoundaries,
                "graphemeBoundaries must not be null"
        );

        Objects.requireNonNull(
                lineBreaks,
                "lineBreaks must not be null"
        );

        if (graphemeBoundaries.stream()
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "graphemeBoundaries must not contain null"
            );
        }

        if (lineBreaks.stream()
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "lineBreaks must not contain null"
            );
        }

        graphemeBoundaries =
                List.copyOf(graphemeBoundaries);

        lineBreaks =
                List.copyOf(lineBreaks);
    }
}