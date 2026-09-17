package vn.fisca.pdfmaker.model.document;

/**
 * Root type for all logical document models understood by Fisca PDF Maker.
 *
 * <p>The logical document model is independent from source-specific parser
 * types such as Apache POI objects, HTML DOM nodes or PDF renderer types.</p>
 */
public sealed interface LogicalDocument
        permits FlowDocument, SheetDocument, CanvasDocument {
}