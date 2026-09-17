package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;

/**
 * Starts and continues layout of logical paragraphs.
 */
public interface ParagraphLayoutEngine {

    /**
     * Starts paragraph layout.
     *
     * @param paragraph logical paragraph
     * @param area available page area
     * @param context layout services
     * @return placed fragment and optional continuation
     * @throws LayoutException when paragraph layout fails
     */
    BlockLayoutResult layout(
            ParagraphNode paragraph,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;

    /**
     * Continues paragraph layout without shaping text again.
     *
     * @param continuation paragraph continuation
     * @param area available page area
     * @param context layout services
     * @return next fragment and optional continuation
     * @throws LayoutException when paragraph continuation fails
     */
    BlockLayoutResult continueLayout(
            ParagraphBlockContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;
}