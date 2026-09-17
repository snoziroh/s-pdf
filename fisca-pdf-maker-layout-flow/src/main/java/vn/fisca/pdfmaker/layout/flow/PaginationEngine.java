package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.layout.core.LayoutResult;
import vn.fisca.pdfmaker.model.document.FlowDocument;

/**
 * Splits a flowing document across physical pages.
 *
 * <p>Pagination is responsible for page-boundary decisions. It must not
 * render PDF output.</p>
 */
public interface PaginationEngine {

    /**
     * Paginates a flow document.
     *
     * @param document flow document
     * @param context layout services
     * @return fixed paged layout
     * @throws LayoutException when pagination cannot be completed
     */
    LayoutResult paginate(
            FlowDocument document,
            LayoutContext context
    ) throws LayoutException;
}