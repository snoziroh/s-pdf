package vn.fisca.pdf.backend;

/** An image registered with one document; see {@link PdfDocumentHandle#createRgbImage}. */
public interface PdfImage {

    int width();

    int height();
}
