package vn.fisca.pdfmaker.model.document.inline;

import java.util.Objects;

/**
 * Logical dynamic or computed document field.
 *
 * <p>The field code preserves source-level semantic intent while
 * {@code displayText} stores the resolved or cached text available during
 * import. Field evaluation policy can be introduced later without exposing
 * source parser types.</p>
 *
 * @param fieldCode field expression or semantic identifier
 * @param displayText current display value; may be empty
 */
public record FieldNode(
        String fieldCode,
        String displayText
) implements InlineNode {

    /**
     * Creates a field node.
     */
    public FieldNode {
        Objects.requireNonNull(
                fieldCode,
                "fieldCode must not be null"
        );

        Objects.requireNonNull(
                displayText,
                "displayText must not be null"
        );

        if (fieldCode.isBlank()) {
            throw new IllegalArgumentException(
                    "fieldCode must not be blank"
            );
        }

        fieldCode = fieldCode.trim();
    }
}