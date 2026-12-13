package vn.fisca.pdf.docx;

import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfString;
import vn.fisca.pdf.docx.DocxModel.Align;
import vn.fisca.pdf.docx.DocxModel.Block;
import vn.fisca.pdf.docx.DocxModel.Media;
import vn.fisca.pdf.docx.DocxModel.Paragraph;
import vn.fisca.pdf.docx.DocxModel.Picture;
import vn.fisca.pdf.docx.DocxModel.Table;
import vn.fisca.pdf.extract.DecodedImage;
import vn.fisca.pdf.extract.ImagePlacement;
import vn.fisca.pdf.extract.PageContent;
import vn.fisca.pdf.extract.PdfContentExtractor;
import vn.fisca.pdf.extract.PdfImageDecoder;
import vn.fisca.pdf.extract.TextGlyph;
import vn.fisca.pdf.extract.TextLayout;
import vn.fisca.pdf.extract.TextLine;
import vn.fisca.pdf.extract.TextSpan;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReadLimitExceededException;
import vn.fisca.pdf.reader.PdfReader;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.ImageOutputStream;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Converts a PDF into an editable Word document. Text is rebuilt as flowing paragraphs (lines joined, hyphenation
 * undone, alignment, indents, spacing and headings recognized) with the original fonts, sizes, bold, italic and
 * colours; rows of aligned text become tables; images are placed inline in reading order; each PDF page starts a new
 * Word page. Pages with no text layer (scans) are kept as pictures and counted, since only OCR can make them editable.
 * Vector drawings (lines, charts drawn as paths), form fields and annotations are not converted.
 */
public final class PdfToDocx {

    /** Safety limit for pictures placed in one document. */
    static final int MAX_IMAGES = 2000;
    /** Pictures are stored at no more than this resolution at their placed size. */
    static final double IMAGE_DPI = 220;

    private static final Pattern BULLET = Pattern.compile(
            "^\\s*([\\u2022\\u25CF\\u25E6\\u25AA\\u25A0\\u2013\\u2014\\-\\*+\\u2023\\u2043]|\\(?\\d{1,3}[.)]|\\(?[a-zA-Z][.)]|[IVXivx]{1,4}\\.)\\s");

    private PdfToDocx() {
    }

    public static DocxConversion convert(byte[] pdf) {
        Objects.requireNonNull(pdf, "pdf");
        try (PdfReadDocument document = PdfReader.open(pdf)) {
            return new Converter(document).convert();
        }
    }

    // -------------------------------------------------------------------------------------------------------------

    /** One line of rows: pieces of text sharing a baseline. */
    private record Row(List<TextLine> pieces) {
        TextLine first() {
            return pieces.get(0);
        }

        double top() {
            return pieces.stream().mapToDouble(TextLine::top).min().orElse(0);
        }

        double bottom() {
            return pieces.stream().mapToDouble(TextLine::bottom).max().orElse(0);
        }

        double baseline() {
            return first().baseline();
        }

        double size() {
            return pieces.stream().mapToDouble(TextLine::fontSize).max().orElse(10);
        }
    }

    /** A block with its vertical extent on the page, before page-level spacing is known. */
    private record Placed(Block block, double top, double bottom, double firstBaseline, double firstSize) {
    }

    private static final class Converter {
        final PdfReadDocument document;
        final PdfContentExtractor extractor;
        final PdfImageDecoder decoder;
        final DocxModel model = new DocxModel();
        final Map<PdfIndirectReference, Integer> mediaByReference = new HashMap<>();
        double bodySize = 11;
        int paragraphs;
        int tables;
        int images;
        int scanned;

        Converter(PdfReadDocument document) {
            this.document = document;
            this.extractor = new PdfContentExtractor(document);
            this.decoder = new PdfImageDecoder(document);
        }

        DocxConversion convert() {
            int pageCount = document.pageCount();
            List<PageContent> pages = new ArrayList<>(pageCount);
            for (int i = 0; i < pageCount; i++) {
                pages.add(page(i));
            }
            layoutMetrics(pages);
            model.title = title();
            for (PageContent page : pages) {
                convertPage(page, page.pageIndex() > 0);
            }
            byte[] docx = DocxWriter.write(model);
            return new DocxConversion(docx, pageCount, paragraphs, tables, images, scanned);
        }

        private PageContent page(int index) {
            PageContent content;
            try {
                content = extractor.page(index);
            } catch (PdfReadLimitExceededException e) {
                throw e;
            } catch (RuntimeException e) {
                return new PageContent(index, model.pageWidth, model.pageHeight, null, List.of(), List.of(), 0, 1);
            }
            boolean anyVisible = content.glyphs().stream().anyMatch(g -> !g.invisible());
            if (anyVisible && content.glyphs().stream().anyMatch(TextGlyph::invisible)) {
                List<TextGlyph> visible = content.glyphs().stream().filter(g -> !g.invisible()).toList();
                content = new PageContent(content.pageIndex(), content.width(), content.height(),
                        content.displayMatrix(), visible, content.images(), content.unmappedGlyphs(),
                        content.recoveredErrors());
            }
            return content;
        }

        private String title() {
            try {
                PdfObject info = document.resolve(document.trailer().get("Info"));
                if (info instanceof vn.fisca.pdf.core.PdfDictionary dictionary
                        && document.resolve(dictionary.get("Title")) instanceof PdfString title) {
                    return decodeText(title.bytes());
                }
            } catch (PdfReadLimitExceededException e) {
                throw e;
            } catch (RuntimeException ignored) {
                // no title
            }
            return null;
        }

        /** Page size from the first page; margins from where text and pictures sit; body size by character count. */
        private void layoutMetrics(List<PageContent> pages) {
            if (!pages.isEmpty() && pages.get(0).width() > 0) {
                model.pageWidth = pages.get(0).width();
                model.pageHeight = pages.get(0).height();
            }
            double left = Double.MAX_VALUE;
            double right = 0;
            double top = Double.MAX_VALUE;
            double bottom = 0;
            Map<Long, Integer> sizes = new HashMap<>();
            for (PageContent page : pages) {
                if (Math.abs(page.width() - model.pageWidth) > 2) {
                    continue;
                }
                for (TextGlyph glyph : page.glyphs()) {
                    if (!glyph.horizontal() || glyph.text().isBlank()) {
                        continue;
                    }
                    left = Math.min(left, glyph.x());
                    right = Math.max(right, glyph.endX());
                    top = Math.min(top, glyph.y() - glyph.fontSize() * 0.8);
                    bottom = Math.max(bottom, glyph.y() + glyph.fontSize() * 0.2);
                    sizes.merge(Math.round(glyph.fontSize() * 2), 1, Integer::sum);
                }
                for (ImagePlacement image : page.images()) {
                    if (image.width() < model.pageWidth * 0.9) {
                        left = Math.min(left, Math.max(0, image.x()));
                        right = Math.max(right, Math.min(model.pageWidth, image.x() + image.width()));
                    }
                }
            }
            if (left != Double.MAX_VALUE) {
                model.marginLeft = clamp(left, 18, 144);
                model.marginRight = clamp(model.pageWidth - right, 18, 144);
                model.marginTop = clamp(top, 18, 144);
                model.marginBottom = clamp(model.pageHeight - bottom, 18, 144);
            }
            sizes.entrySet().stream().max(Map.Entry.comparingByValue())
                    .ifPresent(e -> bodySize = e.getKey() / 2.0);
        }

        // -- one page ---------------------------------------------------------------------------------------------

        private void convertPage(PageContent page, boolean breakBefore) {
            List<TextLine> lines = TextLayout.lines(page);
            List<TextLine> horizontal = new ArrayList<>();
            List<TextLine> rotated = new ArrayList<>();
            for (TextLine line : lines) {
                (line.horizontal() ? horizontal : rotated).add(line);
            }
            List<Row> rows = rows(horizontal);
            List<Placed> placed = new ArrayList<>();
            textBlocks(rows, horizontal, placed);
            for (TextLine line : rotated) {
                Paragraph p = new Paragraph();
                addRuns(p, line, false);
                p.align = Align.LEFT;
                placed.add(new Placed(p, Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE, line.fontSize()));
                paragraphs++;
            }
            pictures(page, horizontal.isEmpty() && rotated.isEmpty(), placed);

            if (placed.isEmpty()) {
                Paragraph empty = new Paragraph();
                empty.pageBreakBefore = breakBefore;
                model.blocks.add(empty);
                return;
            }
            double previousBottom = model.marginTop;
            double previousBaseline = Double.NaN;
            boolean first = true;
            for (Placed item : placed) {
                Block block = item.block();
                double space;
                if (item.top() == Double.MAX_VALUE) {
                    space = 0;
                } else if (block instanceof Paragraph p && !Double.isNaN(previousBaseline)) {
                    double advance = item.firstSize() * 1.15 * (p.lineFactor > 0 ? p.lineFactor : 1);
                    space = item.firstBaseline() - previousBaseline - advance;
                } else {
                    space = item.top() - previousBottom;
                }
                space = clamp(space, 0, 400);
                if (block instanceof Paragraph p) {
                    p.spaceBefore = space;
                    p.pageBreakBefore = first && breakBefore;
                    model.blocks.add(p);
                } else if (block instanceof Picture picture) {
                    model.blocks.add(new Picture(picture.media(), picture.width(), picture.height(), picture.align(),
                            picture.indentLeft(), space, first && breakBefore));
                } else if (block instanceof Table table) {
                    table.spaceBefore = space;
                    table.pageBreakBefore = first && breakBefore;
                    model.blocks.add(table);
                }
                first = false;
                if (item.bottom() != Double.MAX_VALUE) {
                    previousBottom = item.bottom();
                    previousBaseline = block instanceof Paragraph ? item.bottom() - item.firstSize() * 0.2
                            : Double.NaN;
                }
            }
        }

        /** Consecutive pieces on one baseline (reading order) form a row. */
        private static List<Row> rows(List<TextLine> lines) {
            List<Row> rows = new ArrayList<>();
            List<TextLine> current = null;
            for (TextLine line : lines) {
                if (current != null) {
                    TextLine previous = current.get(current.size() - 1);
                    if (Math.abs(line.baseline() - previous.baseline()) < previous.fontSize() * 0.5
                            && line.x() > previous.endX()) {
                        current.add(line);
                        continue;
                    }
                }
                current = new ArrayList<>();
                current.add(line);
                rows.add(new Row(current));
            }
            return rows;
        }

        // -- text ---------------------------------------------------------------------------------------------------

        private void textBlocks(List<Row> rows, List<TextLine> all, List<Placed> out) {
            int i = 0;
            while (i < rows.size()) {
                Row row = rows.get(i);
                if (row.pieces().size() >= 2) {
                    int end = tableEnd(rows, i);
                    long multi = rows.subList(i, end).stream().filter(r -> r.pieces().size() >= 2).count();
                    if (multi >= 2) {
                        Placed table = table(rows.subList(i, end));
                        if (table != null) {
                            out.add(table);
                            i = end;
                            continue;
                        }
                    }
                    out.add(tabbed(row));
                    i++;
                    continue;
                }
                // Single-piece rows: gather a paragraph.
                List<TextLine> lines = new ArrayList<>();
                lines.add(row.first());
                int j = i + 1;
                while (j < rows.size() && rows.get(j).pieces().size() == 1
                        && continues(lines, rows.get(j).first(), all)) {
                    lines.add(rows.get(j).first());
                    j++;
                }
                out.add(paragraph(lines, all));
                i = j;
            }
        }

        /** Rows after {@code start} that continue a table: close below, multi-piece or wrapped cell text. */
        private static int tableEnd(List<Row> rows, int start) {
            int end = start + 1;
            while (end < rows.size()) {
                Row previous = rows.get(end - 1);
                Row row = rows.get(end);
                double gap = row.top() - previous.bottom();
                double size = Math.max(previous.size(), row.size());
                if (row.pieces().size() >= 2) {
                    if (gap > size * 2.5) {
                        break;
                    }
                } else if (gap > size * 0.6 || row.first().x() <= rows.get(start).first().x() + size) {
                    break; // a wrapped cell sits tight under its row and not in the first column
                }
                end++;
            }
            // Do not end on wrapped single rows that might be ordinary text.
            while (end > start + 1 && rows.get(end - 1).pieces().size() == 1) {
                end--;
            }
            return end;
        }

        private Placed table(List<Row> rows) {
            // Column intervals from the multi-piece rows.
            List<double[]> spans = new ArrayList<>();
            for (Row row : rows) {
                if (row.pieces().size() >= 2) {
                    for (TextLine piece : row.pieces()) {
                        spans.add(new double[]{piece.x(), piece.endX()});
                    }
                }
            }
            spans.sort(Comparator.comparingDouble(a -> a[0]));
            double size = rows.get(0).size();
            List<double[]> columns = new ArrayList<>();
            for (double[] span : spans) {
                double[] last = columns.isEmpty() ? null : columns.get(columns.size() - 1);
                if (last != null && span[0] <= last[1] + size * 0.5) {
                    last[1] = Math.max(last[1], span[1]);
                } else {
                    columns.add(new double[]{span[0], span[1]});
                }
            }
            if (columns.size() < 2 || columns.size() > 20) {
                return null;
            }
            Table table = new Table();
            double cellPad = 5.4;
            double tableLeft = columns.get(0)[0] - cellPad;
            for (int c = 0; c < columns.size(); c++) {
                double start = c == 0 ? tableLeft : columns.get(c)[0] - cellPad;
                double end = c + 1 < columns.size() ? columns.get(c + 1)[0] - cellPad : columns.get(c)[1] + cellPad + size;
                table.columnWidths.add(Math.max(18, end - start));
            }
            double contentWidth = model.pageWidth - model.marginLeft - model.marginRight;
            double total = table.columnWidths.stream().mapToDouble(Double::doubleValue).sum();
            if (total > contentWidth) {
                double scale = contentWidth / total;
                table.columnWidths.replaceAll(w -> w * scale);
                tableLeft = model.marginLeft;
            }
            table.indentLeft = Math.max(0, tableLeft - model.marginLeft + cellPad);
            List<Paragraph> currentRow = null;
            for (Row row : rows) {
                if (row.pieces().size() >= 2 || currentRow == null) {
                    currentRow = new ArrayList<>();
                    for (int c = 0; c < columns.size(); c++) {
                        currentRow.add(null);
                    }
                    table.rows.add(currentRow);
                    for (TextLine piece : row.pieces()) {
                        int c = column(columns, piece);
                        Paragraph cell = currentRow.get(c);
                        if (cell == null) {
                            cell = new Paragraph();
                            currentRow.set(c, cell);
                            paragraphs++;
                            if (piece.endX() >= columns.get(c)[1] - 1 && piece.x() > columns.get(c)[0] + 2) {
                                cell.align = Align.RIGHT;
                            } else if (Math.abs((piece.x() + piece.endX()) / 2 - (columns.get(c)[0] + columns.get(c)[1]) / 2) < 1.5
                                    && piece.x() > columns.get(c)[0] + 2) {
                                cell.align = Align.CENTER;
                            }
                        } else {
                            appendSeparator(cell, " ");
                        }
                        addRuns(cell, piece, false);
                    }
                } else {
                    // A wrapped line of one cell.
                    TextLine piece = row.first();
                    int c = column(columns, piece);
                    Paragraph cell = currentRow.get(c);
                    if (cell == null) {
                        cell = new Paragraph();
                        currentRow.set(c, cell);
                        paragraphs++;
                    } else {
                        joinLine(cell);
                    }
                    addRuns(cell, piece, true);
                }
            }
            tables++;
            Row first = rows.get(0);
            return new Placed(table, first.top(), rows.get(rows.size() - 1).bottom(), first.baseline(), first.size());
        }

        private static int column(List<double[]> columns, TextLine piece) {
            double center = (piece.x() + piece.endX()) / 2;
            int best = 0;
            double bestDistance = Double.MAX_VALUE;
            for (int c = 0; c < columns.size(); c++) {
                double[] column = columns.get(c);
                double distance = center < column[0] ? column[0] - center : center > column[1] ? center - column[1] : 0;
                if (piece.x() >= column[0] - 1 && piece.x() <= column[1]) {
                    distance = Math.min(distance, 0);
                }
                if (distance < bestDistance) {
                    bestDistance = distance;
                    best = c;
                }
            }
            return best;
        }

        /** A row of separate pieces outside a table: one paragraph with tab stops at the pieces. */
        private Placed tabbed(Row row) {
            Paragraph p = new Paragraph();
            TextLine first = row.first();
            p.indentLeft = Math.max(0, first.x() - model.marginLeft);
            for (int k = 0; k < row.pieces().size(); k++) {
                TextLine piece = row.pieces().get(k);
                if (k > 0) {
                    p.tabStops.add(Math.max(0, piece.x() - model.marginLeft));
                    p.runs.add(DocxModel.Run.tabRun());
                }
                addRuns(p, piece, false);
            }
            paragraphs++;
            return new Placed(p, row.top(), row.bottom(), row.baseline(), row.size());
        }

        /** Whether {@code next} continues the paragraph made of {@code lines}. */
        private boolean continues(List<TextLine> lines, TextLine next, List<TextLine> all) {
            TextLine previous = lines.get(lines.size() - 1);
            double size = previous.fontSize();
            if (Math.abs(next.fontSize() - size) > Math.max(0.6, size * 0.1)) {
                return false;
            }
            double pitch = next.baseline() - previous.baseline();
            if (pitch <= size * 0.5 || pitch > size * 1.75) {
                return false;
            }
            if (lines.size() >= 2) {
                double established = previous.baseline() - lines.get(lines.size() - 2).baseline();
                if (Math.abs(pitch - established) > size * 0.25) {
                    return false;
                }
            }
            if (BULLET.matcher(next.text()).find()) {
                return false;
            }
            if (allBold(previous) != allBold(next)) {
                return false;
            }
            double bodyLeft = lines.size() >= 2 ? lines.get(1).x() : previous.x();
            boolean leftOk = Math.abs(next.x() - bodyLeft) <= size
                    || lines.size() == 1 && next.x() < previous.x() && previous.x() - next.x() <= size * 4
                    || lines.size() == 1 && BULLET.matcher(previous.text()).find()
                    && next.x() > previous.x() && next.x() - previous.x() <= size * 3;
            boolean centered = Math.abs((next.x() + next.endX()) / 2 - (previous.x() + previous.endX()) / 2) < 2
                    && Math.abs(next.x() - previous.x()) > 2;
            if (!leftOk && !centered) {
                return false;
            }
            // The previous line must have been wrapped: the next line's first word would not have fitted after it.
            double right = columnRight(previous, all);
            String text = next.text().strip();
            int space = text.indexOf(' ');
            String word = space < 0 ? text : text.substring(0, space);
            double wordWidth = next.width() * word.length() / Math.max(1, text.length());
            if (centered && !leftOk) {
                return previous.endX() + size * 0.3 + wordWidth > right - (previous.x() - columnLeft(previous, all));
            }
            return previous.endX() + size * 0.3 + wordWidth > right;
        }

        private static boolean allBold(TextLine line) {
            for (TextSpan span : line.spans()) {
                if (!span.text().isBlank() && !span.font().bold()) {
                    return false;
                }
            }
            return true;
        }

        /**
         * Right edge of the column a line sits in: the furthest right of the nearby lines (a few lines above and
         * below) that overlap it horizontally, so that paragraphs with their own right indent are measured alone.
         */
        private static double columnRight(TextLine line, List<TextLine> all) {
            double right = line.endX();
            for (TextLine other : all) {
                if (near(line, other) && other.x() < line.endX() && other.endX() > line.x()
                        && other.fontSize() <= line.fontSize() * 1.3) {
                    right = Math.max(right, other.endX());
                }
            }
            return right;
        }

        private static double columnLeft(TextLine line, List<TextLine> all) {
            double left = line.x();
            for (TextLine other : all) {
                if (near(line, other) && other.x() < line.endX() && other.endX() > line.x()
                        && other.fontSize() <= line.fontSize() * 1.3) {
                    left = Math.min(left, other.x());
                }
            }
            return left;
        }

        private static boolean near(TextLine line, TextLine other) {
            return Math.abs(other.baseline() - line.baseline()) <= line.fontSize() * 4.5;
        }

        private Placed paragraph(List<TextLine> lines, List<TextLine> all) {
            Paragraph p = new Paragraph();
            TextLine first = lines.get(0);
            double size = lines.stream().mapToDouble(TextLine::fontSize).max().orElse(bodySize);
            for (int k = 0; k < lines.size(); k++) {
                if (k > 0) {
                    joinLine(p);
                }
                addRuns(p, lines.get(k), k > 0);
            }
            double contentLeft = model.marginLeft;
            double contentRight = model.pageWidth - model.marginRight;
            double contentWidth = contentRight - contentLeft;
            if (lines.size() >= 2) {
                double[] lefts = lines.subList(1, lines.size()).stream().mapToDouble(TextLine::x).toArray();
                double[] rights = lines.subList(0, lines.size() - 1).stream().mapToDouble(TextLine::endX).toArray();
                double[] centers = lines.stream().mapToDouble(l -> (l.x() + l.endX()) / 2).toArray();
                boolean leftAligned = spread(lefts) <= 1.5;
                boolean rightAligned = spread(rights) <= 1.5;
                boolean centerAligned = spread(centers) <= 2;
                double body = lefts[0];
                boolean allLeft = leftAligned && Math.abs(first.x() - body) <= size * 4;
                if (!allLeft && centerAligned) {
                    p.align = Align.CENTER;
                } else if (!leftAligned && rightAligned
                        && Math.abs(lines.get(lines.size() - 1).endX() - rights[0]) <= 1.5) {
                    p.align = Align.RIGHT;
                } else if (lines.size() >= 3 && leftAligned && rightAligned) {
                    p.align = Align.BOTH;
                } else if (lines.size() == 2 && centerAligned && Math.abs(first.x() - body) > 2
                        && first.x() - contentLeft > contentWidth * 0.08) {
                    p.align = Align.CENTER;
                }
                if (p.align == Align.LEFT || p.align == Align.BOTH) {
                    p.indentLeft = Math.max(0, body - contentLeft);
                    p.firstLine = first.x() - body;
                    if (p.indentLeft + p.firstLine < 0) {
                        p.firstLine = -p.indentLeft;
                    }
                }
                double[] pitches = new double[lines.size() - 1];
                for (int k = 1; k < lines.size(); k++) {
                    pitches[k - 1] = lines.get(k).baseline() - lines.get(k - 1).baseline();
                }
                Arrays.sort(pitches);
                double factor = pitches[pitches.length / 2] / (size * 1.15);
                p.lineFactor = Math.abs(factor - 1) < 0.06 ? 0 : clamp(factor, 0.8, 3);
            } else {
                double center = (first.x() + first.endX()) / 2;
                double pageCenter = (contentLeft + contentRight) / 2;
                if (Math.abs(center - pageCenter) < model.pageWidth * 0.02
                        && first.x() - contentLeft > contentWidth * 0.08) {
                    p.align = Align.CENTER;
                } else if (Math.abs(first.endX() - contentRight) < model.pageWidth * 0.02
                        && first.x() - contentLeft > contentWidth * 0.3) {
                    p.align = Align.RIGHT;
                } else {
                    p.indentLeft = Math.max(0, first.x() - contentLeft);
                }
            }
            int chars = lines.stream().mapToInt(l -> l.text().length()).sum();
            if (lines.size() <= 2 && chars <= 200) {
                if (size >= bodySize * 1.5) {
                    p.headingLevel = 1;
                } else if (size >= bodySize * 1.2 && allBold(first)) {
                    p.headingLevel = 2;
                }
            }
            paragraphs++;
            TextLine last = lines.get(lines.size() - 1);
            double top = lines.stream().mapToDouble(TextLine::top).min().orElse(first.top());
            return new Placed(p, top, last.bottom(), first.baseline(), first.fontSize());
        }

        /** Joins the next line: undoes a hyphen at a line break, else adds a space. */
        private static void joinLine(Paragraph p) {
            if (p.runs.isEmpty()) {
                return;
            }
            DocxModel.Run last = p.runs.get(p.runs.size() - 1);
            String text = last.text();
            if (text.endsWith(" ")) {
                return;
            }
            if (text.length() >= 2 && text.endsWith("-") && Character.isLetter(text.charAt(text.length() - 2))) {
                p.runs.set(p.runs.size() - 1, withText(last, text.substring(0, text.length() - 1) + "\u0000"));
                return; // marker: the next run starts without a space if it begins in lower case
            }
            appendSeparator(p, " ");
        }

        private static void appendSeparator(Paragraph p, String separator) {
            if (p.runs.isEmpty()) {
                return;
            }
            DocxModel.Run last = p.runs.get(p.runs.size() - 1);
            if (!last.tab()) {
                p.runs.set(p.runs.size() - 1, withText(last, last.text() + separator));
            }
        }

        private static DocxModel.Run withText(DocxModel.Run run, String text) {
            return new DocxModel.Run(text, run.font(), run.size(), run.bold(), run.italic(), run.rgb(), false);
        }

        private static void addRuns(Paragraph p, TextLine line, boolean continuation) {
            boolean firstSpan = true;
            for (TextSpan span : line.spans()) {
                String text = span.text();
                if (firstSpan && continuation) {
                    text = text.stripLeading();
                }
                if (firstSpan && !p.runs.isEmpty()) {
                    DocxModel.Run last = p.runs.get(p.runs.size() - 1);
                    if (last.text().endsWith("\u0000")) {
                        String head = last.text().substring(0, last.text().length() - 1);
                        boolean lower = !text.isEmpty() && Character.isLowerCase(text.codePointAt(0));
                        p.runs.set(p.runs.size() - 1, withText(last, lower ? head : head + "- "));
                    }
                }
                firstSpan = false;
                if (text.isEmpty()) {
                    continue;
                }
                double size = Math.round(span.fontSize() * 2) / 2.0;
                DocxModel.Run run = new DocxModel.Run(text, span.font().family(), size, span.font().bold(),
                        span.font().italic(), span.rgb() & 0xFFFFFF, false);
                if (!p.runs.isEmpty()) {
                    DocxModel.Run last = p.runs.get(p.runs.size() - 1);
                    if (!last.tab() && Objects.equals(last.font(), run.font()) && last.size() == run.size()
                            && last.bold() == run.bold() && last.italic() == run.italic() && last.rgb() == run.rgb()) {
                        p.runs.set(p.runs.size() - 1, withText(last, last.text() + text));
                        continue;
                    }
                }
                p.runs.add(run);
            }
            if (p.markSize == 0) {
                p.markSize = Math.round(line.fontSize() * 2) / 2.0;
            }
        }

        // -- pictures -----------------------------------------------------------------------------------------------

        private void pictures(PageContent page, boolean noText, List<Placed> placed) {
            double pageArea = page.width() * page.height();
            double contentWidth = model.pageWidth - model.marginLeft - model.marginRight;
            double contentHeight = model.pageHeight - model.marginTop - model.marginBottom;
            boolean ocrPage = !page.glyphs().isEmpty() && page.glyphs().stream().allMatch(TextGlyph::invisible);
            boolean countedScan = false;
            for (ImagePlacement image : page.images()) {
                if (images >= MAX_IMAGES) {
                    return;
                }
                double x = Math.max(0, image.x());
                double y = Math.max(0, image.y());
                double w = Math.min(page.width(), image.x() + image.width()) - x;
                double h = Math.min(page.height(), image.y() + image.height()) - y;
                if (w < 4 || h < 4) {
                    continue;
                }
                boolean fullPage = w * h > pageArea * 0.5;
                if (fullPage && ocrPage) {
                    continue; // the invisible OCR text stands in for the scan
                }
                Integer media = media(image, w, h);
                if (media == null) {
                    continue;
                }
                if (fullPage && noText && !countedScan) {
                    scanned++;
                    countedScan = true;
                }
                double scale = Math.min(1, Math.min(contentWidth / w, contentHeight / h));
                double width = w * scale;
                double height = h * scale;
                Align align = Align.LEFT;
                double indent = Math.max(0, Math.min(x - model.marginLeft, contentWidth - width));
                double center = x + w / 2;
                if (Math.abs(center - model.pageWidth / 2) < model.pageWidth * 0.05 && indent > 2) {
                    align = Align.CENTER;
                    indent = 0;
                }
                Picture picture = new Picture(media, width, height, align, indent, 0, false);
                images++;
                insertByTop(placed, new Placed(picture, y, y + height, Double.NaN, 0));
            }
        }

        private static void insertByTop(List<Placed> placed, Placed item) {
            for (int k = 0; k < placed.size(); k++) {
                if (placed.get(k).top() >= item.top() - 1) {
                    placed.add(k, item);
                    return;
                }
            }
            placed.add(item);
        }

        private Integer media(ImagePlacement placement, double width, double height) {
            if (placement.reference() != null) {
                Integer known = mediaByReference.get(placement.reference());
                if (known != null) {
                    return known;
                }
            }
            DecodedImage decoded;
            try {
                decoded = decoder.decode(placement);
            } catch (PdfReadLimitExceededException e) {
                throw e;
            } catch (RuntimeException e) {
                return null;
            }
            if (decoded == null) {
                return null;
            }
            Media media = encode(decoded, width, height);
            model.media.add(media);
            int index = model.media.size() - 1;
            if (placement.reference() != null) {
                mediaByReference.put(placement.reference(), index);
            }
            return index;
        }

        private static Media encode(DecodedImage decoded, double width, double height) {
            BufferedImage image = decoded.image();
            int maxW = (int) Math.ceil(width / 72 * IMAGE_DPI);
            int maxH = (int) Math.ceil(height / 72 * IMAGE_DPI);
            boolean tooLarge = image.getWidth() > maxW * 1.3 && image.getHeight() > maxH * 1.3;
            if (decoded.jpeg() != null && !decoded.alpha() && !tooLarge) {
                return new Media(decoded.jpeg(), true, image.getWidth(), image.getHeight());
            }
            if (tooLarge) {
                double scale = Math.min((double) maxW / image.getWidth(), (double) maxH / image.getHeight());
                image = resize(image, Math.max(1, (int) Math.round(image.getWidth() * scale)),
                        Math.max(1, (int) Math.round(image.getHeight() * scale)), decoded.alpha());
            }
            try {
                if (!decoded.alpha() && (decoded.jpeg() != null || photographic(image))) {
                    return new Media(jpeg(image, 0.85f), true, image.getWidth(), image.getHeight());
                }
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                ImageIO.write(image, "png", out);
                return new Media(out.toByteArray(), false, image.getWidth(), image.getHeight());
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        }
    }

    // -- helpers ---------------------------------------------------------------------------------------------------

    static double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    private static double spread(double[] values) {
        double min = Double.MAX_VALUE;
        double max = -Double.MAX_VALUE;
        for (double value : values) {
            min = Math.min(min, value);
            max = Math.max(max, value);
        }
        return values.length == 0 ? 0 : max - min;
    }

    /** PDF text string: UTF-16 with a byte order mark, UTF-8 with one, else PDFDocEncoding (Latin-1 is close). */
    static String decodeText(byte[] bytes) {
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        return new String(bytes, StandardCharsets.ISO_8859_1);
    }

    static boolean photographic(BufferedImage image) {
        int w = image.getWidth();
        int h = image.getHeight();
        if ((long) w * h < 4096) {
            return false;
        }
        int stepX = Math.max(1, w / 64);
        int stepY = Math.max(1, h / 64);
        Set<Integer> colours = new HashSet<>();
        int samples = 0;
        for (int y = 0; y < h; y += stepY) {
            for (int x = 0; x < w; x += stepX) {
                colours.add(image.getRGB(x, y) & 0xFFFFFF);
                samples++;
            }
        }
        return colours.size() > Math.max(256, samples / 4);
    }

    static BufferedImage resize(BufferedImage source, int width, int height, boolean alpha) {
        BufferedImage out = new BufferedImage(width, height, alpha ? BufferedImage.TYPE_INT_ARGB : BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(source, 0, 0, width, height, null);
        g.dispose();
        return out;
    }

    static byte[] jpeg(BufferedImage image, float quality) throws IOException {
        BufferedImage rgb = image;
        if (image.getType() != BufferedImage.TYPE_INT_RGB) {
            rgb = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = rgb.createGraphics();
            g.drawImage(image, 0, 0, null);
            g.dispose();
        }
        ImageWriter writer = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (ByteArrayOutputStream bytes = new ByteArrayOutputStream();
             ImageOutputStream out = ImageIO.createImageOutputStream(bytes)) {
            writer.setOutput(out);
            ImageWriteParam param = writer.getDefaultWriteParam();
            param.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            param.setCompressionQuality(quality);
            writer.write(null, new IIOImage(rgb, null, null), param);
            out.flush();
            return bytes.toByteArray();
        } finally {
            writer.dispose();
        }
    }
}
