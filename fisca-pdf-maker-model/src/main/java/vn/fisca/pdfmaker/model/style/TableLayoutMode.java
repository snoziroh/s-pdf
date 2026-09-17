package vn.fisca.pdfmaker.model.style;

/**
 * Strategy used when calculating table column geometry.
 */
public enum TableLayoutMode {

    /**
     * Column sizing may depend on table content.
     */
    AUTO,

    /**
     * Column sizing should primarily follow resolved table and column
     * geometry rather than content expansion.
     */
    FIXED
}