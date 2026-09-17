package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.w3c.dom.Element;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Lays out DOCX tables as row pieces.
 *
 * <p>Column widths start from w:tblGrid. Unless the table uses a fixed
 * layout, a column narrower than its longest unbreakable content grows and
 * takes the space from columns with slack, as Word's autofit does. Rows that
 * do not fit on a page are split between lines unless w:cantSplit is set,
 * and w:tblHeader rows repeat on each page.</p>
 */
final class DocxTableLayouter {

    private final DocxBlockLayouter blocks;
    private final DocxStyles styles;

    DocxTableLayouter(DocxBlockLayouter blocks, DocxStyles styles) {
        this.blocks = blocks;
        this.styles = styles;
    }

    float minimumWidth(XWPFTable table) {
        DocxTableGeometryResolver geometry = new DocxTableGeometryResolver(table, styles);
        float total = 0.0f;

        for (float width : geometry.gridColumnWidths()) {
            total += width;
        }

        return total;
    }

    List<DocxBlockLayouter.Piece> layout(
            XWPFTable table,
            float containerWidth,
            DocxParagraphLayouter.FieldValues fields
    ) throws IOException {
        DocxTableGeometryResolver geometry = new DocxTableGeometryResolver(table, styles);
        List<XWPFTableRow> tableRows = table.getRows();
        List<List<CellPlacement>> placements = new ArrayList<>();
        int columnCount = 0;

        for (XWPFTableRow row : tableRows) {
            List<CellPlacement> rowPlacements = cellPlacements(row, geometry.gridBefore(row));

            for (CellPlacement placement : rowPlacements) {
                columnCount = Math.max(columnCount, placement.gridColumn() + placement.columnSpan());
            }

            placements.add(rowPlacements);
        }

        List<Float> grid = geometry.gridColumnWidths();
        columnCount = Math.max(columnCount, grid.size());

        if (columnCount == 0) {
            return List.of();
        }

        float[] widths = columnWidths(geometry, grid, columnCount, placements, containerWidth);
        float[] offsets = new float[columnCount + 1];

        for (int index = 0; index < columnCount; index++) {
            offsets[index + 1] = offsets[index] + widths[index];
        }

        float tableWidth = offsets[columnCount];
        float tableLeft = geometry.indentation();

        switch (geometry.alignment()) {
            case "center" -> tableLeft = (containerWidth - tableWidth) / 2.0f;
            case "right" -> tableLeft = containerWidth - tableWidth;
            default -> {
                if (styles.compatibilityMode() < 15
                        && !placements.isEmpty()
                        && !placements.getFirst().isEmpty()) {
                    tableLeft -= geometry.cellMargins(placements.getFirst().getFirst().cell()).left();
                }
            }
        }

        List<RowPiece> rows = new ArrayList<>();
        float[] rowHeights = new float[tableRows.size()];
        List<CellBox[]> rowCells = new ArrayList<>();

        for (int rowIndex = 0; rowIndex < tableRows.size(); rowIndex++) {
            XWPFTableRow row = tableRows.get(rowIndex);
            List<CellPlacement> rowPlacements = placements.get(rowIndex);
            CellBox[] cells = new CellBox[rowPlacements.size()];
            float contentHeight = 0.0f;

            for (int cellIndex = 0; cellIndex < rowPlacements.size(); cellIndex++) {
                CellPlacement placement = rowPlacements.get(cellIndex);
                int span = mergeSpan(placements, rowIndex, placement.gridColumn());
                CellPlacement below = rowIndex + 1 < placements.size()
                        ? find(placements.get(rowIndex + 1), placement.gridColumn())
                        : null;
                boolean mergesDown = below != null && below.verticalContinuation();
                CellBox cell = cellBox(placement, geometry, offsets, tableLeft, rowIndex,
                        tableRows.size(), columnCount, span, mergesDown, fields);
                cells[cellIndex] = cell;

                if (span == 1 && !placement.verticalContinuation()) {
                    contentHeight = Math.max(contentHeight, cell.requiredHeight());
                }
            }

            DocxTableGeometryResolver.RowHeight height = geometry.rowHeight(row);
            rowHeights[rowIndex] = height.exact() && height.value() > 0.0f
                    ? height.value()
                    : Math.max(contentHeight, height.value());
            rowCells.add(cells);
        }

        for (int rowIndex = 0; rowIndex < rowCells.size(); rowIndex++) {
            for (CellBox cell : rowCells.get(rowIndex)) {
                if (cell.mergeSpan() > 1) {
                    int last = Math.min(rowHeights.length - 1, rowIndex + cell.mergeSpan() - 1);
                    float available = 0.0f;

                    for (int spanned = rowIndex; spanned <= last; spanned++) {
                        available += rowHeights[spanned];
                    }

                    if (cell.requiredHeight() > available) {
                        rowHeights[last] += cell.requiredHeight() - available;
                    }
                }
            }
        }

        for (int rowIndex = 0; rowIndex < rowCells.size(); rowIndex++) {
            CellBox[] cells = rowCells.get(rowIndex);

            for (int cellIndex = 0; cellIndex < cells.length; cellIndex++) {
                if (cells[cellIndex].mergeSpan() > 1) {
                    int last = Math.min(rowHeights.length - 1, rowIndex + cells[cellIndex].mergeSpan() - 1);
                    float merged = 0.0f;

                    for (int spanned = rowIndex; spanned <= last; spanned++) {
                        merged += rowHeights[spanned];
                    }

                    cells[cellIndex] = cells[cellIndex].withSpanHeight(merged);
                }
            }
        }

        List<RowPiece> headers = new ArrayList<>();
        Object tableKey = new Object();

        for (int rowIndex = 0; rowIndex < tableRows.size(); rowIndex++) {
            XWPFTableRow row = tableRows.get(rowIndex);
            boolean header = geometry.repeatsAsHeader(row) && rows.size() == headers.size();
            RowPiece piece = new RowPiece(
                    List.of(rowCells.get(rowIndex)),
                    rowHeights[rowIndex],
                    geometry.cantSplit(row) || geometry.rowHeight(row).exact(),
                    header,
                    header ? List.of() : List.copyOf(headers),
                    tableKey,
                    true,
                    true
            );

            if (header) {
                headers.add(piece);
            }

            rows.add(piece);
        }

        return List.copyOf(rows);
    }

    private float[] columnWidths(
            DocxTableGeometryResolver geometry,
            List<Float> grid,
            int columnCount,
            List<List<CellPlacement>> placements,
            float containerWidth
    ) throws IOException {
        float[] widths = new float[columnCount];
        float total = 0.0f;

        if (grid.size() == columnCount) {
            for (int index = 0; index < columnCount; index++) {
                widths[index] = grid.get(index);
                total += widths[index];
            }
        } else {
            Float preferred = geometry.preferredWidth();
            float available = preferred == null ? containerWidth : preferred;

            for (int index = 0; index < columnCount; index++) {
                widths[index] = available / columnCount;
            }

            total = available;
        }

        /*
         * A table whose preferred width (w:tblW in twips) is wider than the
         * text area keeps that width and runs into the margin, as in Word;
         * otherwise the grid is squeezed into the text area.
         */
        Float preferredWidth = geometry.preferredWidth();
        float limit = preferredWidth == null
                ? containerWidth
                : Math.max(containerWidth, Math.min(total, preferredWidth));

        if (!geometry.fixedLayout()) {
            float[] minimums = new float[columnCount];
            List<float[]> spanned = new ArrayList<>();

            for (List<CellPlacement> row : placements) {
                for (CellPlacement placement : row) {
                    if (placement.verticalContinuation()) {
                        continue;
                    }

                    DocxTableGeometryResolver.CellMargins margins = geometry.cellMargins(placement.cell());
                    float minimum = blocks.minimumWidth(
                            DocxBlockLayouter.blocksOf(placement.cell().getCTTc(), placement.cell()),
                            geometry.styleId()
                    ) + margins.left() + margins.right();

                    if (placement.columnSpan() == 1) {
                        minimums[placement.gridColumn()] = Math.max(minimums[placement.gridColumn()], minimum);
                    } else {
                        spanned.add(new float[]{placement.gridColumn(), placement.columnSpan(), minimum});
                    }
                }
            }

            /*
             * A merged cell whose content does not fit widens its columns in
             * proportion to their width, as Word's autofit does.
             */
            for (float[] cell : spanned) {
                int first = (int) cell[0];
                int last = Math.min(columnCount, first + (int) cell[1]);
                float spanWidth = 0.0f;

                for (int index = first; index < last; index++) {
                    spanWidth += Math.max(widths[index], minimums[index]);
                }

                if (spanWidth <= 0.0f || cell[2] <= spanWidth + 0.01f) {
                    continue;
                }

                float scale = cell[2] / spanWidth;

                for (int index = first; index < last; index++) {
                    minimums[index] = Math.max(widths[index], minimums[index]) * scale;
                }
            }

            float growth = 0.0f;
            float slack = 0.0f;

            for (int index = 0; index < columnCount; index++) {
                if (minimums[index] > widths[index]) {
                    growth += minimums[index] - widths[index];
                } else {
                    slack += widths[index] - minimums[index];
                }
            }

            if (growth > 0.0f) {
                float taken = Math.min(growth, slack);

                for (int index = 0; index < columnCount; index++) {
                    if (minimums[index] > widths[index]) {
                        widths[index] = minimums[index];
                    } else if (slack > 0.0f) {
                        widths[index] -= taken * (widths[index] - minimums[index]) / slack;
                    }
                }

                total = 0.0f;

                for (float width : widths) {
                    total += width;
                }
            }
        }

        if (total > limit + 0.5f) {
            float scale = limit / total;

            for (int index = 0; index < columnCount; index++) {
                widths[index] *= scale;
            }
        }

        return widths;
    }

    private CellBox cellBox(
            CellPlacement placement,
            DocxTableGeometryResolver geometry,
            float[] offsets,
            float tableLeft,
            int rowIndex,
            int rowCount,
            int columnCount,
            int mergeSpan,
            boolean mergesDown,
            DocxParagraphLayouter.FieldValues fields
    ) throws IOException {
        XWPFTableCell cell = placement.cell();
        int end = Math.min(offsets.length - 1, placement.gridColumn() + placement.columnSpan());
        float x = tableLeft + offsets[placement.gridColumn()];
        float width = Math.max(1.0f, offsets[end] - offsets[placement.gridColumn()]);
        DocxTableGeometryResolver.CellMargins margins = geometry.cellMargins(cell);
        boolean lastRow = rowIndex + 1 >= rowCount;

        /*
         * A vertically merged area is drawn as one block: no border between
         * the restart cell and its continuation cells, and the continuation
         * content is not rendered.
         */
        CellBorder top = placement.verticalContinuation()
                ? null
                : cellBorder(geometry, cell, "top", rowIndex == 0 ? "top" : "insideH");
        CellBorder bottom = mergesDown
                ? null
                : cellBorder(geometry, cell, "bottom", lastRow ? "bottom" : "insideH");
        CellBorder left = cellBorder(geometry, cell, "left",
                placement.gridColumn() == 0 ? "left" : "insideV");
        CellBorder right = cellBorder(geometry, cell, "right",
                placement.gridColumn() + placement.columnSpan() >= columnCount ? "right" : "insideV");

        List<DocxBlockLayouter.Piece> content = placement.verticalContinuation()
                ? List.of()
                : blocks.layout(
                DocxBlockLayouter.blocksOf(cell.getCTTc(), cell),
                Math.max(1.0f, width - margins.left() - margins.right()),
                geometry.styleId(),
                fields,
                true
        );

        return new CellBox(
                x,
                width,
                margins,
                content,
                geometry.verticalAlignment(cell),
                top,
                left,
                bottom,
                right,
                geometry.shading(cell),
                mergeSpan,
                0.0f,
                placement.verticalContinuation()
        );
    }

    private int mergeSpan(List<List<CellPlacement>> placements, int rowIndex, int gridColumn) {
        CellPlacement start = find(placements.get(rowIndex), gridColumn);

        if (start == null || start.verticalContinuation()) {
            return 1;
        }

        int span = 1;

        for (int next = rowIndex + 1; next < placements.size(); next++) {
            CellPlacement below = find(placements.get(next), gridColumn);

            if (below == null || !below.verticalContinuation()) {
                break;
            }

            span++;
        }

        return span;
    }

    private static CellPlacement find(List<CellPlacement> row, int gridColumn) {
        for (CellPlacement placement : row) {
            if (placement.gridColumn() == gridColumn) {
                return placement;
            }
        }

        return null;
    }

    private CellBorder cellBorder(
            DocxTableGeometryResolver geometry,
            XWPFTableCell cell,
            String cellSide,
            String tableSide
    ) {
        DocxTableGeometryResolver.Border border = geometry.cellBorder(cell, cellSide);

        if (border == null) {
            border = geometry.tableBorder(tableSide);
        }

        if (border == null || !border.visible()) {
            return null;
        }

        return new CellBorder(border.width(), new int[]{border.red(), border.green(), border.blue()});
    }

    /**
     * Places the cells of a row on the table grid, collapsing legacy
     * horizontal merges into one cell with a column span.
     */
    private List<CellPlacement> cellPlacements(XWPFTableRow row, int gridBefore) {
        List<CellPlacement> result = new ArrayList<>();
        List<XWPFTableCell> cells = row.getTableCells();
        int gridColumn = gridBefore;

        for (int index = 0; index < cells.size(); index++) {
            XWPFTableCell cell = cells.get(index);
            int columnSpan = gridSpan(cell);

            if (isHorizontalContinuation(cell)) {
                gridColumn += columnSpan;
                continue;
            }

            if ("restart".equalsIgnoreCase(mergeValue(cell, "hMerge"))) {
                int continuation = index + 1;

                while (continuation < cells.size() && isHorizontalContinuation(cells.get(continuation))) {
                    columnSpan += gridSpan(cells.get(continuation));
                    continuation++;
                }

                index = continuation - 1;
            }

            String verticalMerge = mergeValue(cell, "vMerge");
            result.add(new CellPlacement(
                    cell,
                    gridColumn,
                    Math.max(1, columnSpan),
                    verticalMerge != null && !"restart".equalsIgnoreCase(verticalMerge)
            ));

            gridColumn += Math.max(1, columnSpan);
        }

        return result;
    }

    private static int gridSpan(XWPFTableCell cell) {
        Integer value = DocxStyles.integer(DocxStyles.attr(
                DocxStyles.child(cellProperties(cell), "gridSpan"), "val"));
        return value == null ? 1 : Math.max(1, value);
    }

    private static boolean isHorizontalContinuation(XWPFTableCell cell) {
        String value = mergeValue(cell, "hMerge");
        return value != null && !"restart".equalsIgnoreCase(value);
    }

    /**
     * Returns the merge value; an element without w:val is a continuation
     * and yields the empty string.
     */
    private static String mergeValue(XWPFTableCell cell, String name) {
        Element merge = DocxStyles.child(cellProperties(cell), name);

        if (merge == null) {
            return null;
        }

        String value = DocxStyles.attr(merge, "val");
        return value == null ? "" : value;
    }

    private static Element cellProperties(XWPFTableCell cell) {
        return DocxStyles.child(cell.getCTTc().getDomNode(), "tcPr");
    }

    private record CellPlacement(
            XWPFTableCell cell,
            int gridColumn,
            int columnSpan,
            boolean verticalContinuation
    ) {
    }

    record CellBorder(float width, int[] color) {
    }

    /**
     * A cell of a row piece. {@code x} is relative to the container's left
     * edge.
     */
    record CellBox(
            float x,
            float width,
            DocxTableGeometryResolver.CellMargins margins,
            List<DocxBlockLayouter.Piece> content,
            String verticalAlignment,
            CellBorder top,
            CellBorder left,
            CellBorder bottom,
            CellBorder right,
            int[] fill,
            int mergeSpan,
            float spanHeight,
            boolean continuation
    ) {
        float contentHeight() {
            float height = 0.0f;

            for (DocxBlockLayouter.Piece piece : content) {
                height += piece.height();
            }

            return height;
        }

        float requiredHeight() {
            return margins.top() + contentHeight() + margins.bottom();
        }

        CellBox withContent(List<DocxBlockLayouter.Piece> newContent, CellBorder newTop, CellBorder newBottom) {
            return new CellBox(x, width, margins, newContent, verticalAlignment, newTop, left,
                    newBottom, right, fill, 1, 0.0f, continuation);
        }

        CellBox withSpanHeight(float height) {
            return new CellBox(x, width, margins, content, verticalAlignment, top, left,
                    bottom, right, fill, mergeSpan, height, continuation);
        }
    }

    /**
     * One table row.
     *
     * @param headers header rows to repeat before this row on a new page
     * @param table identity of the table the row belongs to
     * @param alignContent whether vertical cell alignment applies (not for
     *                     split row segments)
     */
    record RowPiece(
            List<CellBox> cells,
            float height,
            boolean cantSplit,
            boolean header,
            List<RowPiece> headers,
            Object table,
            boolean alignContent,
            boolean firstSegment
    ) implements DocxBlockLayouter.Piece {

        /**
         * Splits the row so the first part fits in {@code available}. Returns
         * {@code null} when not even one line of every non-empty cell fits.
         */
        RowPiece[] split(float available) {
            List<CellBox> first = new ArrayList<>();
            List<CellBox> rest = new ArrayList<>();
            float firstHeight = 0.0f;
            boolean anyPlaced = false;
            boolean anyRemaining = false;

            for (CellBox cell : cells) {
                float limit = available - cell.margins().top() - cell.margins().bottom();
                float used = 0.0f;
                int count = 0;

                for (DocxBlockLayouter.Piece piece : cell.content()) {
                    if (piece instanceof DocxBlockLayouter.PageBreak || used + piece.height() > limit + 0.01f) {
                        break;
                    }

                    used += piece.height();
                    count++;
                }

                List<DocxBlockLayouter.Piece> head = cell.content().subList(0, count);
                List<DocxBlockLayouter.Piece> tail = cell.content().subList(count, cell.content().size());

                while (!tail.isEmpty() && tail.getFirst() instanceof DocxBlockLayouter.Gap) {
                    tail = tail.subList(1, tail.size());
                }

                if (head.stream().anyMatch(piece -> !(piece instanceof DocxBlockLayouter.Gap))) {
                    anyPlaced = true;
                }

                if (!tail.isEmpty()) {
                    anyRemaining = true;
                }

                first.add(cell.withContent(List.copyOf(head), cell.top(), cell.bottom()));
                rest.add(cell.withContent(List.copyOf(tail), cell.top(), cell.bottom()));
                firstHeight = Math.max(firstHeight, cell.margins().top() + used + cell.margins().bottom());
            }

            if (!anyPlaced || !anyRemaining) {
                return null;
            }

            float restHeight = 0.0f;

            for (CellBox cell : rest) {
                restHeight = Math.max(restHeight, cell.requiredHeight());
            }

            return new RowPiece[]{
                    new RowPiece(first, firstHeight, false, header, headers, table, false, firstSegment),
                    new RowPiece(rest, restHeight, false, header, headers, table, false, false)
            };
        }

        @Override
        public void draw(DocxCanvas canvas, float left, float top) throws IOException {
            for (CellBox cell : cells) {
                float x = left + cell.x();

                // A merged area is painted once, by its first cell, so content running into later rows stays visible.
                float fillHeight = Math.max(height, cell.spanHeight());

                if (cell.fill() != null && !cell.continuation()) {
                    canvas.fillRect(x, top - fillHeight, cell.width(), fillHeight, cell.fill());
                }
            }

            for (CellBox cell : cells) {
                float x = left + cell.x();
                float offset = 0.0f;

                if (alignContent) {
                    float free = Math.max(height, cell.spanHeight()) - cell.requiredHeight();

                    if (free > 0.0f) {
                        offset = switch (cell.verticalAlignment()) {
                            case "center" -> free / 2.0f;
                            case "bottom" -> free;
                            default -> 0.0f;
                        };
                    }
                }

                float contentTop = top - cell.margins().top() - offset;

                for (DocxBlockLayouter.Piece piece : cell.content()) {
                    piece.draw(canvas, x + cell.margins().left(), contentTop);
                    contentTop -= piece.height();
                }
            }

            for (CellBox cell : cells) {
                float x = left + cell.x();
                horizontalBorder(canvas, cell.top(), x, top, cell.width());
                horizontalBorder(canvas, cell.bottom(), x, top - height, cell.width());
                verticalBorder(canvas, cell.left(), x, top, height);
                verticalBorder(canvas, cell.right(), x + cell.width(), top, height);
            }
        }

        /**
         * Borders are filled rectangles centered on the cell edge so their
         * width matches w:sz exactly.
         */
        private static void horizontalBorder(DocxCanvas canvas, CellBorder border, float x, float y, float width)
                throws IOException {
            if (border != null) {
                canvas.fillRect(x - border.width() / 2.0f, y - border.width() / 2.0f,
                        width + border.width(), border.width(), border.color());
            }
        }

        private static void verticalBorder(DocxCanvas canvas, CellBorder border, float x, float top, float height)
                throws IOException {
            if (border != null) {
                canvas.fillRect(x - border.width() / 2.0f, top - height - border.width() / 2.0f,
                        border.width(), height + border.width(), border.color());
            }
        }
    }
}
