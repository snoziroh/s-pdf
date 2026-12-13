package vn.fisca.pdfmaker.core;

import org.apache.poi.ss.SpreadsheetVersion;
import org.apache.poi.ss.usermodel.BorderStyle;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.DataFormatter;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.FormulaEvaluator;
import org.apache.poi.ss.usermodel.HorizontalAlignment;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.ss.usermodel.PrintCellComments;
import org.apache.poi.ss.usermodel.PrintOrientation;
import org.apache.poi.ss.usermodel.VerticalAlignment;
import org.apache.poi.ss.util.AreaReference;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.ss.util.CellReference;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFClientAnchor;
import org.apache.poi.xssf.usermodel.XSSFDrawing;
import org.apache.poi.xssf.usermodel.XSSFPicture;
import org.apache.poi.xssf.usermodel.XSSFShape;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFPrintSetup;
import org.apache.poi.xssf.usermodel.XSSFRow;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTCol;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTHeaderFooter;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTPageSetup;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.CTSheetFormatPr;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfColor;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfImage;
import vn.fisca.pdf.backend.TransformMatrix;
import vn.fisca.pdfmaker.api.FormulaRecalculation;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.IntPredicate;
import java.util.stream.Collectors;

/**
 * Renders the visible worksheets of an XLSX workbook as PDF pages.
 *
 * <p>Each exported sheet is paginated like a print job: print area or used
 * range, paper size, orientation, margins, scaling or fit-to-page, manual
 * breaks and repeated title rows and columns. Cell values use the cached
 * value and the cell's number format; formulas are never recalculated.</p>
 */
final class XlsxRenderer {

    static final String MISSING_GLYPH_WARNING_CODE =
            "XLSX_MISSING_GLYPHS_REPLACED";
    static final String FONT_SUBSTITUTED_WARNING_CODE =
            "XLSX_FONT_SUBSTITUTED";
    static final String METRIC_COMPATIBLE_FONT_WARNING_CODE =
            "XLSX_METRIC_COMPATIBLE_FONT_SUBSTITUTED";
    static final String FORMULA_CACHE_WARNING_CODE =
            "XLSX_FORMULA_CACHED_VALUE_MISSING";
    static final String DRAWING_WARNING_CODE =
            "XLSX_DRAWING_NOT_RENDERED";
    static final String HEADER_FOOTER_WARNING_CODE =
            "XLSX_HEADER_FOOTER_NOT_RENDERED";
    static final String CONDITIONAL_FORMATTING_WARNING_CODE =
            "XLSX_CONDITIONAL_FORMATTING_IGNORED";
    static final String HEADINGS_WARNING_CODE =
            "XLSX_ROW_COLUMN_HEADINGS_NOT_RENDERED";
    static final String COMMENTS_WARNING_CODE =
            "XLSX_PRINTED_COMMENTS_NOT_RENDERED";
    static final String PAPER_SIZE_WARNING_CODE =
            "XLSX_PAPER_SIZE_UNSUPPORTED";
    static final String RICH_TEXT_WARNING_CODE =
            "XLSX_RICH_TEXT_FLATTENED";
    static final String TEXT_ROTATION_WARNING_CODE =
            "XLSX_TEXT_ROTATION_IGNORED";
    static final String FILL_PATTERN_WARNING_CODE =
            "XLSX_FILL_PATTERN_SIMPLIFIED";
    static final String NO_CONTENT_WARNING_CODE =
            "XLSX_NO_PRINTABLE_CONTENT";
    static final String RECALCULATION_FAILED_WARNING_CODE =
            "XLSX_FORMULAS_NOT_RECALCULATED";

    private static final float POINTS_PER_INCH = 72.0f;

    /**
     * Excel lays a printed sheet out on a 600 DPI device grid: column widths,
     * row heights and font sizes in its PDF are whole units of 1/600 inch.
     */
    private static final float POINTS_PER_DEVICE_UNIT = POINTS_PER_INCH / 600.0f;
    private static final float DEVICE_UNITS_PER_POINT = 1.0f / POINTS_PER_DEVICE_UNIT;

    /**
     * Device units a printed row takes per point of its stored height. The
     * grid itself holds {@code 600 / 72 = 8.333} units per point, so a row
     * prints about 3% shorter than it is stored; the value is measured from
     * Excel's own PDF and no rule is known that explains it. See
     * ENGINEERING_NOTES.md.
     */
    private static final float ROW_UNITS_PER_POINT = 8.072f;

    /** 96 DPI screen pixels per 600 DPI print unit. */
    private static final float PIXELS_PER_DEVICE_UNIT = 96.0f / 600.0f;

    /**
     * Fit-to-page keeps this much of the printable extent free, measured by
     * sweeping the width at which Excel drops to the next whole percent.
     */
    private static final float FIT_RESERVE_POINTS = 9.0f * POINTS_PER_DEVICE_UNIT;
    private static final float CELL_PADDING = 2.0f;
    private static final float MIN_SCALE = 0.10f;
    private static final float MAX_SCALE = 4.00f;
    private static final float FIT_EPSILON = 0.01f;
    private static final float DEFAULT_FONT_SIZE = 11.0f;

    /**
     * Screen DPI at which a row is fitted to its text: that of the Excel
     * reference environment (DECISION-006 in the TaskFlow, 200% scale).
     */
    private static final float FIT_DPI = 192.0f;

    /** Excel pads a fitted line by 2 pixels per 96 DPI. */
    private static final float FIT_PADDING_PIXELS = 2.0f * FIT_DPI / 96.0f;
    private static final double[] SOLID = new double[0];
    private static final PdfColor BLACK = new PdfColor(0.0, 0.0, 0.0);

    private static final PaperSize LETTER = new PaperSize(612.0f, 792.0f);
    private static final PaperSize A4 = new PaperSize(595.28f, 841.89f);
    private static final Map<Integer, PaperSize> PAPER_SIZES = Map.of(
            1, LETTER,
            3, new PaperSize(792.0f, 1224.0f),
            5, new PaperSize(612.0f, 1008.0f),
            7, new PaperSize(522.0f, 756.0f),
            8, new PaperSize(841.89f, 1190.55f),
            9, A4,
            11, new PaperSize(419.53f, 595.28f),
            12, new PaperSize(728.50f, 1031.81f),
            13, new PaperSize(515.91f, 728.50f)
    );

    private final FontLibrary fonts;
    private final FormulaRecalculation recalculation;
    private final PdfBackend backend;

    XlsxRenderer(FontLibrary fonts, FormulaRecalculation recalculation, PdfBackend backend) {
        this.fonts = Objects.requireNonNull(
                fonts,
                "fonts must not be null"
        );
        this.recalculation = Objects.requireNonNull(
                recalculation,
                "recalculation must not be null"
        );
        this.backend = Objects.requireNonNull(
                backend,
                "backend must not be null"
        );
    }

    /**
     * Returns the evaluator used to fill in missing formula results, or
     * {@code null} when cached results are rendered as they are stored.
     *
     * <p>A workbook written with stale results asks readers to recalculate
     * through {@code calcPr/@fullCalcOnLoad}. Excel and LibreOffice both
     * honour that flag, so {@link FormulaRecalculation#AUTO} does too and the
     * PDF stays equal to the one Excel prints from the same file. Cells
     * carrying a formula with no cached result at all are evaluated lazily,
     * when the printer asks for their text.</p>
     *
     * <p>Evaluation is best effort: POI does not implement every Excel
     * function, and a workbook may reference another one. A failure leaves
     * the stored results in place and raises a warning rather than losing
     * the page.</p>
     */
    private FormulaEvaluator evaluator(
            XSSFWorkbook workbook,
            RenderWarningCollector warnings
    ) {
        if (recalculation == FormulaRecalculation.NEVER) {
            return null;
        }

        FormulaEvaluator evaluator = workbook.getCreationHelper()
                .createFormulaEvaluator();

        if (recalculation == FormulaRecalculation.AUTO
                && !recalculatesOnLoad(workbook)) {
            return evaluator;
        }

        RenderBudget.checkpoint();

        try {
            evaluator.evaluateAll();
        } catch (RuntimeException exception) {
            warnings.add(
                    RECALCULATION_FAILED_WARNING_CODE,
                    "Formulas could not be recalculated; the values stored "
                            + "in the workbook are rendered",
                    describe(exception)
            );
        }

        return evaluator;
    }

    /** Reports whether the workbook asks readers to recalculate on load. */
    private static boolean recalculatesOnLoad(XSSFWorkbook workbook) {
        if (workbook.getForceFormulaRecalculation()) {
            return true;
        }

        for (int index = 0; index < workbook.getNumberOfSheets(); index++) {
            if (workbook.getSheetAt(index).getForceFormulaRecalculation()) {
                return true;
            }
        }

        return false;
    }

    private static String describe(RuntimeException exception) {
        String message = exception.getMessage();

        return message == null || message.isBlank()
                ? exception.getClass().getSimpleName()
                : message;
    }

    RenderedPdf render(byte[] content)
            throws ImportException, RenderException {
        XSSFWorkbook workbook = OoxmlPackageGuard.open(
                "XLSX",
                content,
                bytes -> new XSSFWorkbook(new ByteArrayInputStream(bytes))
        );

        try (workbook; PdfDocumentHandle document = backend.createDocument();
             RenderFontKit fonts = RenderFontKit.load(document, this.fonts)) {
            Output output = new Output(document);
            RenderWarningCollector warnings = new RenderWarningCollector();
            DataFormatter formatter = new DataFormatter(Locale.US);
            float maxDigitWidthUnits = maxDigitWidthUnits(workbook, fonts);
            FormulaEvaluator evaluator = evaluator(workbook, warnings);

            for (int index = 0;
                 index < workbook.getNumberOfSheets();
                 index++) {
                if (workbook.isSheetHidden(index)
                        || workbook.isSheetVeryHidden(index)) {
                    continue;
                }

                new SheetPrinter(
                        output,
                        fonts,
                        warnings,
                        formatter,
                        evaluator,
                        workbook,
                        index,
                        maxDigitWidthUnits
                ).print();
            }

            if (output.pages() == 0) {
                output.addPage(A4.width(), A4.height());
                warnings.add(
                        NO_CONTENT_WARNING_CODE,
                        "Workbook has no visible sheet with printable "
                                + "content; a blank page was produced",
                        "workbook"
                );
            }

            List<RenderWarning> result = warnings.toList();
            RenderWarning missingGlyphWarning = fonts.missingGlyphWarning(
                    MISSING_GLYPH_WARNING_CODE,
                    "XLSX cell text"
            );

            if (missingGlyphWarning != null) {
                result.add(missingGlyphWarning);
            }

            result.addAll(fonts.fontSubstitutionWarnings(
                    FONT_SUBSTITUTED_WARNING_CODE,
                    METRIC_COMPATIBLE_FONT_WARNING_CODE,
                    "XLSX cell text"
            ));

            ByteArrayOutputStream bytes = RenderBudget.outputBuffer();
            document.write(bytes);

            return new RenderedPdf(
                    bytes.toByteArray(),
                    output.pages(),
                    result
            );
        } catch (IOException | RuntimeException exception) {
            throw new RenderException(
                    "Could not render XLSX as PDF",
                    exception
            );
        }
    }

    /**
     * Excel column widths are measured in widths of the widest digit of the
     * workbook's Normal font. On screen that width is a whole pixel at 96 DPI,
     * but a printed sheet uses the font's own advance rounded to the device
     * grid instead — a column is about 7% wider on paper than on screen.
     */
    private static float maxDigitWidthUnits(
            XSSFWorkbook workbook,
            RenderFontKit fonts
    ) {
        XSSFFont normal = workbook.getStylesSource().getFontAt(0);
        float size = normal == null || normal.getFontHeight() <= 0
                ? DEFAULT_FONT_SIZE
                : normal.getFontHeight() / 20.0f;
        RenderFontResource font = normal == null
                ? fonts.regular()
                : fonts.select(normal.getFontName(), normal.getBold(), normal.getItalic());
        /*
         * The digit is measured at the size the device grid holds, not at the
         * size the style asks for: 11pt becomes 92 units, and measuring at
         * 11pt instead loses the unit that separates a 46 unit digit from 47.
         */
        float sizeUnits = Math.round(size * DEVICE_UNITS_PER_POINT);
        float widest = 0.0f;

        for (char digit = '0'; digit <= '9'; digit++) {
            widest = Math.max(
                    widest,
                    font.width(String.valueOf(digit), sizeUnits)
            );
        }

        return Math.max(1.0f, Math.round(widest));
    }

    /**
     * Width in characters of a column the sheet leaves at its default, as
     * ECMA-376 defines it on the 96 DPI screen: the base width in maximum
     * digit widths, plus 5 pixels of padding and gridline, rounded up to a
     * multiple of 8 pixels. Calibri 11 (7 pixel digits): 8 characters are
     * 61 pixels, rounded to 64, so the column is 9.14 characters wide.
     *
     * <p>Measured on BACK THẬT THÁNG 4,5.xlsx, whose sheets set no default
     * width: Excel prints its default columns 426 device units wide; without
     * the rounding they came out at 407.</p>
     *
     * @param digitUnits maximum digit width of the Normal font on the
     *                   600 DPI print grid
     */
    static double defaultColumnCharacters(long base, float digitUnits) {
        int digitPixels = Math.max(1, (int) Math.floor(digitUnits * PIXELS_PER_DEVICE_UNIT + 1.0e-4));
        long pixels = base * digitPixels + 5;
        long rounded = (pixels + 7) / 8 * 8;

        return Math.floor((double) rounded / digitPixels * 256.0) / 256.0;
    }

    /**
     * Adjusts a number format where POI's formatter prints something
     * Excel does not (BACK THẬT THÁNG 4,5.xlsx, Excel en-US):
     * <ul>
     *   <li>built-in format 14 is Excel's short date {@code m/d/yyyy}
     *   ("6/4/2026"), not POI's {@code m/d/yy}; 22 likewise;</li>
     *   <li>a {@code ?} in the zero section of an accounting format
     *   ({@code _(* "-"??_)}) is a digit-wide space, so zero prints as
     *   "-" where POI printed "- 0".</li>
     * </ul>
     */
    static String excelFormat(int index, String format, double value) {
        if (index == 14) {
            return "m/d/yyyy";
        }

        if (index == 22) {
            return "m/d/yyyy h:mm";
        }

        if (value != 0.0 || format == null || format.indexOf('?') < 0) {
            return format;
        }

        StringBuilder result = new StringBuilder(format.length() + 8);
        int section = 0;
        boolean quoted = false;

        for (int position = 0; position < format.length(); position++) {
            char character = format.charAt(position);

            if (character == '\\' && !quoted && position + 1 < format.length()) {
                result.append(character).append(format.charAt(++position));
                continue;
            }

            if (character == '"') {
                quoted = !quoted;
            } else if (character == ';' && !quoted) {
                section++;
            } else if (character == '?' && !quoted && section == 2) {
                result.append("\\ ");
                continue;
            }

            result.append(character);
        }

        return section >= 2 ? result.toString() : format;
    }

    private static final class SheetPrinter {

        private final Output output;
        private final RenderFontKit fonts;
        private final RenderWarningCollector warnings;
        private final DataFormatter formatter;
        private final FormulaEvaluator evaluator;
        private final XSSFWorkbook workbook;
        private final XSSFSheet sheet;
        private final int sheetIndex;
        private final String sheetName;
        private final float maxDigitWidthUnits;
        private final boolean date1904;
        private final List<CellRangeAddress> mergedRegions;
        private final boolean hasPageSetup;
        private final Map<Integer, Float> columnWidths = new HashMap<>();
        private final Map<Integer, Float> rowHeights = new HashMap<>();
        private List<SheetPicture> pictures;

        private SheetPrinter(
                Output output,
                RenderFontKit fonts,
                RenderWarningCollector warnings,
                DataFormatter formatter,
                FormulaEvaluator evaluator,
                XSSFWorkbook workbook,
                int sheetIndex,
                float maxDigitWidthUnits
        ) {
            this.output = output;
            this.fonts = fonts;
            this.warnings = warnings;
            this.formatter = formatter;
            this.evaluator = evaluator;
            this.workbook = workbook;
            this.sheet = workbook.getSheetAt(sheetIndex);
            this.sheetIndex = sheetIndex;
            this.sheetName = sheet.getSheetName();
            this.maxDigitWidthUnits = maxDigitWidthUnits;
            this.date1904 = workbook.isDate1904();
            this.mergedRegions = sheet.getMergedRegions();
            /*
             * Captured before getPrintSetup(), which adds an empty
             * pageSetup element when the sheet has none.
             */
            this.hasPageSetup = sheet.getCTWorksheet().isSetPageSetup();
        }

        private void print() throws IOException {
            inspectSheetFeatures();

            CellRangeAddress usedRange = usedRange();

            if (usedRange == null) {
                return;
            }

            XSSFPrintSetup setup = sheet.getPrintSetup();
            PaperSize paper = paperSize(setup);
            float left = margin(PageMargin.LEFT);
            float right = margin(PageMargin.RIGHT);
            float top = margin(PageMargin.TOP);
            float bottom = margin(PageMargin.BOTTOM);
            float printableWidth = Math.max(
                    1.0f,
                    paper.width() - left - right
            );
            float printableHeight = Math.max(
                    1.0f,
                    paper.height() - top - bottom
            );

            for (CellRangeAddress area : printAreas(usedRange)) {
                float scale = scale(
                        setup,
                        area,
                        printableWidth,
                        printableHeight
                );

                printArea(
                        area,
                        setup,
                        paper,
                        new float[]{left, right, top, bottom},
                        printableWidth / scale,
                        printableHeight / scale,
                        scale
                );
            }
        }

        private void inspectSheetFeatures() {
            XSSFDrawing drawing = sheet.getDrawingPatriarch();

            long unsupported = drawing == null
                    ? 0
                    : drawing.getShapes().stream()
                    .filter(shape -> !(shape instanceof XSSFPicture))
                    .count();

            if (unsupported > 0) {
                warnings.add(
                        DRAWING_WARNING_CODE,
                        "Charts and shapes in worksheets are "
                                + "not rendered",
                        "sheet '" + sheetName + "' ("
                                + unsupported
                                + " object(s))"
                );
            }

            if (hasHeaderOrFooter()) {
                warnings.add(
                        HEADER_FOOTER_WARNING_CODE,
                        "Worksheet print headers and footers are not "
                                + "rendered",
                        "sheet '" + sheetName + "'"
                );
            }

            if (sheet.getSheetConditionalFormatting()
                    .getNumConditionalFormattings() > 0) {
                warnings.add(
                        CONDITIONAL_FORMATTING_WARNING_CODE,
                        "Conditional formatting is ignored; cells use "
                                + "their base style",
                        "sheet '" + sheetName + "'"
                );
            }

            if (sheet.isPrintRowAndColumnHeadings()) {
                warnings.add(
                        HEADINGS_WARNING_CODE,
                        "Printed row and column headings are not "
                                + "rendered",
                        "sheet '" + sheetName + "'"
                );
            }

            if (hasPageSetup
                    && sheet.getPrintSetup().getCellComment()
                    != PrintCellComments.NONE) {
                warnings.add(
                        COMMENTS_WARNING_CODE,
                        "Printed cell comments are not rendered",
                        "sheet '" + sheetName + "'"
                );
            }
        }

        private boolean hasHeaderOrFooter() {
            if (!sheet.getCTWorksheet().isSetHeaderFooter()) {
                return false;
            }

            CTHeaderFooter headerFooter =
                    sheet.getCTWorksheet().getHeaderFooter();

            return isNotBlank(headerFooter.getOddHeader())
                    || isNotBlank(headerFooter.getOddFooter())
                    || isNotBlank(headerFooter.getEvenHeader())
                    || isNotBlank(headerFooter.getEvenFooter())
                    || isNotBlank(headerFooter.getFirstHeader())
                    || isNotBlank(headerFooter.getFirstFooter());
        }

        /**
         * Returns the smallest range containing every cell with a value,
         * fill or border, visiting only cells stored in the file.
         */
        private CellRangeAddress usedRange() {
            int firstRow = Integer.MAX_VALUE;
            int lastRow = -1;
            int firstColumn = Integer.MAX_VALUE;
            int lastColumn = -1;

            for (var rowIterator = sheet.rowIterator();
                 rowIterator.hasNext(); ) {
                RenderBudget.checkpoint();
                XSSFRow row = (XSSFRow) rowIterator.next();

                for (Cell cell : row) {
                    if (!hasVisibleContent((XSSFCell) cell)) {
                        continue;
                    }

                    firstRow = Math.min(firstRow, row.getRowNum());
                    lastRow = Math.max(lastRow, row.getRowNum());
                    firstColumn = Math.min(
                            firstColumn,
                            cell.getColumnIndex()
                    );
                    lastColumn = Math.max(
                            lastColumn,
                            cell.getColumnIndex()
                    );
                }
            }

            for (CellRangeAddress region : mergedRegions) {
                if (lastRow < 0) {
                    break;
                }

                if (region.getFirstRow() <= lastRow
                        && region.getLastRow() >= firstRow
                        && region.getFirstColumn() <= lastColumn
                        && region.getLastColumn() >= firstColumn) {
                    lastRow = Math.max(lastRow, region.getLastRow());
                    lastColumn = Math.max(
                            lastColumn,
                            region.getLastColumn()
                    );
                }
            }

            return lastRow < 0
                    ? null
                    : new CellRangeAddress(
                    firstRow,
                    lastRow,
                    firstColumn,
                    lastColumn
            );
        }

        private List<CellRangeAddress> printAreas(
                CellRangeAddress usedRange
        ) {
            String printArea = workbook.getPrintArea(sheetIndex);

            if (printArea == null || printArea.isBlank()) {
                return List.of(usedRange);
            }

            List<CellRangeAddress> areas = new ArrayList<>();

            for (AreaReference reference
                    : AreaReference.generateContiguous(
                    SpreadsheetVersion.EXCEL2007,
                    printArea
            )) {
                CellReference first = reference.getFirstCell();
                CellReference last = reference.getLastCell();
                int firstRow = Math.max(0, first.getRow());
                int firstColumn = Math.max(0, first.getCol());

                /*
                 * Whole-row or whole-column areas are bounded by the used
                 * range so no page is built for millions of empty cells.
                 */
                int lastRow = Math.min(
                        last.getRow() < 0
                                ? usedRange.getLastRow()
                                : last.getRow(),
                        usedRange.getLastRow()
                );
                int lastColumn = Math.min(
                        last.getCol() < 0
                                ? usedRange.getLastColumn()
                                : last.getCol(),
                        usedRange.getLastColumn()
                );

                if (firstRow <= lastRow && firstColumn <= lastColumn) {
                    areas.add(new CellRangeAddress(
                            firstRow,
                            lastRow,
                            firstColumn,
                            lastColumn
                    ));
                }
            }

            return areas;
        }

        /**
         * Paper the sheet prints on.
         *
         * <p>A worksheet only carries a paper size once someone set one;
         * OOXML then defaults the attribute to Letter, but Excel prints on
         * whatever the current printer loads, and so does LibreOffice. On a
         * sheet that says nothing this renderer uses A4, the same paper the
         * unsupported-code branch below falls back to: measured against
         * Excel, a 60-row probe sheet with no {@code pageSetup} printed 50
         * rows on A4 where Letter fits 47, which is enough to push a
         * placeholder onto another page.</p>
         */
        private PaperSize paperSize(XSSFPrintSetup setup) {
            PaperSize paper = A4;

            if (hasPageSetup && statesPaperSize()) {
                int code = setup.getPaperSize();
                paper = PAPER_SIZES.get(code);

                if (paper == null) {
                    warnings.add(
                            PAPER_SIZE_WARNING_CODE,
                            "Unsupported paper size code; A4 is used",
                            "sheet '" + sheetName + "' (paperSize "
                                    + code + ")"
                    );
                    paper = A4;
                }
            }

            boolean landscape = hasPageSetup
                    && setup.getOrientation()
                    == PrintOrientation.LANDSCAPE;


            return landscape
                    ? new PaperSize(paper.height(), paper.width())
                    : paper;
        }

        /** Whether the sheet names a paper size rather than inheriting one. */
        private boolean statesPaperSize() {
            CTPageSetup pageSetup = sheet.getCTWorksheet().getPageSetup();

            return pageSetup != null && pageSetup.isSetPaperSize();
        }

        /**
         * Excel prints the header and footer inside the top and bottom
         * margins and never moves the cells for them: probe sheets with one,
         * three and five header lines, with a 72pt header font, and with a
         * header margin larger than the top margin all printed their first
         * row at the same place. So the header and footer margins are read
         * but not used, and only the four page margins bound the cells.
         */
        private float margin(PageMargin margin) {
            return (float) sheet.getMargin(margin) * POINTS_PER_INCH;
        }

        private float scale(
                XSSFPrintSetup setup,
                CellRangeAddress area,
                float printableWidth,
                float printableHeight
        ) {
            if (!sheet.getFitToPage()) {
                int percent = hasPageSetup
                        ? setup.getScale()
                        : 100;

                return clampScale(percent <= 0 ? 1.0f : percent / 100.0f);
            }

            float contentWidth = 0.0f;

            for (int column = area.getFirstColumn();
                 column <= area.getLastColumn();
                 column++) {
                contentWidth += columnWidth(column);
            }

            float contentHeight = 0.0f;

            for (int row = area.getFirstRow();
                 row <= area.getLastRow();
                 row++) {
                contentHeight += rowHeight(row);
            }

            float scale = 1.0f;
            int pagesWide = setup.getFitWidth();
            int pagesTall = setup.getFitHeight();

            if (pagesWide > 0 && contentWidth > 0.0f) {
                scale = Math.min(
                        scale,
                        (printableWidth - FIT_RESERVE_POINTS)
                                * pagesWide / contentWidth
                );
            }

            if (pagesTall > 0 && contentHeight > 0.0f) {
                scale = Math.min(
                        scale,
                        (printableHeight - FIT_RESERVE_POINTS)
                                * pagesTall / contentHeight
                );
            }

            return clampScale(wholePercent(scale));
        }

        /**
         * Excel only ever prints at a whole percentage, and truncates the
         * scale it computes for fit-to-page down to one.
         */
        private static float wholePercent(float scale) {
            return (float) (Math.floor(scale * 100.0) / 100.0);
        }

        private static float clampScale(float scale) {
            return Math.max(MIN_SCALE, Math.min(MAX_SCALE, scale));
        }

        private void printArea(
                CellRangeAddress area,
                XSSFPrintSetup setup,
                PaperSize paper,
                float[] margins,
                float availableWidth,
                float availableHeight,
                float scale
        ) throws IOException {
            CellRangeAddress titleRows = sheet.getRepeatingRows();
            CellRangeAddress titleColumns = sheet.getRepeatingColumns();

            List<Band> rowBands = bands(
                    area.getFirstRow(),
                    area.getLastRow(),
                    availableHeight,
                    this::rowHeight,
                    breaksBefore(sheet.getRowBreaks()),
                    titleRows == null ? -1 : titleRows.getFirstRow(),
                    titleRows == null ? -1 : titleRows.getLastRow()
            );
            List<Band> columnBands = bands(
                    area.getFirstColumn(),
                    area.getLastColumn(),
                    availableWidth,
                    this::columnWidth,
                    breaksBefore(sheet.getColumnBreaks()),
                    titleColumns == null
                            ? -1
                            : titleColumns.getFirstColumn(),
                    titleColumns == null
                            ? -1
                            : titleColumns.getLastColumn()
            );

            boolean overThenDown = hasPageSetup
                    && setup.getLeftToRight();
            // The grid is addressed by page number instead of listed: one
            // stray cell in XFD1048576 makes it ~21,000 x ~2,000 pages, a
            // list that alone ran a 512 MB heap out of memory before the
            // page limit could stop the render.
            PageGrid grid = new PageGrid(rowBands, columnBands, overThenDown);

            // Excel prints the whole page grid up to the last page with
            // content, blank pages included, and drops only the blank pages
            // after it (measured 22/09/2026, see ENGINEERING_NOTES.md).
            long last = grid.pageCount() - 1;

            while (last >= 0
                    && !pageHasContent(grid.rows(last), grid.columns(last))) {
                RenderBudget.checkpoint();
                last--;
            }

            for (long page = 0; page <= last; page++) {
                printPage(area, grid.rows(page), grid.columns(page),
                        paper, margins, scale);
            }
        }

        /**
         * Pages of a print area in Excel's print order: down then over, or
         * over then down.
         */
        private record PageGrid(
                List<Band> rowBands,
                List<Band> columnBands,
                boolean overThenDown
        ) {

            long pageCount() {
                return (long) rowBands.size() * columnBands.size();
            }

            Band rows(long page) {
                return rowBands.get((int) (overThenDown
                        ? page / columnBands.size()
                        : page % rowBands.size()));
            }

            Band columns(long page) {
                return columnBands.get((int) (overThenDown
                        ? page % columnBands.size()
                        : page / rowBands.size()));
            }
        }

        /**
         * Splits an index range into page bands at manual breaks and where
         * the next row or column no longer fits. Title rows or columns are
         * prepended to every band that starts after them.
         */
        private static List<Band> bands(
                int first,
                int last,
                float available,
                SizeFunction size,
                Set<Integer> manualBreaks,
                int titleFirst,
                int titleLast
        ) {
            List<Band> bands = new ArrayList<>();
            float titleExtent = 0.0f;

            if (titleFirst >= 0) {
                for (int index = titleFirst; index <= titleLast; index++) {
                    titleExtent += size.of(index);
                }
            }

            int start = first;

            while (start <= last) {
                boolean withTitles = titleFirst >= 0 && start > titleLast;
                float used = withTitles ? titleExtent : 0.0f;
                int end = start;

                for (int index = start; index <= last; index++) {
                    float extent = size.of(index);
                    boolean breakBefore = index > start
                            && (manualBreaks.contains(index)
                            || used + extent > available + FIT_EPSILON);

                    if (breakBefore) {
                        break;
                    }

                    used += extent;
                    end = index;
                }

                bands.add(Band.of(
                        withTitles ? titleFirst : -1,
                        withTitles ? titleLast : -1,
                        start,
                        end,
                        size
                ));
                start = end + 1;
            }

            return bands;
        }

        private void printPage(
                CellRangeAddress area,
                Band rows,
                Band columns,
                PaperSize paper,
                float[] margins,
                float scale
        ) throws IOException {
            float left = margins[0];
            float right = margins[1];
            float top = margins[2];
            float bottom = margins[3];
            float contentWidth = columns.extent() * scale;
            float contentHeight = rows.extent() * scale;
            float originX = left;
            float originY = paper.height() - top;

            if (sheet.getHorizontallyCenter()) {
                originX += Math.max(
                        0.0f,
                        (paper.width() - left - right - contentWidth) / 2
                );
            }

            if (sheet.getVerticallyCenter()) {
                originY -= Math.max(
                        0.0f,
                        (paper.height() - top - bottom - contentHeight) / 2
                );
            }

            PdfCanvas stream = output.addPage(paper.width(), paper.height());
            stream.transform(TransformMatrix.translation(originX, originY)
                    .multiply(TransformMatrix.scale(scale, scale)));

            new PageCanvas(stream, area, rows, columns).draw();
        }

        /** Pictures of the sheet, decoded once per sheet. */
        private List<SheetPicture> pictures() throws IOException {
            if (pictures != null) {
                return pictures;
            }

            pictures = new ArrayList<>();
            XSSFDrawing drawing = sheet.getDrawingPatriarch();

            if (drawing == null) {
                return pictures;
            }

            for (XSSFShape shape : drawing.getShapes()) {
                if (!(shape instanceof XSSFPicture picture)
                        || !(picture.getAnchor() instanceof XSSFClientAnchor anchor)
                        || picture.getPictureData() == null) {
                    continue;
                }

                float[] size = pictureSize(picture, anchor);

                if (size[0] <= 0.0f || size[1] <= 0.0f) {
                    continue;
                }

                pictures.add(new SheetPicture(
                        output.image(
                                picture.getPictureData().getData(),
                                "picture." + picture.getPictureData().suggestFileExtension()
                        ),
                        anchor.getRow1(),
                        anchor.getCol1(),
                        emuToPoints(anchor.getDx1()),
                        emuToPoints(anchor.getDy1()),
                        size[0],
                        size[1]
                ));
            }

            return pictures;
        }

        /**
         * Uses the shape extent (a:xfrm/a:ext); falls back to the distance
         * between the two anchor cells.
         */
        private float[] pictureSize(XSSFPicture picture, XSSFClientAnchor anchor) {
            var properties = picture.getCTPicture().getSpPr();

            if (properties != null && properties.isSetXfrm() && properties.getXfrm().isSetExt()
                    && properties.getXfrm().getExt().getCx() > 0
                    && properties.getXfrm().getExt().getCy() > 0) {
                return new float[]{
                        emuToPoints(properties.getXfrm().getExt().getCx()),
                        emuToPoints(properties.getXfrm().getExt().getCy())
                };
            }

            float width = emuToPoints(anchor.getDx2()) - emuToPoints(anchor.getDx1());
            float height = emuToPoints(anchor.getDy2()) - emuToPoints(anchor.getDy1());

            for (int column = anchor.getCol1(); column < anchor.getCol2(); column++) {
                width += columnWidth(column);
            }

            for (int row = anchor.getRow1(); row < anchor.getRow2(); row++) {
                height += rowHeight(row);
            }

            return new float[]{width, height};
        }

        private static float emuToPoints(long emu) {
            return emu / 12_700.0f;
        }

        private boolean pageHasContent(Band rows, Band columns) {
            try {
                for (SheetPicture picture : pictures()) {
                    if (rows.position(picture.row()) >= 0 && columns.position(picture.column()) >= 0) {
                        return true;
                    }
                }
            } catch (IOException ignored) {
                // An unreadable picture does not make the page printable; drawing reports the failure.
            }

            for (int row = rows.bodyFirst(); row <= rows.bodyLast(); row++) {
                XSSFRow sheetRow = sheet.getRow(row);

                if (sheetRow == null || rowHeight(row) <= 0.0f) {
                    continue;
                }

                for (Cell cell : sheetRow) {
                    int column = cell.getColumnIndex();

                    if (column >= columns.bodyFirst()
                            && column <= columns.bodyLast()
                            && columnWidth(column) > 0.0f
                            && hasVisibleContent((XSSFCell) cell)) {
                        return true;
                    }
                }
            }

            return false;
        }

        private boolean hasVisibleContent(XSSFCell cell) {
            XSSFCellStyle style = cell.getCellStyle();

            if (style != null
                    && (style.getFillPattern() != FillPatternType.NO_FILL
                    || style.getBorderTop() != BorderStyle.NONE
                    || style.getBorderBottom() != BorderStyle.NONE
                    || style.getBorderLeft() != BorderStyle.NONE
                    || style.getBorderRight() != BorderStyle.NONE)) {
                return true;
            }

            return !displayText(cell).isEmpty();
        }

        /**
         * Returns the text Excel displays for the cached cell value.
         */
        private String displayText(XSSFCell cell) {
            CellType type = cell.getCellType();

            if (type == CellType.FORMULA) {
                if (!cell.getCTCell().isSetV() && !evaluate(cell)) {
                    warnings.add(
                            FORMULA_CACHE_WARNING_CODE,
                            "Formula has no cached value and could not be "
                                    + "recalculated; the cell is rendered "
                                    + "empty",
                            location(cell)
                    );
                    return "";
                }

                type = cell.getCachedFormulaResultType();
            }

            XSSFCellStyle style = cell.getCellStyle();

            return switch (type) {
                case STRING -> stringValue(cell);
                case NUMERIC -> formatter.formatRawCellContents(
                        cell.getNumericCellValue(),
                        style == null ? 0 : style.getDataFormat(),
                        XlsxRenderer.excelFormat(
                                style == null ? 0 : style.getDataFormat(),
                                style == null
                                        ? "General"
                                        : style.getDataFormatString(),
                                cell.getNumericCellValue()
                        ),
                        date1904
                );
                case BOOLEAN -> cell.getBooleanCellValue()
                        ? "TRUE"
                        : "FALSE";
                case ERROR -> cell.getCTCell().isSetV()
                        ? cell.getCTCell().getV()
                        : "";
                default -> "";
            };
        }

        /**
         * Computes the result of a formula cell the workbook left without
         * one, and reports whether a result is now stored.
         */
        private boolean evaluate(XSSFCell cell) {
            if (evaluator == null) {
                return false;
            }

            RenderBudget.checkpoint();

            try {
                evaluator.evaluateFormulaCell(cell);
            } catch (RuntimeException exception) {
                return false;
            }

            return cell.getCTCell().isSetV();
        }

        private String stringValue(XSSFCell cell) {
            var richText = cell.getRichStringCellValue();

            if (richText.numFormattingRuns() > 1) {
                warnings.add(
                        RICH_TEXT_WARNING_CODE,
                        "Mixed run formatting inside a cell is rendered "
                                + "with the cell font",
                        location(cell)
                );
            }

            String text = richText.getString();
            XSSFCellStyle style = cell.getCellStyle();
            XSSFFont font = style == null ? null : style.getFont();

            return font == null
                    ? text
                    : vn.fisca.font.vietnamese.VietnameseLegacyFont.detect(font.getFontName())
                    .map(legacy -> legacy.toUnicode(text))
                    .orElse(text);
        }

        private String location(XSSFCell cell) {
            return sheetName + "!" + new CellReference(
                    cell.getRowIndex(),
                    cell.getColumnIndex()
            ).formatAsString();
        }

        private float rowHeight(int row) {
            return rowHeights.computeIfAbsent(row, index -> {
                XSSFRow sheetRow = sheet.getRow(index);

                if (sheetRow == null) {
                    return printedRowHeight(
                            sheet.getDefaultRowHeightInPoints()
                    );
                }

                return sheetRow.getZeroHeight()
                        ? 0.0f
                        : printedRowHeight(storedOrFittedHeight(sheetRow));
            });
        }

        /**
         * Excel fits a row without {@code customHeight} to its content when
         * it opens the file, but the fit depends on the machine's DPI, so
         * the stored {@code ht} — the fit on the author's machine — is kept.
         * Only a stale {@code ht}, one that misses the height of the content
         * by a whole line or more, is replaced by that height; DPI moves a
         * row by less than a line. See ENGINEERING_NOTES.md.
         */
        private float storedOrFittedHeight(XSSFRow row) {
            float stored = row.getHeightInPoints();

            if (row.getCTRow().getCustomHeight()) {
                return stored;
            }

            ContentHeight content = contentHeight(row);

            if (content == null
                    || Math.abs(stored - content.height())
                    < content.lineHeight()) {
                return stored;
            }

            return content.height();
        }

        /**
         * The height Excel fits a row to: the tallest of its text cells, each
         * as many lines as its text wraps to times the line height of its
         * font. Returns null when the row has no text Excel fits by, or has
         * text whose fit is not modelled (merged or rotated cells).
         */
        private ContentHeight contentHeight(XSSFRow row) {
            float height = 0.0f;
            float tallestLine = 0.0f;

            for (Cell sheetCell : row) {
                XSSFCell cell = (XSSFCell) sheetCell;
                String value = displayText(cell);

                if (value.isEmpty() || columnWidth(cell.getColumnIndex()) <= 0.0f) {
                    continue;
                }

                XSSFCellStyle style = cell.getCellStyle();

                if (mergedRegionAt(cell.getRowIndex(), cell.getColumnIndex())
                        != null
                        || style != null && style.getRotation() != 0) {
                    return null;
                }

                XSSFFont cellFont = style == null ? null : style.getFont();
                RenderFontResource font = pdfFont(cellFont);
                float fontSize = fontSize(cellFont);
                float lineHeight = fittedLineHeight(font, fontSize);
                int lines = 1;

                if (style != null && style.getWrapText()) {
                    float indent = style.getIndention()
                            * 3.0f * maxDigitWidthUnits * POINTS_PER_DEVICE_UNIT;
                    float innerWidth = Math.max(
                            1.0f,
                            columnWidth(cell.getColumnIndex())
                                    - 2 * CELL_PADDING - indent
                    );

                    lines = wrappedLines(value, font, fontSize, innerWidth)
                            .size();
                }

                height = Math.max(height, lines * lineHeight);
                tallestLine = Math.max(tallestLine, lineHeight);
            }

            return tallestLine > 0.0f
                    ? new ContentHeight(height, tallestLine)
                    : null;
        }

        private RenderFontResource pdfFont(XSSFFont cellFont) {
            return cellFont == null
                    ? fonts.regular()
                    : fonts.select(
                    cellFont.getFontName(),
                    cellFont.getBold(),
                    cellFont.getItalic()
            );
        }

        private static float fontSize(XSSFFont cellFont) {
            return cellFont == null || cellFont.getFontHeight() <= 0
                    ? DEFAULT_FONT_SIZE
                    : cellFont.getFontHeight() / 20.0f;
        }

        private List<String> wrappedLines(
                String value,
                RenderFontResource font,
                float fontSize,
                float innerWidth
        ) {
            List<String> lines = new ArrayList<>();

            for (String paragraph : value.split("\\r?\\n", -1)) {
                lines.addAll(wrapLine(
                        printable(paragraph, font),
                        font,
                        fontSize,
                        innerWidth
                ));
            }

            return lines;
        }

        /**
         * Excel draws a tab in a cell as the font's .notdef glyph and
         * moves back by the same width, so the tab takes no room.
         * Measured with Times New Roman: "X\tY" puts Y exactly where
         * "XY" does. Fonts rarely map U+0009 to a glyph, so it is
         * dropped here instead of being shown.
         */
        private String printable(String value, RenderFontResource font) {
            return fonts.printableWithFallback(
                    RenderFontKit.sanitize(value).replace("\t", ""),
                    font
            );
        }

        /**
         * The height of one line of text in a row Excel fits, as GDI
         * measures the font: the em rounded to whole pixels, the Windows
         * ascent and descent each rounded up, plus Excel's padding. Checked
         * against Excel's own fit at 192 DPI: Times New Roman 10 = 35 px
         * (13.125pt) and 12 = 40 px (15pt); at 96 DPI the same rule gives
         * the familiar 12.75pt and 15.75pt.
         */
        private static float fittedLineHeight(RenderFontResource font, float fontSize) {
            RenderFontResource.Vertical vertical = font.vertical();
            float ascent = vertical.ascent();
            float descent = Math.abs(vertical.descent());

            if (vertical.hasWindowsMetrics()) {
                ascent = vertical.windowsAscent();
                descent = vertical.windowsDescent();
            }

            float emPixels = Math.round(fontSize * FIT_DPI / POINTS_PER_INCH);
            float pixels = (float) Math.ceil(ascent / 1000 * emPixels)
                    + (float) Math.ceil(descent / 1000 * emPixels)
                    + FIT_PADDING_PIXELS;
            return pixels * POINTS_PER_INCH / FIT_DPI;
        }

        /**
         * Excel prints a row as a whole number of device units, fewer than its
         * stored height asks for; see {@link #ROW_UNITS_PER_POINT}.
         */
        private static float printedRowHeight(float storedPoints) {
            return (float) (Math.floor(storedPoints * ROW_UNITS_PER_POINT)
                    * POINTS_PER_DEVICE_UNIT);
        }

        /**
         * Converts an Excel character width to points. A printed column is a
         * whole number of device units wide, and the padding Excel adds on
         * screen is already part of the stored character width.
         */
        private float columnWidth(int column) {
            return columnWidths.computeIfAbsent(column, index -> {
                if (sheet.isColumnHidden(index)) {
                    return 0.0f;
                }

                CTCol definition = sheet.getColumnHelper()
                        .getColumn(index, false);
                double characters = definition != null
                        && definition.isSetWidth()
                        ? definition.getWidth()
                        : defaultColumnCharacters();
                double units = Math.floor(characters * maxDigitWidthUnits);

                return (float) (units * POINTS_PER_DEVICE_UNIT);
            });
        }

        private double defaultColumnCharacters() {
            CTSheetFormatPr format =
                    sheet.getCTWorksheet().getSheetFormatPr();

            if (format != null && format.isSetDefaultColWidth()) {
                return format.getDefaultColWidth();
            }

            long base = format != null && format.isSetBaseColWidth()
                    ? format.getBaseColWidth()
                    : 8;

            return XlsxRenderer.defaultColumnCharacters(base, maxDigitWidthUnits);
        }

        private CellRangeAddress mergedRegionAt(int row, int column) {
            for (CellRangeAddress region : mergedRegions) {
                if (region.isInRange(row, column)) {
                    return region;
                }
            }

            return null;
        }

        /**
         * Draws one page. Coordinates are sheet points with the origin at the
         * top-left of the printed range and y increasing downwards, so drawn
         * y values are negated.
         */
        private final class PageCanvas {

            private final PdfCanvas stream;
            private final CellRangeAddress area;
            private final Band rows;
            private final Band columns;
            private final List<CellRangeAddress> pageRegions =
                    new ArrayList<>();

            private PageCanvas(
                    PdfCanvas stream,
                    CellRangeAddress area,
                    Band rows,
                    Band columns
            ) {
                this.stream = stream;
                this.area = area;
                this.rows = rows;
                this.columns = columns;

                for (CellRangeAddress region : mergedRegions) {
                    if (rows.firstPosition(region.getFirstRow(),
                            region.getLastRow()) >= 0
                            && columns.firstPosition(
                            region.getFirstColumn(),
                            region.getLastColumn()) >= 0) {
                        pageRegions.add(region);
                    }
                }
            }

            private void draw() throws IOException {
                List<PlacedCell> cells = placedCells();
                RenderBudget.checkpoint();

                for (PlacedCell cell : cells) {
                    drawFill(cell);
                }

                if (sheet.isPrintGridlines()) {
                    drawGridlines();
                }

                for (PlacedCell cell : cells) {
                    drawText(cell);
                }

                drawSpilledInText();

                for (PlacedCell cell : cells) {
                    drawBorders(cell);
                }

                drawPictures();
            }

            /**
             * Draws pictures over the cells on the page that holds their
             * top-left anchor cell, offset within that cell and sized by the
             * picture's shape extent.
             */
            private void drawPictures() throws IOException {
                for (SheetPicture picture : pictures()) {
                    int rowPosition = rows.position(picture.row());
                    int columnPosition = columns.position(picture.column());

                    if (rowPosition < 0 || columnPosition < 0) {
                        continue;
                    }

                    float x = columns.offset(columnPosition)
                            + Math.min(picture.dx(), columns.size(columnPosition));
                    float y = rows.offset(rowPosition)
                            + Math.min(picture.dy(), rows.size(rowPosition));

                    stream.drawImage(
                            picture.image(),
                            x,
                            -(y + picture.height()),
                            picture.width(),
                            picture.height()
                    );
                }
            }

            private List<PlacedCell> placedCells() {
                List<PlacedCell> cells = new ArrayList<>();

                for (int rowPosition = 0;
                     rowPosition < rows.size();
                     rowPosition++) {
                    XSSFRow row = sheet.getRow(rows.index(rowPosition));

                    // Hidden rows and columns have zero size and print nothing.
                    if (row == null || rows.size(rowPosition) <= 0.0f) {
                        continue;
                    }

                    for (Cell cell : row) {
                        int columnPosition = columns.position(
                                cell.getColumnIndex()
                        );

                        if (columnPosition < 0
                                || columns.size(columnPosition) <= 0.0f) {
                            continue;
                        }

                        cells.add(new PlacedCell(
                                (XSSFCell) cell,
                                rowPosition,
                                columnPosition,
                                pageRegionAt(
                                        row.getRowNum(),
                                        cell.getColumnIndex()
                                )
                        ));
                    }
                }

                return cells;
            }

            private CellRangeAddress pageRegionAt(int row, int column) {
                for (CellRangeAddress region : pageRegions) {
                    if (region.isInRange(row, column)) {
                        return region;
                    }
                }

                return null;
            }

            private void drawFill(PlacedCell cell) throws IOException {
                XSSFCellStyle style = cell.cell().getCellStyle();

                if (style == null
                        || style.getFillPattern()
                        == FillPatternType.NO_FILL
                        || !cell.isAnchor()) {
                    return;
                }

                if (style.getFillPattern()
                        != FillPatternType.SOLID_FOREGROUND) {
                    warnings.add(
                            FILL_PATTERN_WARNING_CODE,
                            "Pattern fills are drawn as a solid "
                                    + "foreground colour",
                            location(cell.cell())
                    );
                }

                PdfColor color = rgb(
                        style.getFillForegroundXSSFColor(),
                        null
                );

                if (color == null) {
                    return;
                }

                Rect rect = cellRect(cell);
                stream.setFillColor(color);
                stream.rectangle(
                        rect.x(),
                        -(rect.y() + rect.height()),
                        rect.width(),
                        rect.height()
                );
                stream.fill();
            }

            private void drawGridlines() throws IOException {
                stream.setStrokeColor(0.75, 0.75, 0.75);
                stream.setLineWidth(0.5);
                stream.setLineDash(SOLID, 0.0);

                for (int position = 0; position <= rows.size(); position++) {
                    float y = position == rows.size()
                            ? rows.extent()
                            : rows.offset(position);
                    stream.moveTo(0.0f, -y);
                    stream.lineTo(columns.extent(), -y);
                }

                for (int position = 0;
                     position <= columns.size();
                     position++) {
                    float x = position == columns.size()
                            ? columns.extent()
                            : columns.offset(position);
                    stream.moveTo(x, 0.0f);
                    stream.lineTo(x, -rows.extent());
                }

                stream.stroke();
            }

            private void drawText(PlacedCell cell) throws IOException {
                if (!cell.isAnchor()) {
                    return;
                }

                boolean wrap = cell.cell().getCellStyle() != null
                        && cell.cell().getCellStyle().getWrapText();

                drawCellText(
                        cell.cell(),
                        cellRect(cell),
                        (rect, alignment, line, font, fontSize) ->
                                wrap || cell.region() != null
                                        ? rect
                                        : overflowRect(cell, rect, alignment,
                                        line, font, fontSize)
                );
            }

            /**
             * Unwrapped text of a cell on the neighbouring column band that
             * overflows across the page edge into empty cells of this page.
             * Excel prints it here too, at the same place in sheet
             * coordinates, clipped to the empty cells it runs into — so the
             * part past the break is not lost (measured with
             * {@code XLSX-SPILL-001}).
             */
            private void drawSpilledInText() throws IOException {
                for (int rowPosition = 0;
                     rowPosition < rows.size();
                     rowPosition++) {
                    XSSFRow row = sheet.getRow(rows.index(rowPosition));

                    if (row == null || rows.size(rowPosition) <= 0.0f) {
                        continue;
                    }

                    spillIn(row, rowPosition, -1);
                    spillIn(row, rowPosition, 1);
                }
            }

            /**
             * Draws the text spilling into this page from the nearest
             * non-empty cell before the band ({@code direction} −1) or after
             * it (+1), if it overflows that far.
             */
            private void spillIn(
                    XSSFRow row,
                    int rowPosition,
                    int direction
            ) throws IOException {
                int rowIndex = row.getRowNum();
                int edge = direction < 0
                        ? columns.bodyFirst()
                        : columns.bodyLast();

                if (!isEmptyCell(rowIndex, edge)) {
                    return;
                }

                // Sheet distance from this page's edge to the source cell.
                float distance = 0.0f;
                int column = edge + direction;

                while (column >= area.getFirstColumn()
                        && column <= area.getLastColumn()
                        && columns.position(column) < 0
                        && isEmptyCell(rowIndex, column)) {
                    distance += columnWidth(column);
                    column += direction;
                }

                if (column < area.getFirstColumn()
                        || column > area.getLastColumn()
                        || columns.position(column) >= 0
                        || mergedRegionAt(rowIndex, column) != null) {
                    return;
                }

                XSSFCell source = row.getCell(column);
                XSSFCellStyle style = source.getCellStyle();
                CellType type = source.getCellType() == CellType.FORMULA
                        ? source.getCachedFormulaResultType()
                        : source.getCellType();

                // Excel shows ### for numbers too wide for their cell.
                if (type != CellType.STRING
                        || style != null
                        && (style.getWrapText()
                        || style.getShrinkToFit()
                        || style.getRotation() != 0)) {
                    return;
                }

                HorizontalAlignment alignment =
                        horizontalAlignment(source, style);
                boolean spills = switch (alignment) {
                    case CENTER, CENTER_SELECTION -> true;
                    case LEFT -> direction < 0;
                    case RIGHT -> direction > 0;
                    default -> false;
                };

                if (!spills) {
                    return;
                }

                int edgePosition = columns.position(edge);
                float width = columnWidth(column);
                float x = direction < 0
                        ? columns.offset(edgePosition) - distance - width
                        : columns.offset(edgePosition)
                        + columns.size(edgePosition) + distance;
                Rect sourceRect = new Rect(
                        x,
                        rows.offset(rowPosition),
                        width,
                        rows.size(rowPosition)
                );

                drawCellText(
                        source,
                        sourceRect,
                        (rect, textAlignment, line, font, fontSize) ->
                                spillInClip(rect, textAlignment, line, font,
                                        fontSize, rowIndex, direction)
                );
            }

            /**
             * The empty cells of this page, from the edge the text comes in
             * at, that the text overflowing {@code rect} reaches into; null
             * when it does not reach this page.
             */
            private Rect spillInClip(
                    Rect rect,
                    HorizontalAlignment alignment,
                    String line,
                    RenderFontResource font,
                    float fontSize,
                    int row,
                    int direction
            ) {
                float width = fonts.width(line, font, fontSize);
                float start = switch (alignment) {
                    case RIGHT -> rect.x() + rect.width()
                            - CELL_PADDING - width;
                    case CENTER, CENTER_SELECTION ->
                            rect.x() + (rect.width() - width) / 2;
                    default -> rect.x() + CELL_PADDING;
                };
                float end = start + width;
                int first = columns.position(columns.bodyFirst());
                int last = columns.position(columns.bodyLast());

                if (direction < 0) {
                    int reach = first;

                    if (end + CELL_PADDING <= columns.offset(first)) {
                        return null;
                    }

                    while (reach < last
                            && end + CELL_PADDING
                            > columns.offset(reach) + columns.size(reach)
                            && isEmptyCell(row, columns.index(reach + 1))) {
                        reach++;
                    }

                    return new Rect(
                            columns.offset(first),
                            rect.y(),
                            spanWidth(first, reach),
                            rect.height()
                    );
                }

                int reach = last;

                if (start - CELL_PADDING
                        >= columns.offset(last) + columns.size(last)) {
                    return null;
                }

                while (reach > first
                        && start - CELL_PADDING < columns.offset(reach)
                        && isEmptyCell(row, columns.index(reach - 1))) {
                    reach--;
                }

                return new Rect(
                        columns.offset(reach),
                        rect.y(),
                        spanWidth(reach, last),
                        rect.height()
                );
            }

            /** Whether a cell has no text and is not part of a merged region. */
            private boolean isEmptyCell(int row, int column) {
                if (pageRegionAt(row, column) != null
                        || mergedRegionAt(row, column) != null) {
                    return false;
                }

                XSSFRow sheetRow = sheet.getRow(row);
                XSSFCell cell = sheetRow == null
                        ? null
                        : sheetRow.getCell(column);

                return cell == null || displayText(cell).isEmpty();
            }

            /**
             * Draws the text of {@code source} laid out in {@code rect},
             * clipped to what {@code clipping} returns for its first line,
             * nothing when that is null.
             */
            private void drawCellText(
                    XSSFCell source,
                    Rect rect,
                    TextClip clipping
            ) throws IOException {
                String value = displayText(source);

                if (value.isEmpty()) {
                    return;
                }

                XSSFCellStyle style = source.getCellStyle();
                XSSFFont cellFont = style == null ? null : style.getFont();
                RenderFontResource font = pdfFont(cellFont);
                float fontSize = fontSize(cellFont);
                boolean wrap = style != null && style.getWrapText();

                if (style != null && style.getRotation() != 0) {
                    warnings.add(
                            TEXT_ROTATION_WARNING_CODE,
                            "Rotated or stacked cell text is drawn "
                                    + "horizontally",
                            location(source)
                    );
                }

                HorizontalAlignment alignment = horizontalAlignment(
                        source,
                        style
                );
                float indent = style == null
                        ? 0.0f
                        : style.getIndention()
                        * 3.0f * maxDigitWidthUnits * POINTS_PER_DEVICE_UNIT;
                float innerWidth = Math.max(
                        1.0f,
                        rect.width() - 2 * CELL_PADDING - indent
                );

                List<String> lines = new ArrayList<>();

                if (wrap) {
                    lines.addAll(wrappedLines(value, font, fontSize, innerWidth));
                } else {
                    String line = printable(
                            value.replaceAll("\\r?\\n", " "),
                            font
                    );
                    float width = fonts.width(line, font, fontSize);

                    if (style != null
                            && style.getShrinkToFit()
                            && width > innerWidth) {
                        fontSize *= innerWidth / width;
                    }

                    lines.add(line);
                }

                Rect clip = clipping.clip(rect, alignment, lines.get(0),
                        font, fontSize);

                if (clip == null) {
                    return;
                }

                RenderFontResource.Vertical metrics = font.vertical();
                float ascent = metrics.ascent()
                        / 1000.0f * fontSize;
                float descent = Math.abs(
                        metrics.descent()
                ) / 1000.0f * fontSize;
                float lineHeight = ascent + descent;
                float textHeight = lineHeight * lines.size();
                VerticalAlignment vertical = style == null
                        ? VerticalAlignment.BOTTOM
                        : style.getVerticalAlignment();
                float firstTop = switch (vertical) {
                    case TOP, JUSTIFY, DISTRIBUTED -> rect.y() + 1.0f;
                    case CENTER -> rect.y()
                            + (rect.height() - textHeight) / 2;
                    default -> rect.y() + rect.height() - textHeight - 1.0f;
                };
                PdfColor color = rgb(
                        cellFont == null ? null : cellFont.getXSSFColor(),
                        BLACK
                );

                stream.saveState();
                stream.rectangle(
                        clip.x(),
                        -(clip.y() + clip.height()),
                        clip.width(),
                        clip.height()
                );
                stream.clip();

                float italicOverhang = italicOverhang(font, fontSize);

                for (int index = 0; index < lines.size(); index++) {
                    String line = lines.get(index);
                    float width = fonts.width(line, font, fontSize);
                    float x = switch (alignment) {
                        case RIGHT -> rect.x() + rect.width()
                                - CELL_PADDING - indent - width
                                - italicOverhang;
                        case CENTER, CENTER_SELECTION, DISTRIBUTED ->
                                rect.x() + (rect.width() - width) / 2;
                        default -> rect.x() + CELL_PADDING + indent;
                    };
                    float baseline = -(firstTop
                            + ascent
                            + index * lineHeight);

                    if (!line.isEmpty()) {
                        // Characters the cell's font lacks (Chinese, Thai, symbols) use a fallback font.
                        float pieceX = x;

                        for (RenderFontKit.Piece piece : fonts.withGlyphFallback(line, font)) {
                            stream.beginText();
                            stream.setFont(piece.font().pdfFont(), fontSize);
                            stream.setFillColor(color);
                            stream.moveText(pieceX, baseline);
                            stream.showText(piece.text());
                            stream.endText();
                            pieceX += piece.font().width(piece.text(), fontSize);
                        }
                    }

                    drawTextDecoration(
                            cellFont,
                            color,
                            x,
                            baseline,
                            width,
                            fontSize
                    );
                }

                stream.restoreState();
            }

            /**
             * Excel keeps the slanted ink of an italic glyph inside the cell,
             * so right aligned italic text stops short of the edge by about
             * the overhang of its cap height — 2.2pt for Times New Roman
             * Italic at 12pt, where upright text stops at the padding.
             */
            private static float italicOverhang(
                    RenderFontResource font,
                    float fontSize
            ) {
                RenderFontResource.Vertical vertical = font.vertical();

                if (vertical.italicAngle() == 0.0f) {
                    return 0.0f;
                }

                float capHeight = vertical.capHeight() > 0.0f
                        ? vertical.capHeight()
                        : 700.0f;

                return (float) Math.tan(Math.toRadians(
                        Math.abs(vertical.italicAngle())
                )) * capHeight / 1000.0f * fontSize;
            }

            private void drawTextDecoration(
                    XSSFFont font,
                    PdfColor color,
                    float x,
                    float baseline,
                    float width,
                    float fontSize
            ) throws IOException {
                if (font == null || width <= 0.0f) {
                    return;
                }

                float thickness = Math.max(0.5f, fontSize * 0.05f);
                stream.setFillColor(color);

                if (font.getUnderline() != 0) {
                    stream.rectangle(
                            x,
                            baseline - fontSize * 0.12f,
                            width,
                            thickness
                    );
                    stream.fill();
                }

                if (font.getStrikeout()) {
                    stream.rectangle(
                            x,
                            baseline + fontSize * 0.28f,
                            width,
                            thickness
                    );
                    stream.fill();
                }
            }

            /**
             * Lets unwrapped text spill into empty neighbouring cells on the
             * same page, as Excel does.
             */
            private Rect overflowRect(
                    PlacedCell cell,
                    Rect rect,
                    HorizontalAlignment alignment,
                    String line,
                    RenderFontResource font,
                    float fontSize
            ) {
                float needed = fonts.width(line, font, fontSize)
                        + 2 * CELL_PADDING;

                if (needed <= rect.width()) {
                    return rect;
                }

                int row = cell.cell().getRowIndex();
                IntPredicate empty = position ->
                        isEmptyCell(row, columns.index(position));

                int first = cell.columnPosition();
                int last = cell.columnPosition();
                boolean extendRight = alignment != HorizontalAlignment.RIGHT;
                boolean extendLeft = alignment == HorizontalAlignment.RIGHT
                        || alignment == HorizontalAlignment.CENTER
                        || alignment == HorizontalAlignment.CENTER_SELECTION;

                while (spanWidth(first, last) < needed) {
                    boolean grew = false;

                    if (extendRight
                            && last + 1 < columns.size()
                            && empty.test(last + 1)) {
                        last++;
                        grew = true;
                    }

                    if (extendLeft
                            && first > 0
                            && empty.test(first - 1)) {
                        first--;
                        grew = true;
                    }

                    if (!grew) {
                        break;
                    }
                }

                return new Rect(
                        columns.offset(first),
                        rect.y(),
                        spanWidth(first, last),
                        rect.height()
                );
            }

            private float spanWidth(int first, int last) {
                return columns.offset(last)
                        + columns.size(last)
                        - columns.offset(first);
            }

            private void drawBorders(PlacedCell cell) throws IOException {
                XSSFCellStyle style = cell.cell().getCellStyle();

                if (style == null) {
                    return;
                }

                CellRangeAddress region = cell.region();
                int row = cell.cell().getRowIndex();
                int column = cell.cell().getColumnIndex();
                float x = columns.offset(cell.columnPosition());
                float y = rows.offset(cell.rowPosition());
                float width = columns.size(cell.columnPosition());
                float height = rows.size(cell.rowPosition());

                if (region == null || row == region.getFirstRow()) {
                    drawEdge(style.getBorderTop(),
                            style.getTopBorderXSSFColor(),
                            x, y, x + width, y, false);
                }

                if (region == null || row == region.getLastRow()) {
                    drawEdge(style.getBorderBottom(),
                            style.getBottomBorderXSSFColor(),
                            x, y + height, x + width, y + height, false);
                }

                if (region == null || column == region.getFirstColumn()) {
                    drawEdge(style.getBorderLeft(),
                            style.getLeftBorderXSSFColor(),
                            x, y, x, y + height, true);
                }

                if (region == null || column == region.getLastColumn()) {
                    drawEdge(style.getBorderRight(),
                            style.getRightBorderXSSFColor(),
                            x + width, y, x + width, y + height, true);
                }
            }

            private void drawEdge(
                    BorderStyle border,
                    XSSFColor borderColor,
                    float x1,
                    float y1,
                    float x2,
                    float y2,
                    boolean vertical
            ) throws IOException {
                if (border == null || border == BorderStyle.NONE) {
                    return;
                }

                PdfColor color = rgb(borderColor, BLACK);
                float width = switch (border) {
                    case HAIR -> 0.25f;
                    case MEDIUM, MEDIUM_DASHED, MEDIUM_DASH_DOT,
                         MEDIUM_DASH_DOT_DOT, SLANTED_DASH_DOT -> 1.5f;
                    case THICK -> 2.25f;
                    default -> 0.75f;
                };
                double[] dash = switch (border) {
                    case DOTTED, HAIR -> new double[]{1.0, 1.0};
                    case DASHED, MEDIUM_DASHED -> new double[]{3.0, 1.5};
                    case DASH_DOT, MEDIUM_DASH_DOT, SLANTED_DASH_DOT ->
                            new double[]{3.0, 1.5, 1.0, 1.5};
                    case DASH_DOT_DOT, MEDIUM_DASH_DOT_DOT -> new double[]{
                            3.0, 1.5, 1.0, 1.5, 1.0, 1.5};
                    default -> SOLID;
                };

                stream.setStrokeColor(color);
                stream.setLineDash(dash, 0.0);

                if (border == BorderStyle.DOUBLE) {
                    float offset = 0.75f;
                    float dx = vertical ? offset : 0.0f;
                    float dy = vertical ? 0.0f : offset;
                    stream.setLineWidth(0.5);
                    stroke(x1 - dx, y1 - dy, x2 - dx, y2 - dy);
                    stroke(x1 + dx, y1 + dy, x2 + dx, y2 + dy);
                } else {
                    stream.setLineWidth(width);
                    stroke(x1, y1, x2, y2);
                }

                stream.setLineDash(SOLID, 0.0);
            }

            private void stroke(float x1, float y1, float x2, float y2)
                    throws IOException {
                stream.moveTo(x1, -y1);
                stream.lineTo(x2, -y2);
                stream.stroke();
            }

            /**
             * Returns the cell box, or the visible part of its merged region
             * on this page.
             */
            private Rect cellRect(PlacedCell cell) {
                CellRangeAddress region = cell.region();

                if (region == null) {
                    return new Rect(
                            columns.offset(cell.columnPosition()),
                            rows.offset(cell.rowPosition()),
                            columns.size(cell.columnPosition()),
                            rows.size(cell.rowPosition())
                    );
                }

                int firstColumn = columns.firstPosition(
                        region.getFirstColumn(),
                        region.getLastColumn()
                );
                int lastColumn = columns.lastPosition(
                        region.getFirstColumn(),
                        region.getLastColumn()
                );
                int firstRow = rows.firstPosition(
                        region.getFirstRow(),
                        region.getLastRow()
                );
                int lastRow = rows.lastPosition(
                        region.getFirstRow(),
                        region.getLastRow()
                );

                return new Rect(
                        columns.offset(firstColumn),
                        rows.offset(firstRow),
                        columns.offset(lastColumn)
                                + columns.size(lastColumn)
                                - columns.offset(firstColumn),
                        rows.offset(lastRow)
                                + rows.size(lastRow)
                                - rows.offset(firstRow)
                );
            }
        }

        private HorizontalAlignment horizontalAlignment(
                XSSFCell cell,
                XSSFCellStyle style
        ) {
            HorizontalAlignment alignment = style == null
                    ? HorizontalAlignment.GENERAL
                    : style.getAlignment();

            CellType type = cell.getCellType() == CellType.FORMULA
                    ? cell.getCachedFormulaResultType()
                    : cell.getCellType();

            // A repeat-fill (*) number format such as accounting pads the cell, pushing the number right.
            if (type == CellType.NUMERIC && style != null && hasRepeatFill(style.getDataFormatString())) {
                return HorizontalAlignment.RIGHT;
            }

            if (alignment != HorizontalAlignment.GENERAL) {
                return alignment;
            }

            return switch (type) {
                case NUMERIC -> HorizontalAlignment.RIGHT;
                case BOOLEAN, ERROR -> HorizontalAlignment.CENTER;
                default -> HorizontalAlignment.LEFT;
            };
        }

        private List<String> wrapLine(
                String text,
                RenderFontResource font,
                float fontSize,
                float width
        ) {
            List<String> lines = new ArrayList<>();

            if (text.isEmpty()) {
                lines.add("");
                return lines;
            }

            StringBuilder current = new StringBuilder();

            for (String word : text.split(" ", -1)) {
                String candidate = current.isEmpty()
                        ? word
                        : current + " " + word;

                if (fonts.width(candidate, font, fontSize) <= width) {
                    current.setLength(0);
                    current.append(candidate);
                    continue;
                }

                if (!current.isEmpty()) {
                    lines.add(current.toString());
                    current.setLength(0);
                }

                String remaining = word;

                while (fonts.width(remaining, font, fontSize) > width
                        && remaining.codePointCount(
                        0, remaining.length()) > 1) {
                    int end = remaining.offsetByCodePoints(0, 1);

                    while (end < remaining.length()) {
                        int next = remaining.offsetByCodePoints(end, 1);

                        if (fonts.width(remaining.substring(0, next), font, fontSize)
                                > width) {
                            break;
                        }

                        end = next;
                    }

                    lines.add(remaining.substring(0, end));
                    remaining = remaining.substring(end);
                }

                current.append(remaining);
            }

            lines.add(current.toString());
            return lines;
        }

        private static PdfColor rgb(XSSFColor color, PdfColor fallback) {
            if (color == null || color.isAuto()) {
                return fallback;
            }

            byte[] value;

            try {
                value = color.getRGBWithTint();

                if (value == null) {
                    value = color.getRGB();
                }
            } catch (RuntimeException unresolved) {
                value = null;
            }

            if (value == null || value.length < 3) {
                return fallback;
            }

            int offset = value.length - 3;

            return new PdfColor(
                    (value[offset] & 0xff) / 255.0f,
                    (value[offset + 1] & 0xff) / 255.0f,
                    (value[offset + 2] & 0xff) / 255.0f
            );
        }

        /**
         * POI reports a manual break as the last index before it; returns
         * the first index of each following page instead.
         */
        private static Set<Integer> breaksBefore(int[] breaksAfter) {
            return Arrays.stream(breaksAfter)
                    .map(index -> index + 1)
                    .boxed()
                    .collect(Collectors.toSet());
        }

        /** Whether a number format repeats a character (*x) outside quotes and escapes. */
        private static boolean hasRepeatFill(String format) {
            if (format == null) {
                return false;
            }

            boolean quoted = false;

            for (int index = 0; index < format.length(); index++) {
                char current = format.charAt(index);

                if (current == '"') {
                    quoted = !quoted;
                } else if (!quoted && (current == '\\' || current == '_')) {
                    index++;
                } else if (!quoted && current == '*') {
                    return true;
                }
            }

            return false;
        }

        private static boolean isNotBlank(String value) {
            return value != null && !value.isBlank();
        }
    }

    /**
     * The output document and what every sheet drawn on it shares: the page count and the pictures already
     * embedded, by content (POI hands out a fresh copy of the picture bytes on every call).
     */
    private static final class Output {

        private final PdfDocumentHandle document;
        private final Map<ByteBuffer, PdfImage> images = new HashMap<>();
        private int pages;

        private Output(PdfDocumentHandle document) {
            this.document = document;
        }

        private int pages() {
            return pages;
        }

        private PdfCanvas addPage(float width, float height) {
            PdfCanvas canvas = document.addPage(width, height).canvas();
            RenderBudget.pageAdded(++pages);
            return canvas;
        }

        private PdfImage image(byte[] bytes, String name) throws IOException {
            ByteBuffer key = ByteBuffer.wrap(bytes);
            PdfImage image = images.get(key);

            if (image == null) {
                image = RenderImages.create(document, bytes, name);
                images.put(key, image);
            }

            return image;
        }
    }

    @FunctionalInterface
    private interface SizeFunction {
        float of(int index);
    }

    /** Where the text of a cell laid out in {@code rect} may show on the page. */
    @FunctionalInterface
    private interface TextClip {
        Rect clip(
                Rect rect,
                HorizontalAlignment alignment,
                String line,
                RenderFontResource font,
                float fontSize
        );
    }

    /**
     * Rows or columns printed on one page: optional repeated titles followed
     * by a contiguous body range, all in ascending sheet order.
     */
    private record Band(
            int[] indices,
            float[] offsets,
            float[] sizes,
            float extent,
            int bodyFirst,
            int bodyLast
    ) {
        private static Band of(
                int titleFirst,
                int titleLast,
                int bodyFirst,
                int bodyLast,
                SizeFunction size
        ) {
            int titleCount = titleFirst < 0 ? 0 : titleLast - titleFirst + 1;
            int count = titleCount + bodyLast - bodyFirst + 1;
            int[] indices = new int[count];
            float[] offsets = new float[count];
            float[] sizes = new float[count];
            float extent = 0.0f;

            for (int position = 0; position < count; position++) {
                int index = position < titleCount
                        ? titleFirst + position
                        : bodyFirst + position - titleCount;
                indices[position] = index;
                offsets[position] = extent;
                sizes[position] = size.of(index);
                extent += sizes[position];
            }

            return new Band(
                    indices,
                    offsets,
                    sizes,
                    extent,
                    bodyFirst,
                    bodyLast
            );
        }

        private int size() {
            return indices.length;
        }

        private int index(int position) {
            return indices[position];
        }

        private float offset(int position) {
            return offsets[position];
        }

        private float size(int position) {
            return sizes[position];
        }

        private int position(int index) {
            int position = Arrays.binarySearch(indices, index);
            return position < 0 ? -1 : position;
        }

        private int firstPosition(int firstIndex, int lastIndex) {
            for (int position = 0; position < indices.length; position++) {
                if (indices[position] >= firstIndex
                        && indices[position] <= lastIndex) {
                    return position;
                }
            }

            return -1;
        }

        private int lastPosition(int firstIndex, int lastIndex) {
            for (int position = indices.length - 1;
                 position >= 0;
                 position--) {
                if (indices[position] >= firstIndex
                        && indices[position] <= lastIndex) {
                    return position;
                }
            }

            return -1;
        }
    }

    private record SheetPicture(
            PdfImage image,
            int row,
            int column,
            float dx,
            float dy,
            float width,
            float height
    ) {
    }

    private record PlacedCell(
            XSSFCell cell,
            int rowPosition,
            int columnPosition,
            CellRangeAddress region
    ) {
        /**
         * Only the top-left cell of a merged region carries its value and
         * fill.
         */
        private boolean isAnchor() {
            return region == null
                    || (cell.getRowIndex() == region.getFirstRow()
                    && cell.getColumnIndex() == region.getFirstColumn());
        }
    }

    private record ContentHeight(float height, float lineHeight) {
    }

    private record Rect(float x, float y, float width, float height) {
    }

    private record PaperSize(float width, float height) {
    }
}
