package vn.fisca.pdfmaker.layout.core;

import vn.fisca.pdfmaker.model.layout.PagedDocument;

import java.util.Objects;

/**
 * Successful result of document layout.
 *
 * @param pagedDocument fully fixed paged document
 */
public record LayoutResult(
        PagedDocument pagedDocument
) {

    public LayoutResult {
        Objects.requireNonNull(
                pagedDocument,
                "pagedDocument must not be null"
        );
    }
}