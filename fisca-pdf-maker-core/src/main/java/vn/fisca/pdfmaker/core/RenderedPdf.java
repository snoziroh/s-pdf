package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.RenderWarning;

import java.util.List;

/**
 * Complete PDF bytes produced by one format renderer.
 */
record RenderedPdf(
        byte[] bytes,
        int pageCount,
        List<RenderWarning> warnings
) {
    RenderedPdf {
        warnings = List.copyOf(warnings);
    }
}
