package vn.fisca.pdfmaker.model.document.block;

import vn.fisca.pdfmaker.model.document.inline.InlineNode;

import java.util.List;
import java.util.Objects;

/**
 * Logical paragraph containing ordered inline content.
 *
 * <p>An empty paragraph is valid because it can still contribute paragraph
 * spacing or produce an empty line after style resolution.</p>
 *
 * @param inlines ordered inline nodes
 */
public record ParagraphNode(
        List<InlineNode> inlines
) implements BlockNode {

    /**
     * Creates a paragraph.
     */
    public ParagraphNode {
        Objects.requireNonNull(
                inlines,
                "inlines must not be null"
        );

        if (inlines.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "inlines must not contain null values"
            );
        }

        inlines = List.copyOf(inlines);
    }

    /**
     * Creates an empty paragraph.
     *
     * @return empty paragraph
     */
    public static ParagraphNode empty() {
        return new ParagraphNode(List.of());
    }
}