package vn.fisca.pdf.backend;

/**
 * Entry point of a PDF implementation. Renderers draw through this abstraction only; the PDFBox and Fisca
 * implementations are interchangeable behind it.
 */
public interface PdfBackend {

    PdfDocumentHandle createDocument();
}
