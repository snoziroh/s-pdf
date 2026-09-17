package vn.fisca.pdfmaker.model.document;

/**
 * Root logical document type for spreadsheet-oriented documents.
 *
 * <p>The sheet-specific logical structure will be introduced when the
 * spreadsheet milestone is implemented. This type establishes the document
 * category without introducing Apache POI or XLSX-specific types into the
 * logical model.</p>
 */
public record SheetDocument() implements LogicalDocument {
}