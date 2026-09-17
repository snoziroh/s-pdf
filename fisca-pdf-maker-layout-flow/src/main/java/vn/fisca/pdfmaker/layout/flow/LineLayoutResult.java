package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.layout.core.LayoutFragment;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of placing zero or more complete shaped lines.
 *
 * @param fragment lines placed in the current area
 * @param continuation remaining line state, if any
 */
public record LineLayoutResult(
        LayoutFragment fragment,
        Optional<LineLayoutContinuation> continuation
) {

    public LineLayoutResult {
        Objects.requireNonNull(
                fragment,
                "fragment must not be null"
        );

        Objects.requireNonNull(
                continuation,
                "continuation must not be null"
        );
    }

    /**
     * Returns whether every shaped line was placed.
     *
     * @return {@code true} when no continuation remains
     */
    public boolean complete() {
        return continuation.isEmpty();
    }
}