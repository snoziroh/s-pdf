package vn.fisca.pdf.backend;

public interface PdfPageHandle {

    /** The page's drawing surface; every call returns the same canvas. Origin is the bottom-left corner, in points. */
    PdfCanvas canvas();
}
