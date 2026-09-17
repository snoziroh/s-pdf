package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.inline.InlineNode;

import java.util.List;

/**
 * Converts logical inline nodes into shaped text runs or other inline
 * layout content.
 */
public interface InlineLayoutEngine {

    /**
     * Processes inline nodes before line construction.
     *
     * @param inlines ordered logical inline nodes
     * @param context layout services
     * @return inline processing result
     * @throws LayoutException when inline processing fails
     */
    InlineLayoutResult layout(
            List<? extends InlineNode> inlines,
            LayoutContext context
    ) throws LayoutException;
}