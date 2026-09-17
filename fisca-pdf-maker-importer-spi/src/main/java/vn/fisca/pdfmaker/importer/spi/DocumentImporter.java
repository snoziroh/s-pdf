package vn.fisca.pdfmaker.importer.spi;

import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.model.document.ResolvedDocument;

import java.util.Set;

/**
 * Service-provider contract for importing source documents into the unified
 * logical document and resolved-style model.
 *
 * <p>Implementations are responsible only for formats explicitly returned
 * by {@link #supportedFormats()}.</p>
 *
 * <p>Implementations may parse source-specific structures internally, but
 * must not expose Apache POI documents, HTML DOM nodes, XML parser objects or
 * renderer-specific PDF objects. The output boundary is always
 * {@link ResolvedDocument}.</p>
 */
public interface DocumentImporter {

    /**
     * Returns all concrete formats supported by this importer.
     *
     * <p>The returned set must not contain
     * {@link DocumentFormat#AUTO} or
     * {@link DocumentFormat#UNKNOWN}.</p>
     *
     * @return supported concrete document formats
     */
    Set<DocumentFormat> supportedFormats();

    /**
     * Imports and resolves a source document.
     *
     * <p>The returned document contains a source-independent logical tree and
     * source-independent computed styles. Layout and rendering stages must
     * never depend on source parser objects.</p>
     *
     * @param request immutable import request
     * @return imported logical document and resolved styles
     * @throws ImportException when parsing or style resolution fails
     */
    ResolvedDocument importDocument(
            ImportRequest request
    ) throws ImportException;
}