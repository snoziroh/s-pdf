package vn.fisca.pdfmaker.api;

import vn.fisca.pdfmaker.api.exception.FiscaPdfMakerException;

/**
 * Primary public entry point for rendering documents.
 *
 * <p>An implementation receives a {@link RenderRequest}, processes the input
 * through the document rendering pipeline and returns a {@link RenderResult}.
 * Implementations must not expose renderer-specific types such as Apache POI,
 * PDFBox, jsoup or Spring classes through this interface.</p>
 */
@FunctionalInterface
public interface DocumentRenderer {

    /**
     * Renders a document according to the supplied request.
     *
     * @param request render request
     * @return completed render result
     * @throws FiscaPdfMakerException when document processing fails
     */
    RenderResult render(RenderRequest request) throws FiscaPdfMakerException;
}