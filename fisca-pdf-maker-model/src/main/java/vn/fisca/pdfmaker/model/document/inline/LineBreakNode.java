package vn.fisca.pdfmaker.model.document.inline;

/**
 * Explicit line break inside a paragraph.
 */
public record LineBreakNode() implements InlineNode {

    /**
     * Reusable line-break instance.
     */
    public static final LineBreakNode INSTANCE =
            new LineBreakNode();
}