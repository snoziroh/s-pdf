package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;

/**
 * Breaks and incrementally places shaped inline content.
 */
public interface LineLayoutEngine {

    /**
     * Starts line layout using resolved paragraph style.
     *
     * @param inlineContent shaped inline content
     * @param paragraphStyle resolved paragraph style
     * @param area available page area
     * @param context layout services
     * @return placed lines and optional continuation
     * @throws LayoutException when line layout fails
     */
    LineLayoutResult layout(
            InlineLayoutResult inlineContent,
            ParagraphStyle paragraphStyle,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;

    /**
     * Places remaining lines without shaping or breaking again.
     *
     * @param continuation remaining line state
     * @param area available page area
     * @param context layout services
     * @return placed lines and optional continuation
     * @throws LayoutException when continued placement fails
     */
    LineLayoutResult continueLayout(
            LineLayoutContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;
}