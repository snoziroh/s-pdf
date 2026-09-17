package vn.fisca.pdfmaker.model.document.block;

/**
 * Explicit page break in a flow document.
 */
public record PageBreakNode() implements BlockNode {

    /**
     * Reusable page-break instance.
     */
    public static final PageBreakNode INSTANCE =
            new PageBreakNode();
}