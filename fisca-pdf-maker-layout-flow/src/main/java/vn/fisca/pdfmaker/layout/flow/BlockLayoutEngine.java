package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.block.BlockNode;

/**
 * Dispatches initial and continued block layout operations.
 */
public interface BlockLayoutEngine {

    /**
     * Starts layout of one logical block.
     *
     * @param block logical block
     * @param area available page area
     * @param context layout services
     * @return placed fragment and optional continuation
     * @throws LayoutException when block layout fails
     */
    BlockLayoutResult layout(
            BlockNode block,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;

    /**
     * Continues a partially placed block.
     *
     * @param continuation continuation returned by an earlier call
     * @param area available page area
     * @param context layout services
     * @return next fragment and optional continuation
     * @throws LayoutException when continued layout fails
     */
    BlockLayoutResult continueLayout(
            BlockContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException;
}