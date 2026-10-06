package vn.fisca.pdf.backend;

public enum PdfBackendType {
    /** Apache PDFBox: the reference implementation and the default during migration. */
    PDFBOX,
    /** Fisca's own writer. */
    FISCA
}
