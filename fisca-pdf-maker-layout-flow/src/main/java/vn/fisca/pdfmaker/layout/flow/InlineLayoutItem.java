package vn.fisca.pdfmaker.layout.flow;

/**
 * Processed inline content consumed by line breaking.
 */
public sealed interface InlineLayoutItem
        permits InlineTextRun,
        InlineLineBreak {
}