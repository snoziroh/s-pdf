package vn.fisca.pdfmaker.model.document.inline;

import java.util.Objects;

/**
 * Logical Unicode text content.
 *
 * <p>Whitespace-only text is valid because whitespace may participate in
 * text shaping and line breaking. Completely empty text nodes are rejected.</p>
 *
 * @param text Unicode text
 */
public record TextNode(
        String text
) implements InlineNode {

    /**
     * Creates a text node.
     */
    public TextNode {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        if (text.isEmpty()) {
            throw new IllegalArgumentException(
                    "text must not be empty"
            );
        }
    }
}