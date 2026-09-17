package vn.fisca.pdfmaker.model.document;

import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.geometry.PageSpec;

import java.util.List;
import java.util.Objects;

/**
 * Logical section of a flow document.
 *
 * <p>A section defines its physical page specification and an ordered list
 * of block-level nodes. Empty sections are permitted because a valid document
 * may contain a deliberately blank section or page.</p>
 *
 * @param pageSpec page specification for the section
 * @param blocks ordered block content
 */
public record SectionNode(
        PageSpec pageSpec,
        List<BlockNode> blocks
) {

    /**
     * Creates a section node.
     */
    public SectionNode {
        Objects.requireNonNull(
                pageSpec,
                "pageSpec must not be null"
        );

        Objects.requireNonNull(
                blocks,
                "blocks must not be null"
        );

        if (blocks.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "blocks must not contain null values"
            );
        }

        blocks = List.copyOf(blocks);
    }

    /**
     * Creates an empty section using the supplied page specification.
     *
     * @param pageSpec page specification
     * @return empty section
     */
    public static SectionNode empty(PageSpec pageSpec) {
        return new SectionNode(
                pageSpec,
                List.of()
        );
    }
}