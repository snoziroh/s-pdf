package vn.fisca.pdfmaker.model.document.block;

import java.util.List;
import java.util.Objects;

/**
 * Logical table containing ordered rows and cells.
 *
 * <p>Cell merging, calculated column widths and border conflict resolution
 * are intentionally not represented here yet. Those concerns will be added
 * with the unified style and table-layout milestones.</p>
 *
 * @param rows ordered table rows
 */
public record TableNode(
        List<TableRow> rows
) implements BlockNode {

    /**
     * Creates a logical table.
     */
    public TableNode {
        Objects.requireNonNull(
                rows,
                "rows must not be null"
        );

        if (rows.isEmpty()) {
            throw new IllegalArgumentException(
                    "rows must not be empty"
            );
        }

        if (rows.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "rows must not contain null values"
            );
        }

        rows = List.copyOf(rows);
    }

    /**
     * Logical table row.
     *
     * @param cells ordered cells
     */
    public record TableRow(
            List<TableCell> cells
    ) {

        /**
         * Creates a table row.
         */
        public TableRow {
            Objects.requireNonNull(
                    cells,
                    "cells must not be null"
            );

            if (cells.isEmpty()) {
                throw new IllegalArgumentException(
                        "cells must not be empty"
                );
            }

            if (cells.stream().anyMatch(Objects::isNull)) {
                throw new IllegalArgumentException(
                        "cells must not contain null values"
                );
            }

            cells = List.copyOf(cells);
        }
    }

    /**
     * Logical table cell.
     *
     * <p>A cell may be empty. Cell content is represented as block content,
     * allowing paragraphs, lists, nested tables and images.</p>
     *
     * @param blocks ordered cell blocks
     */
    public record TableCell(
            List<BlockNode> blocks
    ) {

        /**
         * Creates a table cell.
         */
        public TableCell {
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
         * Creates an empty table cell.
         *
         * @return empty cell
         */
        public static TableCell empty() {
            return new TableCell(List.of());
        }
    }
}