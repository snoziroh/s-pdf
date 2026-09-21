package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Paginates laid out DOCX pieces and draws the pages.
 *
 * <p>Pages are drawn after all content is placed so NUMPAGES fields know
 * the total. keepNext, keepLines and widow/orphan control move trailing
 * lines to the next page unless that would leave the current page empty.
 * A header taller than the top margin pushes the body down, as in Word.</p>
 */
final class DocxPageComposer {

    private static final float EPSILON = 0.01f;

    private final PDDocument document;
    private final DocxBlockLayouter blocks;
    private final DocxCanvas canvas;
    private final boolean evenAndOddHeaders;
    private final List<Page> pages = new ArrayList<>();
    private Page page;
    /** Section whose margins lay out the content being added; may differ from the page section after a continuous break. */
    private DocxSection flow;
    private int flowPage;
    /** Column of {@link #flow} being filled, the top its columns start at on this page, and their lowest end. */
    private int column;
    private float columnTop;
    private float columnsBottom;

    DocxPageComposer(PDDocument document, DocxBlockLayouter blocks, boolean evenAndOddHeaders) {
        this.document = document;
        this.blocks = blocks;
        this.canvas = new DocxCanvas(document, blocks);
        this.evenAndOddHeaders = evenAndOddHeaders;
    }

    /**
     * Starts a section. A continuous section with the page size of the
     * current page continues on that page; the page keeps the header, footer
     * and vertical margins of the section it started in, as in Word.
     */
    void startSection(DocxSection section) throws IOException {
        if (section.continuous()
                && page != null
                && Math.abs(page.section.width() - section.width()) < 0.5f
                && Math.abs(page.section.height() - section.height()) < 0.5f) {
            // Content after a section with columns starts below its lowest column.
            page.cursor = Math.max(page.cursor, columnsBottom);
            flow = section;
            flowPage = 1;
            column = 0;
            columnTop = page.cursor;
            columnsBottom = page.cursor;
            return;
        }

        openPage(section, true);
    }

    DocxSection section() {
        return flow;
    }

    void add(List<DocxBlockLayouter.Piece> pieces) throws IOException {
        for (DocxBlockLayouter.Piece piece : pieces) {
            RenderBudget.checkpoint();

            if (piece == DocxBlockLayouter.PageBreak.INSTANCE) {
                openPage(flow, false);
            } else if (piece == DocxBlockLayouter.PageBreak.COLUMN) {
                nextColumn();
            } else if (piece instanceof DocxTableLayouter.RowPiece row) {
                placeRow(row);
            } else {
                place(piece);
            }
        }
    }

    /** Places the pieces only when all of them fit in what is left of the column. */
    void addIfItFits(List<DocxBlockLayouter.Piece> pieces) throws IOException {
        float height = 0.0f;

        for (DocxBlockLayouter.Piece piece : pieces) {
            height += piece.height();
        }

        if (page.cursor + height <= page.bodyBottom + EPSILON) {
            add(pieces);
        }
    }

    private void place(DocxBlockLayouter.Piece piece) throws IOException {
        if (page.cursor + piece.height() > page.bodyBottom + EPSILON && page.hasContent()) {
            if (piece instanceof DocxBlockLayouter.Gap) {
                /*
                 * Spacing that does not fit ends the page and is not carried
                 * over: Word starts the next page with the paragraph itself.
                 * Certificate_Flow_Design.docx has Heading 1 (18pt before) at
                 * the top of a page after a full-page diagram.
                 */
                nextColumn();
                return;
            }

            List<DocxBlockLayouter.Piece> moved = keepTail(piece);
            nextColumn();

            for (DocxBlockLayouter.Piece kept : moved) {
                put(kept);
            }
        }

        put(piece);
    }

    private void placeRow(DocxTableLayouter.RowPiece row) throws IOException {
        DocxTableLayouter.RowPiece current = row;

        while (true) {
            if (!current.header()
                    && !current.headers().isEmpty()
                    && !page.tables.contains(current.table())) {
                for (DocxTableLayouter.RowPiece header : current.headers()) {
                    put(header);
                }
            }

            if (page.cursor + current.height() <= page.bodyBottom + EPSILON) {
                put(current);
                return;
            }

            float available = page.bodyBottom - page.cursor;
            DocxTableLayouter.RowPiece[] split = current.cantSplit() ? null : current.split(available);

            if (split != null) {
                put(split[0]);
                nextColumn();
                current = split[1];
                continue;
            }

            if (page.hasContent() && !onlyHeadersOf(current.table())) {
                List<DocxBlockLayouter.Piece> moved = keepTail(current);
                nextColumn();

                for (DocxBlockLayouter.Piece kept : moved) {
                    put(kept);
                }

                continue;
            }

            put(current);
            return;
        }
    }

    private boolean onlyHeadersOf(Object table) {
        for (Placed placed : page.placed) {
            if (!(placed.piece() instanceof DocxTableLayouter.RowPiece row)
                    || row.table() != table
                    || !row.header()) {
                return false;
            }
        }

        return !page.placed.isEmpty();
    }

    /**
     * Removes and returns the trailing placements that must move to the next
     * page together with {@code next}.
     */
    private List<DocxBlockLayouter.Piece> keepTail(DocxBlockLayouter.Piece next) {
        int start = page.placed.size();

        if (next instanceof DocxBlockLayouter.LinePiece line) {
            int sameParagraph = 0;

            for (int index = page.placed.size() - 1; index >= 0; index--) {
                if (page.placed.get(index).piece() instanceof DocxBlockLayouter.LinePiece placed
                        && placed.paragraph() == line.paragraph()) {
                    sameParagraph++;
                } else {
                    break;
                }
            }

            start = page.placed.size() - DocxBlockLayouter.linesMovingWith(line, sameParagraph);

            if (line.firstLine()) {
                start = keepNextStart(start);
            }
        } else if (next instanceof DocxTableLayouter.RowPiece row && row.firstSegment()) {
            start = keepNextStart(start);
        }

        if (start <= 0 || start >= page.placed.size()) {
            return List.of();
        }

        List<DocxBlockLayouter.Piece> moved = new ArrayList<>();

        for (Placed placed : page.placed.subList(start, page.placed.size())) {
            moved.add(placed.piece());
        }

        page.cursor = page.placed.get(start).top();
        page.placed.subList(start, page.placed.size()).clear();
        page.anchors.removeIf(anchor -> anchor.top() >= page.cursor - EPSILON);
        return moved;
    }

    /**
     * Extends the moved range backwards over preceding paragraphs that must
     * stay with the next paragraph.
     */
    private int keepNextStart(int start) {
        int index = start - 1;

        while (index >= 0 && page.placed.get(index).piece() instanceof DocxBlockLayouter.Gap) {
            index--;
        }

        while (index >= 0
                && page.placed.get(index).piece() instanceof DocxBlockLayouter.LinePiece line
                && line.paragraph().style().keepNext()) {
            DocxParagraphLayouter.LaidParagraph paragraph = line.paragraph();

            while (index >= 0
                    && page.placed.get(index).piece() instanceof DocxBlockLayouter.LinePiece same
                    && same.paragraph() == paragraph) {
                index--;
            }

            start = index + 1;

            while (index >= 0 && page.placed.get(index).piece() instanceof DocxBlockLayouter.Gap) {
                index--;
            }
        }

        return start;
    }

    private void put(DocxBlockLayouter.Piece piece) {
        if (piece instanceof DocxBlockLayouter.LinePiece line) {
            DocxBlockLayouter.Piece previous = page.placed.isEmpty() ? null : page.placed.getLast().piece();
            float lift = DocxBlockLayouter.anchorFrameLift(previous, line);

            for (DocxInlineCollector.DocxAnchor anchor : line.anchors()) {
                page.anchors.add(new PlacedAnchor(anchor, page.cursor - lift));
            }
        }

        if (piece instanceof DocxTableLayouter.RowPiece row) {
            page.tables.add(row.table());
        }

        page.placed.add(new Placed(piece, page.cursor, flow.columnLeft(column)));
        page.cursor += piece.height();
    }

    /**
     * Moves on to the next column of the section, or to a new page after the
     * last one. hd-hkd.docx starts its signature block with a column break
     * into the second of two columns, on the same page.
     */
    private void nextColumn() throws IOException {
        if (column + 1 < flow.columns().size()) {
            columnsBottom = Math.max(columnsBottom, page.cursor);
            column++;
            page.cursor = columnTop;
            return;
        }

        openPage(flow, false);
    }

    private void openPage(DocxSection section, boolean startsSection) throws IOException {
        Page previous = page;
        flowPage = startsSection || previous == null ? 1 : flowPage + 1;
        flow = section;
        int pageInSection = flowPage;
        int number = startsSection && section.pageNumberStart() != null
                ? section.pageNumberStart()
                : previous == null ? 1 : previous.number + 1;

        page = new Page(section, pageInSection, number);
        DocxHeaderFooterResolver.DecorationSet decoration = decoration(page);
        float headerHeight = height(partPieces(decoration.header(), section,
                DocxParagraphLayouter.FieldValues.PLACEHOLDER));
        float footerHeight = height(partPieces(decoration.footer(), section,
                DocxParagraphLayouter.FieldValues.PLACEHOLDER));

        page.bodyTop = Math.max(section.top(), section.headerDistance() + headerHeight);
        page.bodyBottom = Math.min(
                section.height() - section.bottom(),
                section.height() - section.footerDistance() - footerHeight
        );
        page.cursor = page.bodyTop;
        column = 0;
        columnTop = page.bodyTop;
        columnsBottom = page.bodyTop;
        pages.add(page);
        RenderBudget.pageAdded(pages.size());
    }

    private DocxHeaderFooterResolver.DecorationSet decoration(Page target) {
        return target.section.decoration().forPage(target.pageInSection, target.number, evenAndOddHeaders);
    }

    private List<DocxBlockLayouter.Piece> partPieces(
            XWPFHeaderFooter part,
            DocxSection section,
            DocxParagraphLayouter.FieldValues fields
    ) throws IOException {
        if (part == null) {
            return List.of();
        }

        return blocks.layout(
                DocxBlockLayouter.blocksOf(part._getHdrFtr(), part),
                section.contentWidth(),
                null,
                fields,
                false
        );
    }

    private static float height(List<DocxBlockLayouter.Piece> pieces) {
        float height = 0.0f;

        for (DocxBlockLayouter.Piece piece : pieces) {
            height += piece.height();
        }

        return height;
    }

    /** Draws every page. */
    void finish() throws IOException {
        int total = pages.size();

        for (Page target : pages) {
            RenderBudget.checkpoint();
            DocxSection section = target.section;
            PDPage pdfPage = new PDPage(new PDRectangle(section.width(), section.height()));
            document.addPage(pdfPage);

            DocxParagraphLayouter.FieldValues fields = new DocxParagraphLayouter.FieldValues() {
                @Override
                public int pageNumber() {
                    return target.number;
                }

                @Override
                public int pageCount() {
                    return total;
                }
            };

            try (PDPageContentStream stream = new PDPageContentStream(document, pdfPage)) {
                canvas.begin(stream, fields);
                drawPage(target, fields);
            }
        }
    }

    private void drawPage(Page target, DocxParagraphLayouter.FieldValues fields) throws IOException {
        DocxSection section = target.section;
        DocxHeaderFooterResolver.DecorationSet decoration = decoration(target);
        List<DocxBlockLayouter.Piece> header = partPieces(decoration.header(), section, fields);
        List<DocxBlockLayouter.Piece> footer = partPieces(decoration.footer(), section, fields);
        List<PlacedAnchor> anchors = new ArrayList<>(target.anchors);
        List<Placed> headerPlaced = stack(header, section.headerDistance(), anchors);
        List<Placed> footerPlaced = stack(footer,
                section.height() - section.footerDistance() - height(footer), anchors);

        drawAnchors(target, anchors, true);
        drawPlaced(section, headerPlaced);
        drawPlaced(section, footerPlaced);
        drawPlaced(section, target.placed);
        drawAnchors(target, anchors, false);
    }

    private static List<Placed> stack(
            List<DocxBlockLayouter.Piece> pieces,
            float top,
            List<PlacedAnchor> anchors
    ) {
        List<Placed> result = new ArrayList<>();
        float cursor = top;
        DocxBlockLayouter.Piece previous = null;

        for (DocxBlockLayouter.Piece piece : pieces) {
            if (piece instanceof DocxBlockLayouter.LinePiece line) {
                float lift = DocxBlockLayouter.anchorFrameLift(previous, line);

                for (DocxInlineCollector.DocxAnchor anchor : line.anchors()) {
                    anchors.add(new PlacedAnchor(anchor, cursor - lift));
                }
            }

            previous = piece;

            result.add(new Placed(piece, cursor, Float.NaN));
            cursor += piece.height();
        }

        return result;
    }

    private void drawPlaced(DocxSection section, List<Placed> placed) throws IOException {
        for (Placed item : placed) {
            item.piece().draw(canvas, Float.isNaN(item.left()) ? section.left() : item.left(), section.height() - item.top());
        }
    }

    /** Lowest z-order first so later pictures paint over earlier ones. */
    private static List<PlacedAnchor> stackingOrder(List<PlacedAnchor> anchors) {
        List<PlacedAnchor> ordered = new ArrayList<>(anchors);
        ordered.sort(java.util.Comparator.comparingLong(placed -> placed.anchor().zOrder()));
        return ordered;
    }

    /**
     * Draws floating pictures in the requested layer. Paragraph- and
     * line-relative anchors use the top of the anchoring paragraph.
     */
    private void drawAnchors(Page target, List<PlacedAnchor> anchors, boolean behindText) throws IOException {
        DocxSection section = target.section;

        for (PlacedAnchor placed : stackingOrder(anchors)) {
            DocxInlineCollector.DocxAnchor anchor = placed.anchor();

            if (anchor.behindText() != behindText) {
                continue;
            }

            float pageWidth = section.width();
            float pageHeight = section.height();

            float[] horizontal = switch (anchor.horizontal().relativeFrom()) {
                case "page" -> new float[]{0.0f, pageWidth};
                case "leftMargin", "insideMargin" -> new float[]{0.0f, section.left()};
                case "rightMargin", "outsideMargin" -> new float[]{pageWidth - section.right(), pageWidth};
                default -> new float[]{section.left(), pageWidth - section.right()};
            };
            float[] vertical = switch (anchor.vertical().relativeFrom()) {
                case "page" -> new float[]{0.0f, pageHeight};
                case "topMargin" -> new float[]{0.0f, section.top()};
                case "bottomMargin" -> new float[]{pageHeight - section.bottom(), pageHeight};
                case "margin" -> new float[]{section.top(), pageHeight - section.bottom()};
                default -> new float[]{placed.top(), pageHeight};
            };

            canvas.drawAnchor(anchor, horizontal[0], horizontal[1],
                    pageHeight - vertical[0], pageHeight - vertical[1]);
        }
    }

    /**
     * Page geometry of a section in points.
     */
    record DocxSection(
            float width,
            float height,
            float left,
            float right,
            float top,
            float bottom,
            float headerDistance,
            float footerDistance,
            DocxHeaderFooterResolver.PageDecoration decoration,
            Integer pageNumberStart,
            boolean continuous,
            List<float[]> columns
    ) {
        float contentWidth() {
            return Math.max(1.0f, width - left - right);
        }

        /**
         * Width content is laid out at: the column width, or the widest
         * column when widths differ, since a paragraph is laid out before
         * the column it lands in is known.
         */
        float layoutWidth() {
            float widest = 0.0f;

            for (float[] column : columns) {
                widest = Math.max(widest, column[1]);
            }

            return columns.isEmpty() ? contentWidth() : Math.max(1.0f, widest);
        }

        float columnLeft(int column) {
            return columns.isEmpty() ? left : left + columns.get(Math.min(column, columns.size() - 1))[0];
        }
    }

    private record Placed(DocxBlockLayouter.Piece piece, float top, float left) {
    }

    private record PlacedAnchor(DocxInlineCollector.DocxAnchor anchor, float top) {
    }

    private static final class Page {
        private final DocxSection section;
        private final int pageInSection;
        private final int number;
        private final List<Placed> placed = new ArrayList<>();
        private final List<PlacedAnchor> anchors = new ArrayList<>();
        private final Set<Object> tables = new HashSet<>();
        private float bodyTop;
        private float bodyBottom;
        private float cursor;

        private Page(DocxSection section, int pageInSection, int number) {
            this.section = section;
            this.pageInSection = pageInSection;
            this.number = number;
        }

        private boolean hasContent() {
            for (Placed item : placed) {
                if (!(item.piece() instanceof DocxBlockLayouter.Gap)) {
                    return true;
                }
            }

            return false;
        }
    }
}
