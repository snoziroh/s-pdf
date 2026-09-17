package vn.fisca.pdfmaker.text;

import java.util.Objects;

/**
 * One Unicode line-break opportunity.
 *
 * @param sourceOffset UTF-16 offset immediately after the break
 * @param kind break classification
 */
public record LineBreakOpportunity(
        int sourceOffset,
        LineBreakKind kind
) {

    public LineBreakOpportunity {
        if (sourceOffset <= 0) {
            throw new IllegalArgumentException(
                    "sourceOffset must be greater than zero"
            );
        }

        Objects.requireNonNull(
                kind,
                "kind must not be null"
        );
    }
}