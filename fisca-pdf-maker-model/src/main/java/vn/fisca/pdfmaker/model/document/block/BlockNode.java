package vn.fisca.pdfmaker.model.document.block;

/**
 * Root type for block-level logical document content.
 */
public sealed interface BlockNode
        permits ParagraphNode,
        TableNode,
        ImageBlockNode,
        ListNode,
        PageBreakNode {
}