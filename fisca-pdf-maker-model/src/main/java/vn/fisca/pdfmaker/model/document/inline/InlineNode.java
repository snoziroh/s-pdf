package vn.fisca.pdfmaker.model.document.inline;

/**
 * Root type for inline logical document content.
 */
public sealed interface InlineNode
        permits TextNode,
        ImageInlineNode,
        LineBreakNode,
        FieldNode {
}