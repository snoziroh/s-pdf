package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.poi.xwpf.usermodel.XWPFPicture;
import org.apache.poi.xwpf.usermodel.IRunElement;
import org.apache.poi.xwpf.usermodel.XWPFSDT;
import org.apache.xmlbeans.XmlCursor;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTbl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTR;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderMetadata;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.FiscaPdfMakerException;
import vn.fisca.pdfmaker.api.exception.RenderException;
import vn.fisca.pdfmaker.api.exception.UnsupportedFormatException;
import vn.fisca.pdfmaker.input.format.DefaultFormatDetector;
import vn.fisca.pdfmaker.input.format.FormatDetector;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;

/**
 * Default in-process implementation of the public document renderer.
 *
 * <p>The current vertical slice supports DOCX text, page geometry, explicit
 * breaks and direct run formatting.</p>
 */
public final class DefaultDocumentRenderer implements DocumentRenderer {

    private static final float DEFAULT_FONT_SIZE = 11.0f;
    private static final float DEFAULT_LINE_HEIGHT = 18.0f;
    private static final float PARAGRAPH_GAP = 6.0f;

    static final String MISSING_GLYPH_WARNING_CODE =
            "DOCX_MISSING_GLYPHS_REPLACED";

    private static final SectionSpec DEFAULT_SECTION =
            new SectionSpec(
                    595.35f,
                    841.95f,
                    56.7f,
                    56.7f,
                    56.7f,
                    56.7f,
                    36.0f,
                    36.0f,
                    DocxHeaderFooterResolver
                            .PageDecoration
                            .empty(),
                    null
            );

    private static final TextStyle DEFAULT_TEXT_STYLE =
            new TextStyle(
                    FontFace.REGULAR,
                    DEFAULT_FONT_SIZE,
                    RgbColor.BLACK
            );

    private final NotoSansFontSet fontSet;
    private final FormatDetector formatDetector;

    /**
     * Creates a backward-compatible renderer using one font face.
     *
     * <p>This constructor keeps CODE-01 callers working. Callers that need
     * bold and italic output should use {@link NotoSansFontSet}.</p>
     *
     * @param fontPath path to an embeddable font
     * @throws IOException when the font cannot be read
     */
    public DefaultDocumentRenderer(Path fontPath)
            throws IOException {
        this(Files.readAllBytes(Objects.requireNonNull(
                fontPath,
                "fontPath must not be null"
        )));
    }

    /**
     * Creates a backward-compatible renderer using one font face.
     *
     * @param fontBytes embeddable font bytes
     */
    public DefaultDocumentRenderer(byte[] fontBytes) {
        this(NotoSansFontSet.regularOnly(fontBytes));
    }

    /**
     * Creates a renderer with regular, bold, italic and bold-italic faces.
     *
     * @param fontSet Noto Sans font set
     */
    public DefaultDocumentRenderer(NotoSansFontSet fontSet) {
        this.fontSet = Objects.requireNonNull(
                fontSet,
                "fontSet must not be null"
        );
        this.formatDetector = new DefaultFormatDetector();
    }

    @Override
    public RenderResult render(RenderRequest request)
            throws FiscaPdfMakerException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        InputDocument input = request.inputDocument();
        byte[] content = input.content();

        DocumentFormat detected = formatDetector.detect(
                content,
                input.fileName().orElse(null)
        );

        if (detected != DocumentFormat.DOCX) {
            throw new UnsupportedFormatException(
                    "Only DOCX input is supported by this renderer slice; "
                            + "detected " + detected
            );
        }

        if (request.documentFormat() != DocumentFormat.AUTO
                && request.documentFormat() != detected) {
            throw new UnsupportedFormatException(
                    "Requested input format "
                            + request.documentFormat()
                            + " does not match detected format "
                            + detected
            );
        }

        if (request.outputFormat() != OutputFormat.PDF) {
            throw new UnsupportedFormatException(
                    "Only PDF output is supported"
            );
        }

        RenderedPdf rendered = renderDocx(content);

        if (request.options().failOnWarnings()
                && !rendered.warnings().isEmpty()) {
            throw new RenderException(
                    strictModeFailureMessage(
                            rendered.warnings()
                    )
            );
        }

        return new RenderResult(
                rendered.bytes(),
                OutputFormat.PDF,
                new RenderMetadata(
                        DocumentFormat.DOCX,
                        OutputFormat.PDF,
                        rendered.pageCount()
                ),
                rendered.warnings()
        );
    }

    private String strictModeFailureMessage(
            List<RenderWarning> warnings
    ) {
        StringBuilder message =
                new StringBuilder(
                        "Rendering rejected because "
                                + "failOnWarnings is enabled and "
                )
                        .append(warnings.size())
                        .append(" warning(s) were produced: ");

        for (int index = 0;
             index < warnings.size();
             index++) {
            RenderWarning warning =
                    warnings.get(index);

            if (index > 0) {
                message.append("; ");
            }

            message.append(warning.code())
                    .append(" - ")
                    .append(warning.message());
        }

        return message.toString();
    }

    private RenderedPdf renderDocx(byte[] content)
            throws FiscaPdfMakerException {
        try (XWPFDocument source = new XWPFDocument(
                new ByteArrayInputStream(content)
        );
             PDDocument output = new PDDocument()) {

            PdfFonts fonts = loadFonts(output);
            List<XWPFParagraph> paragraphs =
                    source.getParagraphs();

            DocxRunStyleResolver styleResolver =
                    new DocxRunStyleResolver(source);

            DocxParagraphStyleResolver paragraphStyleResolver =
                    new DocxParagraphStyleResolver(source);

            DocxListLabelResolver listLabelResolver =
                    new DocxListLabelResolver();

            DocxUnsupportedFeatureDetector unsupportedFeatureDetector =
                    new DocxUnsupportedFeatureDetector();

            unsupportedFeatureDetector
                    .inspectHeadersAndFooters(source);

            unsupportedFeatureDetector
                    .inspectSections(source);

            boolean evenAndOddHeaders =
                    DocxHeaderFooterResolver
                            .evenAndOddHeaders(source);

            DocxHeaderFooterResolver headerFooterResolver =
                    new DocxHeaderFooterResolver(source);

            SectionSpec initialSection =
                    paragraphs.isEmpty()
                            ? DEFAULT_SECTION
                            : sectionForParagraph(
                            paragraphs,
                            0,
                            source,
                            headerFooterResolver
                    );

            Set<Integer> missingGlyphs = new TreeSet<>();

            try (PdfTextWriter writer =
                         new PdfTextWriter(
                                 output,
                                 fonts,
                                 initialSection,
                                 evenAndOddHeaders,
                                 missingGlyphs
                         )) {
                int paragraphIndex = 0;
                int tableIndex = 0;
                int contentControlIndex = 0;

                for (IBodyElement bodyElement
                        : source.getBodyElements()) {
                    if (bodyElement
                            instanceof XWPFParagraph paragraph) {
                        SectionSpec paragraphSection =
                                sectionForParagraph(
                                        paragraphs,
                                        paragraphIndex,
                                        source,
                                        headerFooterResolver
                                );

                        if (hasPageBreakBefore(paragraph)) {
                            writer.newPage(
                                    paragraphSection
                            );
                        }

                        unsupportedFeatureDetector
                                .inspectBodyParagraph(
                                        paragraph,
                                        paragraphIndex
                                );

                        writeParagraph(
                                writer,
                                paragraph,
                                styleResolver,
                                paragraphStyleResolver,
                                listLabelResolver
                        );

                        SectionSpec endingSection =
                                paragraphSection(
                                        paragraph,
                                        headerFooterResolver
                                );

                        if (endingSection != null
                                && paragraphIndex + 1
                                < paragraphs.size()) {
                            writer.startSection(
                                    sectionForParagraph(
                                            paragraphs,
                                            paragraphIndex + 1,
                                            source,
                                            headerFooterResolver
                                    )
                            );
                        }

                        paragraphIndex++;
                        continue;
                    }

                    if (bodyElement
                            instanceof XWPFTable table) {
                        unsupportedFeatureDetector
                                .inspectBodyTable(
                                        table,
                                        tableIndex
                                );

                        writeTable(
                                writer,
                                table,
                                styleResolver,
                                paragraphStyleResolver,
                                listLabelResolver
                        );

                        tableIndex++;
                        continue;
                    }

                    if (bodyElement instanceof XWPFSDT) {
                        /*
                         * XWPFSDT does not expose its CTSdtBlock. POI creates
                         * body XWPFSDT elements in the same order as the
                         * direct w:sdt children of w:body.
                         */
                        if (contentControlIndex
                                < source.getDocument()
                                .getBody()
                                .sizeOfSdtArray()) {
                            CTSdtBlock contentControl =
                                    source.getDocument()
                                            .getBody()
                                            .getSdtArray(
                                                    contentControlIndex
                                            );

                            unsupportedFeatureDetector
                                    .inspectBodyContentControl(
                                            contentControl,
                                            contentControlIndex
                                    );

                            writeBlockContentControl(
                                    writer,
                                    contentControl,
                                    source,
                                    styleResolver,
                                    paragraphStyleResolver,
                                    listLabelResolver
                            );
                        }

                        contentControlIndex++;
                    }
                }
            }

            ByteArrayOutputStream bytes =
                    new ByteArrayOutputStream();

            output.save(bytes);

            List<RenderWarning> warnings =
                    new ArrayList<>(
                            unsupportedFeatureDetector.warnings()
                    );

            if (!missingGlyphs.isEmpty()) {
                warnings.add(missingGlyphWarning(missingGlyphs));
            }

            return new RenderedPdf(
                    bytes.toByteArray(),
                    output.getNumberOfPages(),
                    warnings
            );
        } catch (IOException | RuntimeException exception) {
            throw new RenderException(
                    "Could not render DOCX as PDF",
                    exception
            );
        }
    }

    private RenderWarning missingGlyphWarning(
            Set<Integer> missingGlyphs
    ) {
        StringBuilder codePoints = new StringBuilder();

        for (int codePoint : missingGlyphs) {
            if (!codePoints.isEmpty()) {
                codePoints.append(", ");
            }

            codePoints.append(String.format(
                    "U+%04X",
                    codePoint
            ));
        }

        return new RenderWarning(
                MISSING_GLYPH_WARNING_CODE,
                "DOCX text contains "
                        + missingGlyphs.size()
                        + " character(s) without a glyph in the "
                        + "embedded Noto Sans fonts ("
                        + codePoints
                        + "); they are rendered as '?'"
        );
    }

    private PdfFonts loadFonts(PDDocument document)
            throws IOException {
        return new PdfFonts(
                loadFont(document, fontSet.regular()),
                loadFont(document, fontSet.bold()),
                loadFont(document, fontSet.italic()),
                loadFont(document, fontSet.boldItalic())
        );
    }

    private PDType0Font loadFont(
            PDDocument document,
            byte[] fontBytes
    ) throws IOException {
        return PDType0Font.load(
                document,
                new ByteArrayInputStream(fontBytes),
                true
        );
    }

    private void writeParagraph(
            PdfTextWriter writer,
            XWPFParagraph paragraph,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) throws IOException {
        List<RunToken> tokens =
                paragraphTokens(
                        paragraph,
                        styleResolver
                );

        String listLabel =
                listLabelResolver.nextLabel(paragraph);

        if (listLabel != null
                && !listLabel.isBlank()) {
            TextStyle labelStyle =
                    tokens.isEmpty()
                            ? DEFAULT_TEXT_STYLE
                            : tokens.getFirst().style();

            List<RunToken> labeledTokens =
                    new ArrayList<>(
                            tokens.size() + 1
                    );

            labeledTokens.add(
                    RunToken.text(
                            listLabel + " ",
                            labelStyle
                    )
            );

            labeledTokens.addAll(tokens);

            tokens = List.copyOf(labeledTokens);
        }

        DocxParagraphStyleResolver.ResolvedParagraphStyle
                paragraphStyle =
                paragraphStyleResolver.resolve(paragraph);

        writer.beginParagraph(
                tokens,
                paragraphStyle
        );

        if (tokens.isEmpty()) {
            writer.blankParagraph(
                    paragraphStyle
            );
            return;
        }

        for (RunToken token : tokens) {
            switch (token.kind()) {
                case TEXT -> writer.writeText(
                        token.text(),
                        token.style()
                );

                case LINE_BREAK ->
                        writer.lineBreak();

                case PAGE_BREAK ->
                        writer.newPage(writer.section());

                case IMAGE ->
                        writer.writeImage(
                                token.image()
                        );
            }
        }

        writer.endParagraph(
                paragraphStyle.spacingAfter()
        );
    }

    private void writeBlockContentControl(
            PdfTextWriter writer,
            CTSdtBlock contentControl,
            XWPFDocument source,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) throws IOException {
        if (!contentControl.isSetSdtContent()) {
            return;
        }

        List<XmlObject> children =
                new ArrayList<>();

        try (XmlCursor cursor =
                     contentControl
                             .getSdtContent()
                             .newCursor()) {
            cursor.selectPath("./*");

            while (cursor.toNextSelection()) {
                children.add(cursor.getObject());
            }
        }

        for (XmlObject child : children) {
            if (child instanceof CTP ctParagraph) {
                XWPFParagraph paragraph =
                        new XWPFParagraph(
                                ctParagraph,
                                source
                        );

                if (hasPageBreakBefore(paragraph)) {
                    writer.newPage(
                            writer.section()
                    );
                }

                writeParagraph(
                        writer,
                        paragraph,
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                );
            } else if (child instanceof CTTbl ctTable) {
                writeTable(
                        writer,
                        new XWPFTable(
                                ctTable,
                                source
                        ),
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                );
            } else if (child
                    instanceof CTSdtBlock nestedContentControl) {
                writeBlockContentControl(
                        writer,
                        nestedContentControl,
                        source,
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                );
            }
        }
    }

    private void writeTable(
            PdfTextWriter writer,
            XWPFTable table,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) throws IOException {
        DocxTableGeometryResolver geometry =
                new DocxTableGeometryResolver(table);

        List<XWPFTableRow> tableRows = table.getRows();
        List<List<CellPlacement>> placements =
                new ArrayList<>();

        int columnCount = 0;

        for (XWPFTableRow row : tableRows) {
            List<CellPlacement> rowPlacements =
                    cellPlacements(
                            row,
                            geometry.gridBefore(row)
                    );

            for (CellPlacement placement : rowPlacements) {
                columnCount = Math.max(
                        columnCount,
                        placement.gridColumn()
                                + placement.columnSpan()
                );
            }

            placements.add(rowPlacements);
        }

        List<Float> gridWidths =
                geometry.gridColumnWidths();

        columnCount = Math.max(
                columnCount,
                gridWidths.size()
        );

        if (columnCount == 0) {
            writer.writeTableGap();
            return;
        }

        List<TableRowSpec> rows = new ArrayList<>();

        for (int rowIndex = 0;
             rowIndex < tableRows.size();
             rowIndex++) {
            List<TableCellSpec> cells =
                    new ArrayList<>();

            for (CellPlacement placement
                    : placements.get(rowIndex)) {
                boolean mergesDown =
                        rowIndex + 1 < placements.size()
                                && continuesAt(
                                placements.get(rowIndex + 1),
                                placement.gridColumn()
                        );

                cells.add(tableCell(
                        placement,
                        geometry,
                        rowIndex == 0,
                        rowIndex + 1 == tableRows.size(),
                        placement.gridColumn()
                                + placement.columnSpan()
                                >= columnCount,
                        mergesDown,
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                ));
            }

            rows.add(new TableRowSpec(
                    cells,
                    geometry.rowHeight(
                            tableRows.get(rowIndex)
                    )
            ));
        }

        float[] preferredWidths = null;

        if (gridWidths.size() == columnCount) {
            preferredWidths = new float[columnCount];

            for (int index = 0;
                 index < columnCount;
                 index++) {
                preferredWidths[index] =
                        gridWidths.get(index);
            }
        }

        writer.writeTable(
                rows,
                columnCount,
                preferredWidths
        );
    }

    /**
     * Places the cells of a row on the table grid, collapsing legacy
     * horizontal merges into one cell with a column span.
     */
    private List<CellPlacement> cellPlacements(
            XWPFTableRow row,
            int gridBefore
    ) {
        List<CellPlacement> result =
                new ArrayList<>();

        List<XWPFTableCell> cells =
                row.getTableCells();

        int gridColumn = gridBefore;

        for (int index = 0;
             index < cells.size();
             index++) {
            XWPFTableCell cell =
                    cells.get(index);

            int columnSpan =
                    gridSpan(cell);

            if (isHorizontalContinuation(cell)) {
                gridColumn += columnSpan;
                continue;
            }

            if (isHorizontalRestart(cell)) {
                int continuationIndex =
                        index + 1;

                while (continuationIndex
                        < cells.size()
                        && isHorizontalContinuation(
                        cells.get(continuationIndex)
                )) {
                    columnSpan += gridSpan(
                            cells.get(
                                    continuationIndex
                            )
                    );

                    continuationIndex++;
                }

                index = continuationIndex - 1;
            }

            result.add(new CellPlacement(
                    cell,
                    gridColumn,
                    Math.max(1, columnSpan),
                    isVerticalContinuation(cell)
            ));

            gridColumn += Math.max(1, columnSpan);
        }

        return result;
    }

    private boolean continuesAt(
            List<CellPlacement> nextRow,
            int gridColumn
    ) {
        for (CellPlacement placement : nextRow) {
            if (placement.gridColumn() == gridColumn) {
                return placement.verticalContinuation();
            }
        }

        return false;
    }

    private TableCellSpec tableCell(
            CellPlacement placement,
            DocxTableGeometryResolver geometry,
            boolean firstRow,
            boolean lastRow,
            boolean lastColumn,
            boolean mergesDown,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) {
        XWPFTableCell cell = placement.cell();

        /*
         * A vertically merged area is drawn as one block: no border between
         * the restart cell and its continuation cells, and the continuation
         * content is not rendered.
         */
        CellBorder top = placement.verticalContinuation()
                ? null
                : cellBorder(
                geometry,
                cell,
                "top",
                firstRow ? "top" : "insideH"
        );

        CellBorder bottom = mergesDown
                ? null
                : cellBorder(
                geometry,
                cell,
                "bottom",
                lastRow ? "bottom" : "insideH"
        );

        CellBorder left = cellBorder(
                geometry,
                cell,
                "left",
                placement.gridColumn() == 0
                        ? "left"
                        : "insideV"
        );

        CellBorder right = cellBorder(
                geometry,
                cell,
                "right",
                lastColumn ? "right" : "insideV"
        );

        int[] shading = geometry.shading(cell);

        DocxTableGeometryResolver.CellMargins margins =
                geometry.cellMargins(cell);

        List<CellParagraph> paragraphs =
                placement.verticalContinuation()
                        ? List.of()
                        : cellParagraphs(
                        cell,
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                );

        return new TableCellSpec(
                paragraphs,
                placement.gridColumn(),
                placement.columnSpan(),
                top,
                left,
                bottom,
                right,
                shading == null
                        ? null
                        : new RgbColor(
                        shading[0],
                        shading[1],
                        shading[2]
                ),
                margins.top(),
                margins.left(),
                margins.bottom(),
                margins.right()
        );
    }

    private CellBorder cellBorder(
            DocxTableGeometryResolver geometry,
            XWPFTableCell cell,
            String cellSide,
            String tableSide
    ) {
        DocxTableGeometryResolver.Border border =
                geometry.cellBorder(cell, cellSide);

        if (border == null) {
            border = geometry.tableBorder(tableSide);
        }

        if (border == null || !border.visible()) {
            return null;
        }

        return new CellBorder(
                border.width(),
                new RgbColor(
                        border.red(),
                        border.green(),
                        border.blue()
                )
        );
    }

    private List<CellParagraph> cellParagraphs(
            XWPFTableCell cell,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) {
        List<CellParagraph> result =
                new ArrayList<>();

        for (IBodyElement element
                : cell.getBodyElements()) {
            if (element
                    instanceof XWPFParagraph paragraph) {
                result.add(cellParagraph(
                        paragraph,
                        styleResolver,
                        paragraphStyleResolver,
                        listLabelResolver
                ));
                continue;
            }

            if (element
                    instanceof XWPFTable nestedTable) {
                /*
                 * Nested tables are not drawn as grids yet. Their paragraphs
                 * are flattened in row/cell order and reported as a warning
                 * by DocxUnsupportedFeatureDetector.
                 */
                for (XWPFTableRow nestedRow
                        : nestedTable.getRows()) {
                    for (XWPFTableCell nestedCell
                            : nestedRow.getTableCells()) {
                        result.addAll(cellParagraphs(
                                nestedCell,
                                styleResolver,
                                paragraphStyleResolver,
                                listLabelResolver
                        ));
                    }
                }
                continue;
            }

            if (element
                    instanceof XWPFSDT contentControl) {
                /*
                 * POI's block content text preserves the paragraphs, tables
                 * and nested content controls of a cell content control.
                 */
                String text =
                        contentControl.getContent().getText();

                if (text == null) {
                    continue;
                }

                for (String line : text.split("\\R")) {
                    if (!line.isBlank()) {
                        result.add(new CellParagraph(
                                line,
                                DEFAULT_TEXT_STYLE,
                                DocxParagraphStyleResolver
                                        .ParagraphAlignment
                                        .LEFT
                        ));
                    }
                }
            }
        }

        return result;
    }

    private CellParagraph cellParagraph(
            XWPFParagraph paragraph,
            DocxRunStyleResolver styleResolver,
            DocxParagraphStyleResolver paragraphStyleResolver,
            DocxListLabelResolver listLabelResolver
    ) {
        List<RunToken> tokens =
                paragraphTokens(
                        paragraph,
                        styleResolver
                );

        StringBuilder text = new StringBuilder();

        String listLabel =
                listLabelResolver.nextLabel(paragraph);

        if (listLabel != null
                && !listLabel.isBlank()) {
            text.append(listLabel).append(' ');
        }

        TextStyle style = null;

        for (RunToken token : tokens) {
            switch (token.kind()) {
                case TEXT -> {
                    text.append(token.text());

                    if (style == null
                            && !token.text().isBlank()) {
                        style = token.style();
                    }
                }

                case LINE_BREAK, PAGE_BREAK ->
                        text.append('\n');

                /*
                 * Images inside cells are reported by
                 * DocxUnsupportedFeatureDetector.
                 */
                case IMAGE -> {
                }
            }
        }

        return new CellParagraph(
                text.toString(),
                style == null
                        ? DEFAULT_TEXT_STYLE
                        : style,
                paragraphStyleResolver
                        .resolve(paragraph)
                        .alignment()
        );
    }

    private int gridSpan(
            XWPFTableCell cell
    ) {
        Element cellProperties = firstChild(
                cell.getCTTc().getDomNode(),
                "tcPr"
        );

        Element gridSpan = firstChild(
                cellProperties,
                "gridSpan"
        );

        String value = attribute(
                gridSpan,
                "val"
        );

        if (value == null) {
            return 1;
        }

        try {
            return Math.max(
                    1,
                    Integer.parseInt(value)
            );
        } catch (NumberFormatException ignored) {
            return 1;
        }
    }

    private boolean isHorizontalRestart(
            XWPFTableCell cell
    ) {
        return "restart".equalsIgnoreCase(
                mergeValue(cell, "hMerge")
        );
    }

    private boolean isHorizontalContinuation(
            XWPFTableCell cell
    ) {
        String value =
                mergeValue(cell, "hMerge");

        if (value == null) {
            return false;
        }

        return value.isBlank()
                || "continue".equalsIgnoreCase(value);
    }

    private boolean isVerticalContinuation(
            XWPFTableCell cell
    ) {
        String value =
                mergeValue(cell, "vMerge");

        if (value == null) {
            return false;
        }

        return value.isBlank()
                || "continue".equalsIgnoreCase(value);
    }

    private String mergeValue(
            XWPFTableCell cell,
            String mergeElementName
    ) {
        Element cellProperties = firstChild(
                cell.getCTTc().getDomNode(),
                "tcPr"
        );

        Element merge = firstChild(
                cellProperties,
                mergeElementName
        );

        if (merge == null) {
            return null;
        }

        String value = attribute(
                merge,
                "val"
        );

        /*
         * The empty string is significant here: a merge element without
         * w:val represents a continuation.
         */
        return value == null ? "" : value;
    }

    private List<RunToken> paragraphTokens(
            XWPFParagraph paragraph,
            DocxRunStyleResolver styleResolver
    ) {
        List<RunToken> result = new ArrayList<>();

        int inlineContentControlIndex = 0;

        for (IRunElement runElement
                : paragraph.getIRuns()) {
            if (runElement instanceof XWPFRun run) {
                appendRunTokens(
                        result,
                        paragraph,
                        run,
                        styleResolver
                );
                continue;
            }

            if (!(runElement instanceof XWPFSDT)) {
                continue;
            }

            /*
             * XWPFSDT does not expose its CTSdtRun. POI creates inline
             * XWPFSDT elements in the same order as the direct w:sdt children
             * of w:p, so the n-th XWPFSDT maps to CTP.getSdtArray(n).
             */
            if (inlineContentControlIndex
                    < paragraph.getCTP().sizeOfSdtArray()) {
                CTSdtRun contentControl =
                        paragraph.getCTP().getSdtArray(
                                inlineContentControlIndex
                        );

                if (contentControl.isSetSdtContent()) {
                    for (CTR contentRun
                            : contentControl
                            .getSdtContent()
                            .getRList()) {
                        appendRunTokens(
                                result,
                                paragraph,
                                new XWPFRun(
                                        contentRun,
                                        paragraph
                                ),
                                styleResolver
                        );
                    }
                }
            }

            inlineContentControlIndex++;
        }

        return result;
    }

    private void appendRunTokens(
            List<RunToken> result,
            XWPFParagraph paragraph,
            XWPFRun run,
            DocxRunStyleResolver styleResolver
    ) {
        TextStyle style = resolvedRunStyle(
                styleResolver.resolve(
                        paragraph,
                        run
                )
        );

        Node runNode = run.getCTR().getDomNode();

        /*
         * The rendered view shows tracked changes as accepted: deleted and
         * moved-away runs are omitted. DocxUnsupportedFeatureDetector warns.
         */
        Node parent = runNode.getParentNode();

        if (parent != null
                && ("del".equals(parent.getLocalName())
                || "moveFrom".equals(parent.getLocalName()))) {
            return;
        }

        List<XWPFPicture> pictures =
                run.getEmbeddedPictures();

        NodeList children = runNode.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            Node child = children.item(index);
            String localName = child.getLocalName();

            if ("t".equals(localName)) {
                Node textNode = child.getFirstChild();

                result.add(RunToken.text(
                        textNode == null
                                ? ""
                                : textNode.getNodeValue(),
                        style
                ));
            } else if ("tab".equals(localName)) {
                result.add(RunToken.text(
                        "    ",
                        style
                ));
            } else if ("noBreakHyphen".equals(localName)) {
                result.add(RunToken.text(
                        "-",
                        style
                ));
            } else if ("cr".equals(localName)) {
                result.add(RunToken.lineBreak());
            } else if ("sym".equals(localName)) {
                String symbol = symbolText(child);

                if (!symbol.isEmpty()) {
                    result.add(RunToken.text(
                            symbol,
                            style
                    ));
                }
            } else if ("br".equals(localName)) {
                String type = attribute(
                        child,
                        "type"
                );

                result.add("page".equals(type)
                        ? RunToken.pageBreak()
                        : RunToken.lineBreak());
            } else if ("drawing".equals(localName)) {
                /*
                 * Match pictures by position in the XML. Charts, shapes and
                 * alternate content have no picture of their own here and are
                 * reported as unsupported by DocxUnsupportedFeatureDetector.
                 */
                for (XWPFPicture picture : pictures) {
                    if (isDescendant(
                            picture.getCTPicture().getDomNode(),
                            child
                    )) {
                        result.add(RunToken.image(
                                inlineImage(
                                        picture,
                                        child
                                )
                        ));
                    }
                }
            }
        }
    }

    /**
     * Returns the character of a w:sym element. Symbol fonts store glyphs in
     * the U+F000 private range; characters the embedded fonts cannot draw
     * are replaced and reported by the writer.
     */
    private String symbolText(Node symbol) {
        String value = attribute(symbol, "char");

        if (value == null || value.isBlank()) {
            return "";
        }

        try {
            int codePoint = Integer.parseInt(value.trim(), 16);

            return Character.isValidCodePoint(codePoint)
                    ? new String(Character.toChars(codePoint))
                    : "";
        } catch (NumberFormatException ignored) {
            return "";
        }
    }

    private boolean isDescendant(
            Node node,
            Node ancestor
    ) {
        for (Node current = node;
             current != null;
             current = current.getParentNode()) {
            if (current == ancestor) {
                return true;
            }
        }

        return false;
    }

    private InlineImage inlineImage(
            XWPFPicture picture,
            Node drawingNode
    ) {
        Element extent = firstDescendant(
                drawingNode,
                "extent"
        );

        float width = emuToPoints(
                attribute(extent, "cx")
        );

        float height = emuToPoints(
                attribute(extent, "cy")
        );

        String fileName =
                picture.getPictureData()
                        .getFileName();

        if (fileName == null
                || fileName.isBlank()) {
            fileName = "inline-image";
        }

        return new InlineImage(
                picture.getPictureData()
                        .getData(),
                fileName,
                width,
                height
        );
    }

    private float emuToPoints(String value) {
        if (value == null || value.isBlank()) {
            return 0.0f;
        }

        try {
            long emu = Long.parseLong(value);

            if (emu <= 0L) {
                return 0.0f;
            }

            /*
             * OOXML uses 914400 EMU per inch.
             * PDF uses 72 points per inch.
             */
            return emu / 12700.0f;
        } catch (NumberFormatException ignored) {
            return 0.0f;
        }
    }

    private TextStyle resolvedRunStyle(
            DocxRunStyleResolver.ResolvedRunStyle resolved
    ) {
        FontFace face;

        if (resolved.bold() && resolved.italic()) {
            face = FontFace.BOLD_ITALIC;
        } else if (resolved.bold()) {
            face = FontFace.BOLD;
        } else if (resolved.italic()) {
            face = FontFace.ITALIC;
        } else {
            face = FontFace.REGULAR;
        }

        return new TextStyle(
                face,
                resolved.fontSize(),
                new RgbColor(
                        resolved.red(),
                        resolved.green(),
                        resolved.blue()
                )
        );
    }

    private TextStyle directRunStyle(XWPFRun run) {
        boolean bold = run.isBold();
        boolean italic = run.isItalic();

        FontFace face;
        if (bold && italic) {
            face = FontFace.BOLD_ITALIC;
        } else if (bold) {
            face = FontFace.BOLD;
        } else if (italic) {
            face = FontFace.ITALIC;
        } else {
            face = FontFace.REGULAR;
        }

        Double configuredSize = run.getFontSizeAsDouble();

        float fontSize = configuredSize == null
                || configuredSize <= 0.0
                ? DEFAULT_FONT_SIZE
                : configuredSize.floatValue();

        RgbColor color = parseColor(run.getColor());

        return new TextStyle(
                face,
                fontSize,
                color
        );
    }

    private RgbColor parseColor(String value) {
        if (value == null
                || value.isBlank()
                || "auto".equalsIgnoreCase(value)) {
            return RgbColor.BLACK;
        }

        String normalized = value.trim();

        if (normalized.startsWith("#")) {
            normalized = normalized.substring(1);
        }

        if (normalized.length() != 6) {
            return RgbColor.BLACK;
        }

        try {
            return new RgbColor(
                    Integer.parseInt(
                            normalized.substring(0, 2),
                            16
                    ),
                    Integer.parseInt(
                            normalized.substring(2, 4),
                            16
                    ),
                    Integer.parseInt(
                            normalized.substring(4, 6),
                            16
                    )
            );
        } catch (NumberFormatException ignored) {
            return RgbColor.BLACK;
        }
    }

    private SectionSpec sectionForParagraph(
            List<XWPFParagraph> paragraphs,
            int paragraphIndex,
            XWPFDocument source,
            DocxHeaderFooterResolver headerFooterResolver
    ) {
        for (int index = paragraphIndex;
             index < paragraphs.size();
             index++) {
            SectionSpec spec =
                    paragraphSection(
                            paragraphs.get(index),
                            headerFooterResolver
                    );

            if (spec != null) {
                return spec;
            }
        }

        CTSectPr bodySection =
                source.getDocument()
                        .getBody()
                        .isSetSectPr()
                        ? source.getDocument()
                        .getBody()
                        .getSectPr()
                        : null;

        return bodySection == null
                ? DEFAULT_SECTION
                : parseSection(
                headerFooterResolver,
                bodySection
        );
    }

    private SectionSpec paragraphSection(
            XWPFParagraph paragraph,
            DocxHeaderFooterResolver headerFooterResolver
    ) {
        if (!paragraph.getCTP().isSetPPr()
                || !paragraph.getCTP()
                .getPPr()
                .isSetSectPr()) {
            return null;
        }

        return parseSection(
                headerFooterResolver,
                paragraph.getCTP()
                        .getPPr()
                        .getSectPr()
        );
    }

    private boolean hasPageBreakBefore(
            XWPFParagraph paragraph
    ) {
        return firstDescendant(
                paragraph.getCTP().getDomNode(),
                "pageBreakBefore"
        ) != null;
    }

    private SectionSpec parseSection(
            DocxHeaderFooterResolver headerFooterResolver,
            CTSectPr section
    ) {
        Element sectionElement =
                (Element) section.getDomNode();

        Element pageSize = firstDescendant(
                sectionElement,
                "pgSz"
        );

        Element margins = firstDescendant(
                sectionElement,
                "pgMar"
        );

        Element pageNumbering = firstDescendant(
                sectionElement,
                "pgNumType"
        );

        DocxHeaderFooterResolver.PageDecoration
                pageDecoration =
                headerFooterResolver.resolve(section);

        return new SectionSpec(
                twips(
                        attribute(pageSize, "w"),
                        DEFAULT_SECTION.width()
                ),
                twips(
                        attribute(pageSize, "h"),
                        DEFAULT_SECTION.height()
                ),
                twips(
                        attribute(margins, "left"),
                        DEFAULT_SECTION.left()
                ),
                twips(
                        attribute(margins, "right"),
                        DEFAULT_SECTION.right()
                ),
                twips(
                        attribute(margins, "top"),
                        DEFAULT_SECTION.top()
                ),
                twips(
                        attribute(margins, "bottom"),
                        DEFAULT_SECTION.bottom()
                ),
                twips(
                        attribute(margins, "header"),
                        DEFAULT_SECTION.headerDistance()
                ),
                twips(
                        attribute(margins, "footer"),
                        DEFAULT_SECTION.footerDistance()
                ),
                pageDecoration,
                pageNumberStart(
                        attribute(pageNumbering, "start")
                )
        );
    }

    /**
     * Parses w:pgNumType/@w:start. A missing or invalid value means page
     * numbering continues from the previous section.
     */
    private Integer pageNumberStart(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            int start = Integer.parseInt(value.trim());

            return start < 0 ? null : start;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private float twips(
            String value,
            float defaultValue
    ) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }

        try {
            return Float.parseFloat(value) / 20.0f;
        } catch (NumberFormatException ignored) {
            return defaultValue;
        }
    }

    private Element firstDescendant(
            Node node,
            String localName
    ) {
        if (!(node instanceof Element element)) {
            return null;
        }

        NodeList descendants =
                element.getElementsByTagNameNS(
                        "*",
                        localName
                );

        return descendants.getLength() == 0
                ? null
                : (Element) descendants.item(0);
    }

    private Element firstChild(
            Node node,
            String localName
    ) {
        if (node == null) {
            return null;
        }

        NodeList children = node.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            Node child = children.item(index);

            if (child instanceof Element element
                    && localName.equals(
                    child.getLocalName()
            )) {
                return element;
            }
        }

        return null;
    }

    private String attribute(
            Node node,
            String localName
    ) {
        if (!(node instanceof Element element)) {
            return null;
        }

        String value = element.getAttributeNS(
                "http://schemas.openxmlformats.org/"
                        + "wordprocessingml/2006/main",
                localName
        );

        if (!value.isEmpty()) {
            return value;
        }

        value = element.getAttribute(localName);

        return value.isEmpty()
                ? null
                : value;
    }

    private record CellPlacement(
            XWPFTableCell cell,
            int gridColumn,
            int columnSpan,
            boolean verticalContinuation
    ) {
    }

    private record CellParagraph(
            String text,
            TextStyle style,
            DocxParagraphStyleResolver.ParagraphAlignment alignment
    ) {
        private CellParagraph {
            if (text == null) {
                text = "";
            }

            if (style == null) {
                style = DEFAULT_TEXT_STYLE;
            }

            if (alignment == null) {
                alignment = DocxParagraphStyleResolver
                        .ParagraphAlignment
                        .LEFT;
            }
        }
    }

    private record CellBorder(
            float width,
            RgbColor color
    ) {
    }

    /**
     * A table cell placed on the grid. Border sides are null when no border
     * is drawn; fill is null when the cell has no shading.
     */
    private record TableCellSpec(
            List<CellParagraph> paragraphs,
            int gridColumn,
            int columnSpan,
            CellBorder top,
            CellBorder left,
            CellBorder bottom,
            CellBorder right,
            RgbColor fill,
            float paddingTop,
            float paddingLeft,
            float paddingBottom,
            float paddingRight
    ) {
        private TableCellSpec {
            paragraphs = List.copyOf(paragraphs);

            if (gridColumn < 0) {
                throw new IllegalArgumentException(
                        "gridColumn must not be negative"
                );
            }

            if (columnSpan < 1) {
                throw new IllegalArgumentException(
                        "columnSpan must be positive"
                );
            }
        }
    }

    private record CellLine(
            String text,
            TextStyle style,
            DocxParagraphStyleResolver.ParagraphAlignment alignment,
            float height
    ) {
    }

    private record TableRowSpec(
            List<TableCellSpec> cells,
            float minimumHeight
    ) {
        private TableRowSpec {
            cells = List.copyOf(cells);
        }
    }

    private record RenderedPdf(
            byte[] bytes,
            int pageCount,
            List<RenderWarning> warnings
    ) {
        private RenderedPdf {
            warnings = List.copyOf(warnings);
        }
    }

    private record SectionSpec(
            float width,
            float height,
            float left,
            float right,
            float top,
            float bottom,
            float headerDistance,
            float footerDistance,
            DocxHeaderFooterResolver.PageDecoration
            pageDecoration,
            Integer pageNumberStart
    ) {
    }

    private enum FontFace {
        REGULAR,
        BOLD,
        ITALIC,
        BOLD_ITALIC
    }

    private record RgbColor(
            int red,
            int green,
            int blue
    ) {
        private static final RgbColor BLACK =
                new RgbColor(0, 0, 0);

        private RgbColor {
            if (red < 0 || red > 255
                    || green < 0 || green > 255
                    || blue < 0 || blue > 255) {
                throw new IllegalArgumentException(
                        "RGB components must be between 0 and 255"
                );
            }
        }
    }

    private record TextStyle(
            FontFace face,
            float fontSize,
            RgbColor color
    ) {
    }

    private enum TokenKind {
        TEXT,
        LINE_BREAK,
        PAGE_BREAK,
        IMAGE
    }

    private record InlineImage(
            byte[] bytes,
            String fileName,
            float width,
            float height
    ) {
        private InlineImage {
            if (bytes == null || bytes.length == 0) {
                throw new IllegalArgumentException(
                        "image bytes must not be empty"
                );
            }

            bytes = bytes.clone();

            if (fileName == null
                    || fileName.isBlank()) {
                fileName = "inline-image";
            }
        }

        @Override
        public byte[] bytes() {
            return bytes.clone();
        }
    }

    private record RunToken(
            TokenKind kind,
            String text,
            TextStyle style,
            InlineImage image
    ) {
        private static RunToken text(
                String text,
                TextStyle style
        ) {
            return new RunToken(
                    TokenKind.TEXT,
                    text,
                    style,
                    null
            );
        }

        private static RunToken lineBreak() {
            return new RunToken(
                    TokenKind.LINE_BREAK,
                    "",
                    DEFAULT_TEXT_STYLE,
                    null
            );
        }

        private static RunToken pageBreak() {
            return new RunToken(
                    TokenKind.PAGE_BREAK,
                    "",
                    DEFAULT_TEXT_STYLE,
                    null
            );
        }

        private static RunToken image(
                InlineImage image
        ) {
            return new RunToken(
                    TokenKind.IMAGE,
                    "",
                    DEFAULT_TEXT_STYLE,
                    image
            );
        }
    }

    private record PdfFonts(
            PDType0Font regular,
            PDType0Font bold,
            PDType0Font italic,
            PDType0Font boldItalic
    ) {
        private PDType0Font select(FontFace face) {
            return switch (face) {
                case REGULAR -> regular;
                case BOLD -> bold;
                case ITALIC -> italic;
                case BOLD_ITALIC -> boldItalic;
            };
        }
    }

    private static final class PdfTextWriter
            implements AutoCloseable {

        private static final float WIDTH_EPSILON = 0.05f;
        private static final float DECORATION_FONT_SIZE = 9.0f;
        private static final float DECORATION_LINE_HEIGHT = 12.0f;
        private final PDDocument document;
        private final PdfFonts fonts;
        private final boolean evenAndOddHeaders;
        private final Set<Integer> missingGlyphs;
        private final Map<PDType0Font, Map<Integer, Boolean>> glyphCoverage =
                new HashMap<>();

        private SectionSpec section;
        private int pageInSection;
        private int displayedPageNumber;
        private PDPageContentStream contentStream;
        private float cursorX;
        private float cursorY;
        private float currentLineHeight;
        private float paragraphStartX;
        private float paragraphLineHeight;
        private boolean lineHasContent;

        private PdfTextWriter(
                PDDocument document,
                PdfFonts fonts,
                SectionSpec section,
                boolean evenAndOddHeaders,
                Set<Integer> missingGlyphs
        ) throws IOException {
            this.document = document;
            this.fonts = fonts;
            this.evenAndOddHeaders = evenAndOddHeaders;
            this.missingGlyphs = missingGlyphs;
            startSection(section);
        }

        private SectionSpec section() {
            return section;
        }

        /**
         * Opens the first page of a new section.
         */
        private void startSection(SectionSpec newSection)
                throws IOException {
            openPage(newSection, true);
        }

        /**
         * Opens a continuation page caused by a page break or overflow.
         */
        private void newPage(SectionSpec newSection)
                throws IOException {
            openPage(newSection, false);
        }

        private void openPage(
                SectionSpec newSection,
                boolean startsSection
        ) throws IOException {
            closeStream();

            section = newSection;
            pageInSection = startsSection
                    ? 1
                    : pageInSection + 1;

            /*
             * PAGE fields and even/odd header selection use the displayed
             * number, which a section may restart with w:pgNumType/@w:start.
             */
            displayedPageNumber = startsSection
                    && section.pageNumberStart() != null
                    ? section.pageNumberStart()
                    : displayedPageNumber + 1;

            PDPage page = new PDPage(
                    new PDRectangle(
                            section.width(),
                            section.height()
                    )
            );

            document.addPage(page);

            contentStream = new PDPageContentStream(
                    document,
                    page
            );

            writePageDecoration(
                    displayedPageNumber
            );

            cursorX = section.left();
            cursorY = section.height()
                    - section.top();

            paragraphStartX = section.left();
            paragraphLineHeight =
                    DEFAULT_LINE_HEIGHT;

            currentLineHeight =
                    paragraphLineHeight;

            lineHasContent = false;
        }

        private void writePageDecoration(
                int pageNumber
        ) throws IOException {
            DocxHeaderFooterResolver.DecorationSet decoration =
                    section.pageDecoration()
                            .forPage(
                                    pageInSection,
                                    pageNumber,
                                    evenAndOddHeaders
                            );

            List<DocxHeaderFooterResolver.DecorationLine>
                    headerLines =
                    decoration.headerLines();

            float headerBaseline =
                    section.height()
                            - section.headerDistance()
                            - DECORATION_FONT_SIZE;

            writeDecorationLines(
                    headerLines,
                    headerBaseline,
                    pageNumber
            );

            List<DocxHeaderFooterResolver.DecorationLine>
                    footerLines =
                    decoration.footerLines();

            float footerBaseline =
                    section.footerDistance()
                            + Math.max(
                            0,
                            footerLines.size() - 1
                    ) * DECORATION_LINE_HEIGHT;

            writeDecorationLines(
                    footerLines,
                    footerBaseline,
                    pageNumber
            );
        }

        private void writeDecorationLines(
                List<DocxHeaderFooterResolver.DecorationLine>
                        lines,
                float firstBaseline,
                int pageNumber
        ) throws IOException {
            float baseline = firstBaseline;

            for (DocxHeaderFooterResolver.DecorationLine
                    line : lines) {
                writeDecorationLine(
                        line,
                        baseline,
                        pageNumber
                );

                baseline -= DECORATION_LINE_HEIGHT;
            }
        }

        private void writeDecorationLine(
                DocxHeaderFooterResolver.DecorationLine line,
                float baseline,
                int pageNumber
        ) throws IOException {
            String text = printable(
                    sanitize(
                            line.text().replace(
                                    DocxHeaderFooterResolver
                                            .PAGE_NUMBER_MARKER,
                                    Integer.toString(pageNumber)
                            )
                    ),
                    fonts.regular()
            );

            if (text.isBlank()) {
                return;
            }

            PDType0Font font = fonts.regular();

            float width = textWidth(
                    font,
                    DECORATION_FONT_SIZE,
                    text
            );

            float availableWidth =
                    section.width()
                            - section.left()
                            - section.right();

            float x = switch (line.alignment()) {
                case CENTER ->
                        section.left()
                                + (availableWidth - width)
                                / 2.0f;

                case RIGHT ->
                        section.width()
                                - section.right()
                                - width;

                case LEFT ->
                        section.left();
            };

            contentStream.beginText();

            contentStream.setFont(
                    font,
                    DECORATION_FONT_SIZE
            );

            contentStream.setNonStrokingColor(
                    0.0f,
                    0.0f,
                    0.0f
            );

            contentStream.newLineAtOffset(
                    Math.max(section.left(), x),
                    baseline
            );

            contentStream.showText(text);
            contentStream.endText();
        }

        private void beginParagraph(
                List<RunToken> tokens,
                DocxParagraphStyleResolver.ResolvedParagraphStyle style
        ) throws IOException {
            if (style.spacingBefore() > 0.0f) {
                ensureVerticalSpace(
                        style.spacingBefore()
                );

                cursorY -= style.spacingBefore();
            }

            paragraphLineHeight = Math.max(
                    1.0f,
                    style.lineHeight()
            );

            currentLineHeight =
                    paragraphLineHeight;

            float contentWidth =
                    firstLineWidth(tokens);

            float availableWidth =
                    section.width()
                            - section.left()
                            - section.right();

            float boundedWidth = Math.min(
                    contentWidth,
                    availableWidth
            );

            paragraphStartX = switch (
                    style.alignment()
                    ) {
                case CENTER ->
                        section.left()
                                + (availableWidth
                                - boundedWidth) / 2.0f;

                case RIGHT ->
                        section.width()
                                - section.right()
                                - boundedWidth;

                case LEFT, JUSTIFY ->
                        section.left();
            };

            cursorX = paragraphStartX;
            lineHasContent = false;
        }

        private float firstLineWidth(
                List<RunToken> tokens
        ) throws IOException {
            float width = 0.0f;

            for (RunToken token : tokens) {
                if (token.kind()
                        == TokenKind.LINE_BREAK
                        || token.kind()
                        == TokenKind.PAGE_BREAK
                        || token.kind()
                        == TokenKind.IMAGE) {
                    break;
                }

                if (token.kind()
                        != TokenKind.TEXT) {
                    continue;
                }

                PDType0Font font =
                        fonts.select(
                                token.style().face()
                        );

                String text = printable(
                        sanitize(token.text()),
                        font
                );

                if (text.isEmpty()) {
                    continue;
                }

                width += textWidth(
                        font,
                        token.style().fontSize(),
                        text
                );
            }

            return width;
        }

        private void resetLineState() {
            cursorX = paragraphStartX;
            currentLineHeight =
                    paragraphLineHeight;
            lineHasContent = false;
        }

        private void writeText(
                String rawText,
                TextStyle style
        ) throws IOException {
            String text = printable(
                    sanitize(rawText),
                    fonts.select(style.face())
            );

            if (text.isEmpty()) {
                return;
            }

            String[] pieces = text.split(
                    "(?<=\\s)|(?=\\s)"
            );

            for (String piece : pieces) {
                appendPiece(piece, style);
            }
        }

        /**
         * Replaces characters the font cannot encode with '?' and records
         * them, so one unsupported character does not fail the whole render.
         */
        private String printable(
                String value,
                PDType0Font font
        ) {
            StringBuilder result = null;

            for (int offset = 0; offset < value.length(); ) {
                int codePoint = value.codePointAt(offset);
                int next = offset + Character.charCount(codePoint);

                if (!hasGlyph(font, codePoint)) {
                    if (result == null) {
                        result = new StringBuilder(value.length());
                        result.append(value, 0, offset);
                    }

                    missingGlyphs.add(codePoint);
                    result.append('?');
                } else if (result != null) {
                    result.appendCodePoint(codePoint);
                }

                offset = next;
            }

            return result == null
                    ? value
                    : result.toString();
        }

        private boolean hasGlyph(
                PDType0Font font,
                int codePoint
        ) {
            if (codePoint == '\t') {
                return true;
            }

            return glyphCoverage
                    .computeIfAbsent(font, ignored -> new HashMap<>())
                    .computeIfAbsent(codePoint, value -> {
                        try {
                            font.encode(new String(
                                    Character.toChars(value)
                            ));
                            return true;
                        } catch (IllegalArgumentException
                                 | IOException missing) {
                            return false;
                        }
                    });
        }

        private String sanitize(String value) {
            return value
                    .replace('\u00a0', ' ')
                    .replaceAll(
                            "[\\p{Cc}&&[^\\t]]",
                            ""
                    );
        }

        private void appendPiece(
                String piece,
                TextStyle style
        ) throws IOException {
            if (piece.isEmpty()) {
                return;
            }

            PDType0Font font =
                    fonts.select(style.face());

            float width = textWidth(
                    font,
                    style.fontSize(),
                    piece
            );

            float rightEdge =
                    section.width() - section.right();

            /*
             * PDF coordinates and font widths use floating-point values.
             * A line placed exactly at the right edge can differ by a tiny
             * rounding amount, which must not cause the final glyph to wrap.
             */
            if (cursorX + width
                    > rightEdge + WIDTH_EPSILON
                    && lineHasContent) {
                lineBreak();
            }

            if (piece.isBlank() && !lineHasContent) {
                return;
            }

            float available =
                    rightEdge - cursorX;

            if (width
                    <= available + WIDTH_EPSILON) {
                showText(
                        piece,
                        style,
                        font
                );
                return;
            }

            writeLongPiece(
                    piece,
                    style,
                    font
            );
        }

        private void writeLongPiece(
                String value,
                TextStyle style,
                PDType0Font font
        ) throws IOException {
            String remaining = value;

            while (!remaining.isEmpty()) {
                float rightEdge =
                        section.width()
                                - section.right();

                float available =
                        rightEdge - cursorX;

                float remainingWidth =
                        textWidth(
                                font,
                                style.fontSize(),
                                remaining
                        );

                if (remainingWidth
                        <= available + WIDTH_EPSILON) {
                    showText(
                            remaining,
                            style,
                            font
                    );
                    return;
                }

                int split = fittingPrefix(
                        remaining,
                        font,
                        style.fontSize(),
                        available
                );

                if (split <= 0) {
                    lineBreak();
                    continue;
                }

                String prefix =
                        remaining.substring(0, split);

                showText(
                        prefix,
                        style,
                        font
                );

                remaining =
                        remaining.substring(split);

                if (!remaining.isEmpty()) {
                    lineBreak();
                }
            }
        }

        private int fittingPrefix(
                String value,
                PDType0Font font,
                float fontSize,
                float available
        ) throws IOException {
            int offset = 0;
            int accepted = 0;

            while (offset < value.length()) {
                int codePoint =
                        value.codePointAt(offset);

                int next = offset
                        + Character.charCount(codePoint);

                String candidate =
                        value.substring(0, next);

                if (textWidth(
                        font,
                        fontSize,
                        candidate
                ) > available + WIDTH_EPSILON) {
                    break;
                }

                accepted = next;
                offset = next;
            }

            return accepted;
        }

        private void showText(
                String text,
                TextStyle style,
                PDType0Font font
        ) throws IOException {
            ensureVerticalSpace(style.fontSize());

            contentStream.beginText();
            contentStream.setFont(
                    font,
                    style.fontSize()
            );
            contentStream.setNonStrokingColor(
                    style.color().red() / 255.0f,
                    style.color().green() / 255.0f,
                    style.color().blue() / 255.0f
            );
            contentStream.newLineAtOffset(
                    cursorX,
                    cursorY
            );
            contentStream.showText(text);
            contentStream.endText();

            cursorX += textWidth(
                    font,
                    style.fontSize(),
                    text
            );

            currentLineHeight = Math.max(
                    currentLineHeight,
                    style.fontSize() * 1.35f
            );

            lineHasContent = true;
        }

        private float textWidth(
                PDType0Font font,
                float fontSize,
                String text
        ) throws IOException {
            return font.getStringWidth(text)
                    / 1000.0f
                    * fontSize;
        }

        private void lineBreak() throws IOException {
            ensureVerticalSpace(
                    currentLineHeight
            );

            cursorY -= currentLineHeight;
            resetLineState();
        }

        private void blankParagraph(
                DocxParagraphStyleResolver.ResolvedParagraphStyle style
        ) throws IOException {
            float required = style.lineHeight()
                    + style.spacingAfter();

            ensureVerticalSpace(required);

            cursorY -= required;
            paragraphStartX = section.left();
            paragraphLineHeight =
                    DEFAULT_LINE_HEIGHT;
            resetLineState();
        }

        private void endParagraph(
                float spacingAfter
        ) throws IOException {
            if (lineHasContent) {
                lineBreak();
            }

            if (spacingAfter > 0.0f) {
                ensureVerticalSpace(spacingAfter);
                cursorY -= spacingAfter;
            }

            paragraphStartX = section.left();
            paragraphLineHeight =
                    DEFAULT_LINE_HEIGHT;
            resetLineState();
        }

        private void ensureVerticalSpace(float required)
                throws IOException {
            if (cursorY - required
                    < section.bottom()) {
                newPage(section);
            }
        }

        private void writeImage(
                InlineImage image
        ) throws IOException {
            if (lineHasContent) {
                lineBreak();
            }

            PDImageXObject pdfImage =
                    PDImageXObject.createFromByteArray(
                            document,
                            image.bytes(),
                            image.fileName()
                    );

            float width = image.width();
            float height = image.height();

            if (width <= 0.0f
                    || height <= 0.0f) {
                /*
                 * Use 96 DPI when the DOCX drawing extent is unavailable.
                 */
                width = pdfImage.getWidth()
                        * 72.0f / 96.0f;

                height = pdfImage.getHeight()
                        * 72.0f / 96.0f;
            }

            float maximumWidth =
                    section.width()
                            - section.left()
                            - section.right();

            float maximumHeight =
                    section.height()
                            - section.top()
                            - section.bottom();

            float scale = Math.min(
                    1.0f,
                    Math.min(
                            maximumWidth / width,
                            maximumHeight / height
                    )
            );

            width *= scale;
            height *= scale;

            if (cursorY - height
                    < section.bottom()) {
                newPage(section);
            }

            float imageY =
                    cursorY - height;

            contentStream.drawImage(
                    pdfImage,
                    section.left(),
                    imageY,
                    width,
                    height
            );

            cursorY = imageY;
            paragraphStartX = section.left();
            paragraphLineHeight =
                    DEFAULT_LINE_HEIGHT;
            resetLineState();
        }

        private void writeTable(
                List<TableRowSpec> rows,
                int columnCount,
                float[] preferredWidths
        ) throws IOException {
            if (lineHasContent) {
                lineBreak();
            }

            float[] columnOffsets = columnOffsets(
                    columnCount,
                    preferredWidths
            );

            for (TableRowSpec row : rows) {
                float rowHeight = tableRowHeight(
                        row,
                        columnOffsets
                );

                if (cursorY - rowHeight
                        < section.bottom()) {
                    newPage(section);
                }

                for (TableCellSpec cell
                        : row.cells()) {
                    float cellX = section.left()
                            + columnOffsets[cell.gridColumn()];

                    drawTableCell(
                            cell,
                            cellX,
                            cursorY,
                            cellWidth(cell, columnOffsets),
                            rowHeight
                    );
                }

                cursorY -= rowHeight;
            }

            paragraphStartX = section.left();
            paragraphLineHeight =
                    DEFAULT_LINE_HEIGHT;
            resetLineState();

            writeTableGap();
        }

        /**
         * Returns the left offset of each grid column plus the table width as
         * the final element. Grid widths wider than the text area are scaled
         * down; without a usable grid the text area is split evenly.
         */
        private float[] columnOffsets(
                int columnCount,
                float[] preferredWidths
        ) {
            float availableWidth =
                    section.width()
                            - section.left()
                            - section.right();

            float[] widths = new float[columnCount];
            float total = 0.0f;

            if (preferredWidths != null
                    && preferredWidths.length == columnCount) {
                for (int index = 0;
                     index < columnCount;
                     index++) {
                    widths[index] = preferredWidths[index];
                    total += widths[index];
                }
            }

            if (total <= 0.0f) {
                for (int index = 0;
                     index < columnCount;
                     index++) {
                    widths[index] =
                            availableWidth / columnCount;
                }

                total = availableWidth;
            }

            float scale = total > availableWidth
                    ? availableWidth / total
                    : 1.0f;

            float[] offsets = new float[columnCount + 1];

            for (int index = 0;
                 index < columnCount;
                 index++) {
                offsets[index + 1] = offsets[index]
                        + widths[index] * scale;
            }

            return offsets;
        }

        private float cellWidth(
                TableCellSpec cell,
                float[] columnOffsets
        ) {
            int end = Math.min(
                    columnOffsets.length - 1,
                    cell.gridColumn() + cell.columnSpan()
            );

            return Math.max(
                    1.0f,
                    columnOffsets[end]
                            - columnOffsets[cell.gridColumn()]
            );
        }

        private float tableRowHeight(
                TableRowSpec row,
                float[] columnOffsets
        ) throws IOException {
            float requiredHeight = Math.max(
                    1.0f,
                    row.minimumHeight()
            );

            for (TableCellSpec cell
                    : row.cells()) {
                float cellHeight = cell.paddingTop()
                        + cell.paddingBottom();

                for (CellLine line : cellLines(
                        cell,
                        cellWidth(cell, columnOffsets)
                )) {
                    cellHeight += line.height();
                }

                if (cell.paragraphs().isEmpty()) {
                    cellHeight += DEFAULT_LINE_HEIGHT;
                }

                requiredHeight = Math.max(
                        requiredHeight,
                        cellHeight
                );
            }

            return requiredHeight;
        }

        /**
         * Wraps every cell paragraph inside the cell's padded width. Explicit
         * breaks start a new line; an empty paragraph keeps one blank line.
         */
        private List<CellLine> cellLines(
                TableCellSpec cell,
                float width
        ) throws IOException {
            List<CellLine> result = new ArrayList<>();

            float availableTextWidth = Math.max(
                    1.0f,
                    width
                            - cell.paddingLeft()
                            - cell.paddingRight()
            );

            for (CellParagraph paragraph
                    : cell.paragraphs()) {
                TextStyle style = paragraph.style();

                PDType0Font font =
                        fonts.select(style.face());

                float lineHeight = Math.max(
                        DEFAULT_LINE_HEIGHT,
                        style.fontSize() * 1.35f
                );

                for (String segment
                        : paragraph.text().split("\n", -1)) {
                    List<String> wrapped =
                            wrapTableCellText(
                                    segment,
                                    font,
                                    style.fontSize(),
                                    availableTextWidth
                            );

                    if (wrapped.isEmpty()) {
                        result.add(new CellLine(
                                "",
                                style,
                                paragraph.alignment(),
                                lineHeight
                        ));
                        continue;
                    }

                    for (String line : wrapped) {
                        result.add(new CellLine(
                                line,
                                style,
                                paragraph.alignment(),
                                lineHeight
                        ));
                    }
                }
            }

            return result;
        }

        private void drawTableCell(
                TableCellSpec cell,
                float x,
                float top,
                float width,
                float height
        ) throws IOException {
            if (cell.fill() != null) {
                contentStream.setNonStrokingColor(
                        cell.fill().red() / 255.0f,
                        cell.fill().green() / 255.0f,
                        cell.fill().blue() / 255.0f
                );

                contentStream.addRect(
                        x,
                        top - height,
                        width,
                        height
                );

                contentStream.fill();
            }

            drawHorizontalBorder(
                    cell.top(),
                    x,
                    top,
                    width
            );

            drawHorizontalBorder(
                    cell.bottom(),
                    x,
                    top - height,
                    width
            );

            drawVerticalBorder(
                    cell.left(),
                    x,
                    top,
                    height
            );

            drawVerticalBorder(
                    cell.right(),
                    x + width,
                    top,
                    height
            );

            float innerLeft = x + cell.paddingLeft();
            float innerWidth = Math.max(
                    1.0f,
                    width
                            - cell.paddingLeft()
                            - cell.paddingRight()
            );

            float lineTop = top - cell.paddingTop();

            for (CellLine line : cellLines(cell, width)) {
                String text = sanitize(line.text());

                if (!text.isBlank()) {
                    TextStyle style = line.style();

                    PDType0Font font =
                            fonts.select(style.face());

                    float lineWidth = textWidth(
                            font,
                            style.fontSize(),
                            text
                    );

                    float textX = switch (line.alignment()) {
                        case CENTER -> innerLeft
                                + (innerWidth - lineWidth) / 2.0f;
                        case RIGHT -> innerLeft
                                + innerWidth
                                - lineWidth;
                        case LEFT, JUSTIFY -> innerLeft;
                    };

                    contentStream.beginText();

                    contentStream.setFont(
                            font,
                            style.fontSize()
                    );

                    contentStream.setNonStrokingColor(
                            style.color().red() / 255.0f,
                            style.color().green() / 255.0f,
                            style.color().blue() / 255.0f
                    );

                    /*
                     * Place the baseline one ascent below the line top.
                     */
                    contentStream.newLineAtOffset(
                            Math.max(innerLeft, textX),
                            lineTop - style.fontSize() * 1.07f
                    );

                    contentStream.showText(text);
                    contentStream.endText();
                }

                lineTop -= line.height();
            }
        }

        /**
         * Borders are filled rectangles centered on the cell edge so their
         * width matches w:sz exactly.
         */
        private void drawHorizontalBorder(
                CellBorder border,
                float x,
                float y,
                float width
        ) throws IOException {
            if (border == null) {
                return;
            }

            setFillColor(border.color());

            contentStream.addRect(
                    x - border.width() / 2.0f,
                    y - border.width() / 2.0f,
                    width + border.width(),
                    border.width()
            );

            contentStream.fill();
        }

        private void drawVerticalBorder(
                CellBorder border,
                float x,
                float top,
                float height
        ) throws IOException {
            if (border == null) {
                return;
            }

            setFillColor(border.color());

            contentStream.addRect(
                    x - border.width() / 2.0f,
                    top - height - border.width() / 2.0f,
                    border.width(),
                    height + border.width()
            );

            contentStream.fill();
        }

        private void setFillColor(RgbColor color)
                throws IOException {
            contentStream.setNonStrokingColor(
                    color.red() / 255.0f,
                    color.green() / 255.0f,
                    color.blue() / 255.0f
            );
        }

        private List<String> wrapTableCellText(
                String rawText,
                PDType0Font font,
                float fontSize,
                float availableWidth
        ) throws IOException {
            String text = printable(sanitize(rawText), font)
                    .replaceAll("\\s+", " ")
                    .trim();

            if (text.isEmpty()) {
                return List.of();
            }

            List<String> lines =
                    new ArrayList<>();

            StringBuilder currentLine =
                    new StringBuilder();

            String[] words = text.split(" ");

            for (String word : words) {
                if (word.isEmpty()) {
                    continue;
                }

                String candidate =
                        currentLine.isEmpty()
                                ? word
                                : currentLine + " " + word;

                if (textWidth(
                        font,
                        fontSize,
                        candidate
                ) <= availableWidth + WIDTH_EPSILON) {
                    currentLine.setLength(0);
                    currentLine.append(candidate);
                    continue;
                }

                if (!currentLine.isEmpty()) {
                    lines.add(currentLine.toString());
                    currentLine.setLength(0);
                }

                appendWrappedWord(
                        word,
                        font,
                        fontSize,
                        availableWidth,
                        lines,
                        currentLine
                );
            }

            if (!currentLine.isEmpty()) {
                lines.add(currentLine.toString());
            }

            return List.copyOf(lines);
        }

        private void appendWrappedWord(
                String word,
                PDType0Font font,
                float fontSize,
                float availableWidth,
                List<String> completedLines,
                StringBuilder currentLine
        ) throws IOException {
            String remaining = word;

            while (!remaining.isEmpty()) {
                if (textWidth(
                        font,
                        fontSize,
                        remaining
                ) <= availableWidth + WIDTH_EPSILON) {
                    currentLine.append(remaining);
                    return;
                }

                int split = fittingPrefix(
                        remaining,
                        font,
                        fontSize,
                        availableWidth
                );

                if (split <= 0) {
                    int codePoint =
                            remaining.codePointAt(0);

                    split = Character.charCount(
                            codePoint
                    );
                }

                completedLines.add(
                        remaining.substring(0, split)
                );

                remaining =
                        remaining.substring(split);
            }
        }

        private void writeTableRowGap()
                throws IOException {
            ensureVerticalSpace(
                    paragraphLineHeight
            );

            cursorY -= paragraphLineHeight;
            paragraphStartX = section.left();
            resetLineState();
        }

        private void writeTableGap()
                throws IOException {
            ensureVerticalSpace(
                    PARAGRAPH_GAP
            );

            cursorY -= PARAGRAPH_GAP;
            paragraphStartX = section.left();
            resetLineState();
        }

        private void closeStream()
                throws IOException {
            if (contentStream != null) {
                contentStream.close();
                contentStream = null;
            }
        }

        @Override
        public void close() throws IOException {
            closeStream();
        }
    }
}