package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;

import java.util.Objects;
import java.util.Optional;

/**
 * Composes inline processing and styled incremental line placement.
 */
public final class DefaultParagraphLayoutEngine
        implements ParagraphLayoutEngine {

    private final InlineLayoutEngine inlineLayoutEngine;
    private final LineLayoutEngine lineLayoutEngine;
    private final ParagraphStyle paragraphStyle;

    /**
     * Creates an engine using neutral paragraph defaults.
     *
     * @param inlineLayoutEngine inline processing engine
     * @param lineLayoutEngine line placement engine
     */
    public DefaultParagraphLayoutEngine(
            InlineLayoutEngine inlineLayoutEngine,
            LineLayoutEngine lineLayoutEngine
    ) {
        this(
                inlineLayoutEngine,
                lineLayoutEngine,
                FlowLayoutDefaults.defaultParagraphStyle()
        );
    }

    /**
     * Creates a styled paragraph layout engine.
     *
     * @param inlineLayoutEngine inline processing engine
     * @param lineLayoutEngine line placement engine
     * @param paragraphStyle default resolved paragraph style
     */
    public DefaultParagraphLayoutEngine(
            InlineLayoutEngine inlineLayoutEngine,
            LineLayoutEngine lineLayoutEngine,
            ParagraphStyle paragraphStyle
    ) {
        this.inlineLayoutEngine =
                Objects.requireNonNull(
                        inlineLayoutEngine,
                        "inlineLayoutEngine must not be null"
                );

        this.lineLayoutEngine =
                Objects.requireNonNull(
                        lineLayoutEngine,
                        "lineLayoutEngine must not be null"
                );

        this.paragraphStyle =
                Objects.requireNonNull(
                        paragraphStyle,
                        "paragraphStyle must not be null"
                );
    }

    @Override
    public BlockLayoutResult layout(
            ParagraphNode paragraph,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                paragraph,
                "paragraph must not be null"
        );

        if (paragraphStyle.keepTogether()) {
            throw new LayoutException(
                    "Paragraph keepTogether is not implemented yet"
            );
        }

        if (paragraphStyle.keepWithNext()) {
            throw new LayoutException(
                    "Paragraph keepWithNext is not implemented yet"
            );
        }

        InlineLayoutResult inlineResult =
                inlineLayoutEngine.layout(
                        paragraph.inlines(),
                        context
                );

        return toBlockResult(
                lineLayoutEngine.layout(
                        inlineResult,
                        paragraphStyle,
                        area,
                        context
                )
        );
    }

    @Override
    public BlockLayoutResult continueLayout(
            ParagraphBlockContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                continuation,
                "continuation must not be null"
        );

        return toBlockResult(
                lineLayoutEngine.continueLayout(
                        continuation.lineContinuation(),
                        area,
                        context
                )
        );
    }

    private static BlockLayoutResult toBlockResult(
            LineLayoutResult lineResult
    ) {
        Optional<BlockContinuation> continuation =
                lineResult.continuation()
                        .map(ParagraphBlockContinuation::new)
                        .map(BlockContinuation.class::cast);

        return new BlockLayoutResult(
                lineResult.fragment(),
                continuation
        );
    }
}