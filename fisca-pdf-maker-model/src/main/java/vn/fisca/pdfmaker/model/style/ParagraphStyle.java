package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Computed paragraph-level properties.
 *
 * @param alignment horizontal text alignment
 * @param spaceBefore flow spacing before the paragraph
 * @param spaceAfter flow spacing after the paragraph
 * @param leftIndent indentation from the logical left side
 * @param rightIndent indentation from the logical right side
 * @param firstLineIndent first-line indentation
 * @param lineSpacing line spacing policy
 * @param keepTogether whether paragraph lines should be kept on one page
 *                     when possible
 * @param keepWithNext whether this paragraph should remain with the next
 *                     block when possible
 */
public record ParagraphStyle(
        TextAlignment alignment,
        LayoutUnit spaceBefore,
        LayoutUnit spaceAfter,
        LayoutUnit leftIndent,
        LayoutUnit rightIndent,
        LayoutUnit firstLineIndent,
        LineSpacing lineSpacing,
        boolean keepTogether,
        boolean keepWithNext
) {

    public ParagraphStyle {
        Objects.requireNonNull(alignment, "alignment must not be null");
        Objects.requireNonNull(spaceBefore, "spaceBefore must not be null");
        Objects.requireNonNull(spaceAfter, "spaceAfter must not be null");
        Objects.requireNonNull(leftIndent, "leftIndent must not be null");
        Objects.requireNonNull(rightIndent, "rightIndent must not be null");
        Objects.requireNonNull(
                firstLineIndent,
                "firstLineIndent must not be null"
        );
        Objects.requireNonNull(lineSpacing, "lineSpacing must not be null");
    }
}