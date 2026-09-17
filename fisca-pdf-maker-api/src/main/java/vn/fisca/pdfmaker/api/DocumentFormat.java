package vn.fisca.pdfmaker.api;

/**
 * Document formats understood by the Fisca PDF Maker public API.
 */
public enum DocumentFormat {

    /**
     * Requests automatic format detection.
     */
    AUTO,

    /**
     * Microsoft Word Open XML document.
     */
    DOCX,

    /**
     * Microsoft Excel Open XML workbook.
     */
    XLSX,

    /**
     * Microsoft PowerPoint Open XML presentation.
     */
    PPTX,

    /**
     * Format could not be determined.
     */
    UNKNOWN
}
