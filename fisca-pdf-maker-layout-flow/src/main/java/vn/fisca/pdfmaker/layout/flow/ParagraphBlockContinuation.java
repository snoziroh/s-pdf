package vn.fisca.pdfmaker.layout.flow;

import java.util.Objects;

/**
 * Continuation of a paragraph whose remaining shaped lines must be placed.
 *
 * @param lineContinuation remaining line-layout state
 */
public record ParagraphBlockContinuation(
        LineLayoutContinuation lineContinuation
) implements BlockContinuation {

    public ParagraphBlockContinuation {
        Objects.requireNonNull(
                lineContinuation,
                "lineContinuation must not be null"
        );
    }
}