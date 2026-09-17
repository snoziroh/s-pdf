package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.model.style.ParagraphStyle;

import java.util.List;
import java.util.Objects;

/**
 * Immutable state for placing remaining styled lines.
 *
 * @param paragraphStyle resolved paragraph style
 * @param firstLinePending whether the document first line remains
 * @param spaceBeforePending whether paragraph space-before remains
 * @param remainingLines lines not yet placed
 */
public record LineLayoutContinuation(
        ParagraphStyle paragraphStyle,
        boolean firstLinePending,
        boolean spaceBeforePending,
        List<ShapedLine> remainingLines
) {

    public LineLayoutContinuation {
        Objects.requireNonNull(
                paragraphStyle,
                "paragraphStyle must not be null"
        );

        Objects.requireNonNull(
                remainingLines,
                "remainingLines must not be null"
        );

        if (remainingLines.isEmpty()) {
            throw new IllegalArgumentException(
                    "remainingLines must not be empty"
            );
        }

        if (remainingLines.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "remainingLines must not contain null values"
            );
        }

        remainingLines =
                List.copyOf(remainingLines);
    }
}