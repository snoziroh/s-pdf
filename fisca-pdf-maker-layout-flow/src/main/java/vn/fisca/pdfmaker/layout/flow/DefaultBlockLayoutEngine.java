package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;

import java.util.Objects;

/**
 * Dispatches the currently supported paragraph block layout.
 */
public final class DefaultBlockLayoutEngine
        implements BlockLayoutEngine {

    private final ParagraphLayoutEngine paragraphLayoutEngine;

    /**
     * Creates a block layout engine.
     *
     * @param paragraphLayoutEngine paragraph layout engine
     */
    public DefaultBlockLayoutEngine(
            ParagraphLayoutEngine paragraphLayoutEngine
    ) {
        this.paragraphLayoutEngine =
                Objects.requireNonNull(
                        paragraphLayoutEngine,
                        "paragraphLayoutEngine must not be null"
                );
    }

    @Override
    public BlockLayoutResult layout(
            BlockNode block,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                block,
                "block must not be null"
        );

        if (block instanceof ParagraphNode paragraph) {
            return paragraphLayoutEngine.layout(
                    paragraph,
                    area,
                    context
            );
        }

        throw new LayoutException(
                "Current block layout supports ParagraphNode only: "
                        + block.getClass().getSimpleName()
        );
    }

    @Override
    public BlockLayoutResult continueLayout(
            BlockContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                continuation,
                "continuation must not be null"
        );

        return switch (continuation) {
            case ParagraphBlockContinuation paragraph ->
                    paragraphLayoutEngine.continueLayout(
                            paragraph,
                            area,
                            context
                    );
        };
    }
}