package vn.fisca.pdf.backend;

public enum PdfBackendType {
    /** Apache PDFBox: optional, available only when fisca-pdf-backend-pdfbox is on the runtime classpath. */
    PDFBOX,
    /** Fisca's own writer. */
    FISCA
}
