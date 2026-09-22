package vn.fisca.pdfmaker.core;

import org.apache.poi.ooxml.POIXMLTypeLoader;
import org.apache.poi.xwpf.usermodel.IBody;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlException;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTBody;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.w3c.dom.Node;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Lays out a sequence of block-level DOCX content into vertical pieces that
 * a page composer can paginate.
 *
 * <p>Spacing between paragraphs is the larger of the previous paragraph's
 * space after and the next paragraph's space before, as Word does.
 * Contextual spacing removes both between paragraphs of the same style.
 * Consecutive paragraphs with identical borders share one border box.</p>
 */
final class DocxBlockLayouter {

    /** Measured distance a paragraph border extends beyond the text indent. */
    private static final float BORDER_OVERHANG = 1.5f;

    private final DocxParagraphLayouter paragraphs;
    private final DocxTableLayouter tables;

    DocxBlockLayouter(DocxParagraphLayouter paragraphs, DocxStyles styles) {
        this.paragraphs = paragraphs;
        this.tables = new DocxTableLayouter(this, styles);
    }

    DocxParagraphLayouter paragraphs() {
        return paragraphs;
    }

    /**
     * Expands the block children of a body, cell, header, footer or content
     * control into paragraphs and tables.
     */
    static List<Block> blocksOf(XmlObject container, IBody owner) {
        List<Block> result = new ArrayList<>();
        List<XmlObject> children = new ArrayList<>();

        try (XmlCursor cursor = container.newCursor()) {
            cursor.selectPath("./*");

            while (cursor.toNextSelection()) {
                children.add(cursor.getObject());
            }
        }

        for (XmlObject child : children) {
            if (child instanceof CTP paragraph) {
                result.add(new ParagraphBlock(new XWPFParagraph(paragraph, owner)));
            } else if (child instanceof CTTbl table) {
                result.add(new TableBlock(new XWPFTable(table, owner)));
            } else if (child instanceof CTSdtBlock contentControl && contentControl.isSetSdtContent()) {
                result.addAll(blocksOf(contentControl.getSdtContent(), owner));
            }
        }

        return result;
    }

    /** Whether a paragraph has no runs, fields or other inline content. */
    static boolean isEmptyParagraph(XWPFParagraph paragraph) {
        for (Node child = paragraph.getCTP().getDomNode().getFirstChild();
             child != null;
             child = child.getNextSibling()) {
            if (child.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }

            switch (child.getLocalName()) {
                case "pPr", "bookmarkStart", "bookmarkEnd", "proofErr", "permStart", "permEnd" -> {
                }
                default -> {
                    return false;
                }
            }
        }

        return true;
    }

    List<Piece> layout(
            List<Block> blocks,
            float width,
            String tableStyleId,
            DocxParagraphLayouter.FieldValues fields,
            boolean trailingSpacing
    ) throws IOException {
        return layout(blocks, width, tableStyleId, fields, trailingSpacing, trailingSpacing);
    }

    /**
     * @param trailingSpacing whether the last paragraph's space after is kept
     * @param cellContent whether the blocks fill a table cell
     */
    List<Piece> layout(
            List<Block> blocks,
            float width,
            String tableStyleId,
            DocxParagraphLayouter.FieldValues fields,
            boolean trailingSpacing,
            boolean cellContent
    ) throws IOException {
        List<Object> laid = new ArrayList<>(blocks.size());

        /*
         * Word requires a paragraph after a table that ends a cell and gives
         * it no height when it is empty.
         */
        if (cellContent
                && blocks.size() > 1
                && blocks.getLast() instanceof ParagraphBlock last
                && blocks.get(blocks.size() - 2) instanceof TableBlock
                && isEmptyParagraph(last.paragraph())) {
            blocks = blocks.subList(0, blocks.size() - 1);
        }

        for (Block block : blocks) {
            RenderBudget.checkpoint();

            switch (block) {
                case ParagraphBlock paragraph -> {
                    if (!paragraphs.hidden(paragraph.paragraph(), tableStyleId)) {
                        laid.add(paragraphs.layout(paragraph.paragraph(), tableStyleId, width, fields));
                    }
                }
                case TableBlock table -> laid.add(tables.layout(table.table(), width, fields));
            }
        }

        List<Piece> pieces = new ArrayList<>();
        DocxParagraphLayouter.LaidParagraph previous = null;

        for (int index = 0; index < laid.size(); index++) {
            if (!(laid.get(index) instanceof DocxParagraphLayouter.LaidParagraph paragraph)) {
                if (previous != null) {
                    addGap(pieces, previous.style().effectiveSpacingAfter());
                }

                @SuppressWarnings("unchecked")
                List<Piece> tablePieces = (List<Piece>) laid.get(index);
                pieces.addAll(tablePieces);
                previous = null;
                continue;
            }

            DocxParagraphStyleResolver.ResolvedParagraphStyle style = paragraph.style();
            DocxParagraphLayouter.LaidParagraph next =
                    index + 1 < laid.size() && laid.get(index + 1)
                            instanceof DocxParagraphLayouter.LaidParagraph following
                            ? following
                            : null;

            if (style.pageBreakBefore()) {
                pieces.add(PageBreak.INSTANCE);
            }

            float before = style.effectiveSpacingBefore();

            if (previous != null) {
                boolean sameStyle = Objects.equals(previous.style().styleId(), style.styleId());
                float after = previous.style().contextualSpacing() && sameStyle
                        ? 0.0f
                        : previous.style().effectiveSpacingAfter();

                if (style.contextualSpacing() && sameStyle) {
                    before = 0.0f;
                }

                addGap(pieces, Math.max(after, before));
            } else {
                // Word drops HTML auto spacing at the top and bottom of a table cell.
                addGap(pieces, cellContent && index == 0 && style.beforeAutospacing() ? 0.0f : before);
            }

            boolean groupedWithPrevious = previous != null
                    && previous.style().sharesBorderBoxWith(style);
            boolean groupedWithNext = next != null && style.sharesBorderBoxWith(next.style());
            addLines(pieces, paragraph, width, fields, groupedWithPrevious, groupedWithNext);
            previous = paragraph;
        }

        if (previous != null && trailingSpacing && laid.getLast() == previous && cellContent) {
            addGap(pieces, previous.style().afterAutospacing() ? 0.0f : previous.style().effectiveSpacingAfter());
        } else if (previous != null && trailingSpacing) {
            addGap(pieces, previous.style().effectiveSpacingAfter());
        }

        return pieces;
    }

    private void addLines(
            List<Piece> pieces,
            DocxParagraphLayouter.LaidParagraph paragraph,
            float width,
            DocxParagraphLayouter.FieldValues fields,
            boolean groupedWithPrevious,
            boolean groupedWithNext
    ) throws IOException {
        DocxParagraphStyleResolver.ResolvedParagraphStyle style = paragraph.style();
        List<DocxParagraphLayouter.Line> lines = paragraph.lines();
        DocxParagraphStyleResolver.Border top = groupedWithPrevious ? style.between() : style.top();
        DocxParagraphStyleResolver.Border bottom = groupedWithNext ? null : style.bottom();
        float frameLeft = style.indentLeft() - (style.left() == null
                ? (style.hasBorders() || style.shading() != null ? BORDER_OVERHANG : 0.0f)
                : style.left().space() + style.left().width());
        float frameRight = width - style.indentRight() + (style.right() == null
                ? (style.hasBorders() || style.shading() != null ? BORDER_OVERHANG : 0.0f)
                : style.right().space() + style.right().width());

        for (int index = 0; index < lines.size(); index++) {
            addPastedRows(pieces, paragraph, index, width, fields);
            boolean first = index == 0;
            boolean last = index == lines.size() - 1;
            DocxParagraphStyleResolver.Border lineTop = first ? top : null;
            DocxParagraphStyleResolver.Border lineBottom = last ? bottom : null;

            pieces.add(new LinePiece(
                    paragraph,
                    index,
                    lineTop == null ? 0.0f : lineTop.space() + lineTop.width(),
                    lineBottom == null ? 0.0f : Math.max(lineBottom.width(),
                            lineBottom.space() + lineBottom.width() - 0.2f),
                    lineTop,
                    lineBottom,
                    frameLeft,
                    frameRight,
                    first ? paragraph.anchors() : List.of()
            ));

            if (lines.get(index).pageBreakAfter()) {
                pieces.add(lines.get(index).columnBreakAfter() ? PageBreak.COLUMN : PageBreak.INSTANCE);
            }
        }

        addPastedRows(pieces, paragraph, lines.size(), width, fields);
    }

    /**
     * Lays out the table rows a REF field pastes before line
     * {@code beforeLine}: a copy of the source table keeping its properties
     * and grid but only the referenced rows, so the cells land in the source
     * columns and the table's outer borders frame them.
     */
    private void addPastedRows(
            List<Piece> pieces,
            DocxParagraphLayouter.LaidParagraph paragraph,
            int beforeLine,
            float width,
            DocxParagraphLayouter.FieldValues fields
    ) throws IOException {
        for (DocxParagraphLayouter.PastedRows pasted : paragraph.pastedRows()) {
            if (pasted.beforeLine() != beforeLine) {
                continue;
            }

            // Parsed as a body the w:tbl element stays one; parsed as a table it would nest inside the copy.
            CTTbl copy;

            try {
                copy = CTBody.Factory.parse(pasted.rows().table(), POIXMLTypeLoader.DEFAULT_XML_OPTIONS)
                        .getTblArray(0);
            } catch (XmlException malformed) {
                throw new IOException("Cannot copy the table a REF field pastes", malformed);
            }

            for (int row = copy.sizeOfTrArray() - 1; row >= 0; row--) {
                if (row < pasted.rows().first() || row > pasted.rows().last()) {
                    copy.removeTr(row);
                }
            }

            pieces.addAll(tables.layout(new XWPFTable(copy, pasted.owner()), width, fields));
        }
    }

    private static void addGap(List<Piece> pieces, float height) {
        if (height > 0.0f) {
            pieces.add(new Gap(height));
        }
    }

    /**
     * Smallest width that fits the longest unbreakable content of blocks, used
     * by table autofit.
     */
    float minimumWidth(List<Block> blocks, String tableStyleId) throws IOException {
        float result = 0.0f;

        for (Block block : blocks) {
            float width = switch (block) {
                case ParagraphBlock paragraph ->
                        paragraphs.minimumWidth(paragraph.paragraph(), tableStyleId);
                case TableBlock table -> tables.minimumWidth(table.table());
            };

            result = Math.max(result, width);
        }

        return result;
    }

    sealed interface Block permits ParagraphBlock, TableBlock {
    }

    record ParagraphBlock(XWPFParagraph paragraph) implements Block {
    }

    record TableBlock(XWPFTable table) implements Block {
    }

    /** A vertical slice of laid out content. */
    sealed interface Piece permits Gap, LinePiece, DocxTableLayouter.RowPiece, PageBreak {

        float height();

        /**
         * Draws the piece.
         *
         * @param left x of the container's left edge
         * @param top y of the piece's top edge
         */
        void draw(DocxCanvas canvas, float left, float top) throws IOException;
    }

    record Gap(float height) implements Piece {
        @Override
        public void draw(DocxCanvas canvas, float left, float top) {
        }
    }

    /** A page break, or a column break that moves to the next column of the section. */
    enum PageBreak implements Piece {
        INSTANCE,
        COLUMN;

        @Override
        public float height() {
            return 0.0f;
        }

        @Override
        public void draw(DocxCanvas canvas, float left, float top) {
        }
    }

    /**
     * One line of a paragraph with the paragraph's border and shading slice.
     *
     * @param extraTop space above the line box taken by a top border
     * @param extraBottom space below the line box taken by a bottom border
     * @param frameLeft left edge of shading and borders relative to the
     *                  container
     * @param frameRight right edge of shading and borders
     * @param anchors floating pictures anchored to the paragraph (first line)
     */
    /**
     * How far above a line its paragraph's anchors are measured from: Word
     * positions paragraph-relative objects from the top of the paragraph,
     * above its space before.
     */
    static float anchorFrameLift(Piece previous, LinePiece line) {
        if (!(previous instanceof Gap gap) || !line.firstLine()) {
            return 0.0f;
        }

        return Math.min(gap.height(), line.paragraph().style().effectiveSpacingBefore());
    }

    /**
     * How many of the {@code sameParagraph} lines placed just before
     * {@code next} must move to the next page with it: all of them under
     * keepLines, one under widow/orphan control when {@code next} is the
     * second line (no lone first line) or the last line (no lone last line).
     */
    static int linesMovingWith(LinePiece next, int sameParagraph) {
        DocxParagraphStyleResolver.ResolvedParagraphStyle style = next.paragraph().style();

        if (sameParagraph == 0) {
            return 0;
        }

        if (style.keepLines()) {
            return sameParagraph;
        }

        return style.widowControl() && (next.index() == 1 || next.lastLine()) ? 1 : 0;
    }

    record LinePiece(
            DocxParagraphLayouter.LaidParagraph paragraph,
            int index,
            float extraTop,
            float extraBottom,
            DocxParagraphStyleResolver.Border topBorder,
            DocxParagraphStyleResolver.Border bottomBorder,
            float frameLeft,
            float frameRight,
            List<DocxInlineCollector.DocxAnchor> anchors
    ) implements Piece {

        DocxParagraphLayouter.Line line() {
            return paragraph.lines().get(index);
        }

        boolean firstLine() {
            return index == 0;
        }

        boolean lastLine() {
            return index == paragraph.lines().size() - 1;
        }

        @Override
        public float height() {
            return extraTop + line().height() + extraBottom;
        }

        @Override
        public void draw(DocxCanvas canvas, float left, float top) throws IOException {
            DocxParagraphStyleResolver.ResolvedParagraphStyle style = paragraph.style();
            DocxParagraphLayouter.Line line = line();
            float height = height();
            float frameWidth = frameRight - frameLeft;

            if (style.shading() != null) {
                canvas.fillRect(left + frameLeft, top - height, frameWidth, height, style.shading());
            }

            if (style.left() != null) {
                canvas.fillRect(left + frameLeft, top - height, style.left().width(), height,
                        style.left().color());
            }

            if (style.right() != null) {
                canvas.fillRect(left + frameRight - style.right().width(), top - height,
                        style.right().width(), height, style.right().color());
            }

            if (topBorder != null) {
                canvas.fillRect(left + frameLeft, top - topBorder.width(), frameWidth,
                        topBorder.width(), topBorder.color());
            }

            if (bottomBorder != null) {
                canvas.fillRect(left + frameLeft, top - height, frameWidth,
                        bottomBorder.width(), bottomBorder.color());
            }

            float baseline = top - extraTop - line.baseline();

            for (DocxParagraphLayouter.Glyphs glyphs : line.glyphs()) {
                canvas.drawGlyphs(glyphs, left + glyphs.x(), baseline);
            }

            for (DocxParagraphLayouter.PlacedPicture picture : line.pictures()) {
                if (picture.picture().shapes() != null) {
                    float x = left + picture.x();

                    for (DocxInlineCollector.DocxAnchor shape : picture.picture().shapes()) {
                        canvas.drawAnchor(shape, x, x + picture.width(), baseline + picture.height(), baseline);
                    }

                    continue;
                }

                canvas.drawPicture(picture.picture(), left + picture.x(), baseline,
                        picture.width(), picture.height());
            }
        }
    }
}
