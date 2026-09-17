package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.layout.core.LayoutFragment;

import java.util.Objects;
import java.util.Optional;

/**
 * Result of placing as much of one block as fits in an area.
 *
 * @param fragment content placed in the current area
 * @param continuation remaining block state, if any
 */
public record BlockLayoutResult(
        LayoutFragment fragment,
        Optional<BlockContinuation> continuation
) {

    public BlockLayoutResult {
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
     * Returns whether the block was completely placed.
     *
     * @return {@code true} when no continuation remains
     */
    public boolean complete() {
        return continuation.isEmpty();
    }
}