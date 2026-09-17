package vn.fisca.pdfmaker.layout.core;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.model.document.LogicalDocument;

/**
 * Converts a logical document into fixed paged layout.
 *
 * @param <D> logical document type handled by this engine
 */
public interface LayoutEngine<D extends LogicalDocument> {

    /**
     * Lays out a logical document.
     *
     * @param document logical source document
     * @param context layout services and processing context
     * @return completed layout result
     * @throws LayoutException when layout cannot be completed
     */
    LayoutResult layout(
            D document,
            LayoutContext context
    ) throws LayoutException;
}