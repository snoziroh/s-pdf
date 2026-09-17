package vn.fisca.pdfmaker.model.document.block;

import java.util.List;
import java.util.Objects;

/**
 * Logical ordered or unordered list.
 *
 * @param kind list marker kind
 * @param items ordered list items
 */
public record ListNode(
        ListKind kind,
        List<ListItem> items
) implements BlockNode {

    /**
     * Creates a logical list.
     */
    public ListNode {
        Objects.requireNonNull(
                kind,
                "kind must not be null"
        );

        Objects.requireNonNull(
                items,
                "items must not be null"
        );

        if (items.isEmpty()) {
            throw new IllegalArgumentException(
                    "items must not be empty"
            );
        }

        if (items.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "items must not contain null values"
            );
        }

        items = List.copyOf(items);
    }

    /**
     * List marker category.
     */
    public enum ListKind {

        /**
         * Numbered or otherwise sequential list.
         */
        ORDERED,

        /**
         * Bulleted or otherwise unordered list.
         */
        UNORDERED
    }

    /**
     * Logical list item.
     *
     * <p>A list item may contain multiple block nodes.</p>
     *
     * @param blocks item blocks
     */
    public record ListItem(
            List<BlockNode> blocks
    ) {

        /**
         * Creates a list item.
         */
        public ListItem {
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
         * Creates a list item containing one block.
         *
         * @param block block
         * @return list item
         */
        public static ListItem of(BlockNode block) {
            Objects.requireNonNull(
                    block,
                    "block must not be null"
            );

            return new ListItem(List.of(block));
        }
    }
}