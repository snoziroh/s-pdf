package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFHeaderFooter;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTP;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Detects DOCX features that the current renderer does not draw and reports
 * them as stable render warnings instead of dropping them silently.
 */
final class DocxUnsupportedFeatureDetector {

    static final String EQUATION_WARNING_CODE =
            "DOCX_UNSUPPORTED_EQUATION";

    static final String PAGE_NUMBER_FORMAT_WARNING_CODE =
            "DOCX_PAGE_NUMBER_FORMAT_UNSUPPORTED";

    static final String FLOATING_IMAGE_WARNING_CODE =
            "DOCX_FLOATING_IMAGE_WITHOUT_WRAPPING";

    static final String UNSUPPORTED_DRAWING_WARNING_CODE =
            "DOCX_UNSUPPORTED_DRAWING";

    static final String TRACKED_CHANGES_WARNING_CODE =
            "DOCX_TRACKED_CHANGES_ACCEPTED";

    static final String NOTES_WARNING_CODE =
            "DOCX_NOTES_NOT_RENDERED";

    static final String HEADER_FOOTER_DRAWING_WARNING_CODE =
            "DOCX_HEADER_FOOTER_DRAWING_NOT_RENDERED";

    static final String COLUMNS_WARNING_CODE =
            "DOCX_COLUMNS_APPROXIMATED";

    static final String PAGE_BORDERS_WARNING_CODE =
            "DOCX_PAGE_BORDERS_NOT_RENDERED";

    static final String LINE_NUMBERS_WARNING_CODE =
            "DOCX_LINE_NUMBERS_NOT_RENDERED";

    static final String VERTICAL_TEXT_WARNING_CODE =
            "DOCX_VERTICAL_TEXT_DRAWN_HORIZONTALLY";

    static final String FRAME_WARNING_CODE =
            "DOCX_FRAME_LAID_OUT_INLINE";

    /** Text directions whose lines run horizontally, in transitional and strict notation. */
    private static final Set<String> HORIZONTAL_TEXT_DIRECTIONS =
            Set.of("lrTb", "lrTbV", "tb", "tbV");

    private static final String MATH_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/math";

    private static final String WORD_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "wordprocessingml/2006/main";

    private static final String PICTURE_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "drawingml/2006/picture";

    private static final String VML_NAMESPACE =
            "urn:schemas-microsoft-com:vml";

    private static final String WORDPROCESSING_DRAWING_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "drawingml/2006/wordprocessingDrawing";

    private static final String MARKUP_COMPATIBILITY_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "markup-compatibility/2006";

    private final List<RenderWarning> warnings =
            new ArrayList<>();

    void inspectBodyParagraph(
            XWPFParagraph paragraph,
            int paragraphIndex
    ) {
        Node node = paragraph.getCTP().getDomNode();

        String location =
                "DOCX body paragraph "
                        + (paragraphIndex + 1);

        int equationCount = equationCount(node);

        if (equationCount > 0) {
            addEquationWarning(
                    location,
                    equationCount
            );
        }

        inspectContent(
                node,
                false,
                location
        );
    }

    void inspectBodyTable(
            XWPFTable table,
            int tableIndex
    ) {
        List<XWPFTableRow> rows = DocxTableLayouter.rowsOf(table);

        for (int rowIndex = 0;
             rowIndex < rows.size();
             rowIndex++) {
            List<XWPFTableCell> cells =
                    DocxTableLayouter.cellsOf(rows.get(rowIndex));

            for (int cellIndex = 0;
                 cellIndex < cells.size();
                 cellIndex++) {
                Node cellNode = cells.get(cellIndex)
                        .getCTTc()
                        .getDomNode();

                String location =
                        "DOCX body table "
                                + (tableIndex + 1)
                                + " row "
                                + (rowIndex + 1)
                                + " cell "
                                + (cellIndex + 1);

                /*
                 * Scanning the whole cell also covers equations inside
                 * nested tables.
                 */
                int equationCount =
                        equationCount(cellNode);

                if (equationCount > 0) {
                    addEquationWarning(
                            location,
                            equationCount
                    );
                }

                inspectContent(
                        cellNode,
                        true,
                        location
                );
            }
        }
    }

    void inspectBodyContentControl(
            CTSdtBlock contentControl,
            int contentControlIndex
    ) {
        Node node = contentControl.getDomNode();

        String location =
                "DOCX body content control "
                        + (contentControlIndex + 1);

        int equationCount = equationCount(node);

        if (equationCount > 0) {
            addEquationWarning(
                    location,
                    equationCount
            );
        }

        inspectContent(
                node,
                false,
                location
        );
    }

    void inspectHeadersAndFooters(
            XWPFDocument document
    ) {
        for (XWPFHeaderFooter header
                : document.getHeaderList()) {
            inspectHeaderFooter(
                    header,
                    "header"
            );
        }

        for (XWPFHeaderFooter footer
                : document.getFooterList()) {
            inspectHeaderFooter(
                    footer,
                    "footer"
            );
        }
    }

    private void inspectHeaderFooter(
            XWPFHeaderFooter headerFooter,
            String kind
    ) {
        Node node = headerFooter
                ._getHdrFtr()
                .getDomNode();

        if (!(node instanceof Element element)) {
            return;
        }

        ContentFindings findings = new ContentFindings();

        scanContent(element, false, findings);

        int drawingCount = findings.unsupportedDrawings;

        if (drawingCount > 0) {
            warnings.add(new RenderWarning(
                    HEADER_FOOTER_DRAWING_WARNING_CODE,
                    "DOCX "
                            + kind
                            + " part "
                            + headerFooter.getPackagePart()
                            .getPartName()
                            .getName()
                            + " contains "
                            + drawingCount
                            + " drawing object(s) such as charts, text "
                            + "boxes or complex shapes that are not "
                            + "rendered"
            ));
        }
    }

    /**
     * Reports sections whose page numbers use a format other than decimal.
     * PAGE fields are always rendered as decimal numbers.
     */
    void inspectSections(
            XWPFDocument document
    ) {
        List<CTSectPr> sections =
                new ArrayList<>();

        for (XWPFParagraph paragraph
                : document.getParagraphs()) {
            CTP ctParagraph = paragraph.getCTP();

            if (ctParagraph.isSetPPr()
                    && ctParagraph.getPPr().isSetSectPr()) {
                sections.add(
                        ctParagraph.getPPr().getSectPr()
                );
            }
        }

        if (document.getDocument()
                .getBody()
                .isSetSectPr()) {
            sections.add(
                    document.getDocument()
                            .getBody()
                            .getSectPr()
            );
        }

        for (int index = 0;
             index < sections.size();
             index++) {
            Node section = sections.get(index).getDomNode();
            String location = "DOCX section " + (index + 1);
            String format = pageNumberFormat(section);

            if (format != null
                    && !format.equals("decimal")) {
                warnings.add(new RenderWarning(
                        PAGE_NUMBER_FORMAT_WARNING_CODE,
                        location
                                + " uses page number format "
                                + format
                                + "; page numbers are rendered "
                                + "as decimal"
                ));
            }

            Node next = index + 1 < sections.size() ? sections.get(index + 1).getDomNode() : null;
            inspectSectionLayout(section, next, location);
        }
    }

    /**
     * Section properties the page composer does not apply, or applies only
     * approximately. Columns are filled one after another: text of unequal
     * columns is laid out at the widest column's width, and columns are not
     * balanced where a continuous section follows, as Word does.
     */
    private void inspectSectionLayout(Node section, Node next, String location) {
        Element columns = DocxStyles.child(section, "cols");
        Integer columnCount = DocxStyles.integer(DocxStyles.attr(columns, "num"));

        if (columnCount != null && columnCount > 1) {
            String equalWidth = DocxStyles.attr(columns, "equalWidth");
            boolean unequal = "0".equals(equalWidth) || "false".equals(equalWidth) || "off".equals(equalWidth);
            boolean balanced = next != null && "continuous".equals(
                    DocxStyles.attr(DocxStyles.child(next, "type"), "val"));

            if (unequal || balanced) {
                warnings.add(new RenderWarning(
                        COLUMNS_WARNING_CODE,
                        location + " has " + columnCount + " text columns; "
                                + (unequal
                                ? "text is wrapped at the widest column's width"
                                : "they are filled one after another")
                                + (balanced ? " and not balanced before the next section" : "")
                ));
            }
        }

        Element borders = DocxStyles.child(section, "pgBorders");

        if (borders != null && hasElementChild(borders)) {
            warnings.add(new RenderWarning(
                    PAGE_BORDERS_WARNING_CODE,
                    location + " has page borders; they are not rendered"
            ));
        }

        Element lineNumbers = DocxStyles.child(section, "lnNumType");

        if (lineNumbers != null
                && !"0".equals(DocxStyles.attr(lineNumbers, "countBy"))) {
            warnings.add(new RenderWarning(
                    LINE_NUMBERS_WARNING_CODE,
                    location + " numbers its lines; line numbers are "
                            + "not rendered"
            ));
        }

        String direction = DocxStyles.attr(DocxStyles.child(section, "textDirection"), "val");

        if (isVertical(direction)) {
            warnings.add(new RenderWarning(
                    VERTICAL_TEXT_WARNING_CODE,
                    location + " uses vertical text direction " + direction
                            + "; text is drawn horizontally"
            ));
        }
    }

    private static boolean isVertical(String direction) {
        return direction != null
                && !direction.isBlank()
                && !HORIZONTAL_TEXT_DIRECTIONS.contains(direction.trim());
    }

    private static boolean hasElementChild(Element element) {
        NodeList children = element.getChildNodes();

        for (int index = 0; index < children.getLength(); index++) {
            if (children.item(index) instanceof Element) {
                return true;
            }
        }

        return false;
    }

    private String pageNumberFormat(Node section) {
        NodeList children = section.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            Node child = children.item(index);

            if (!(child instanceof Element element)
                    || !"pgNumType".equals(
                    child.getLocalName()
            )) {
                continue;
            }

            String format = element.getAttributeNS(
                    WORD_NAMESPACE,
                    "fmt"
            );

            return format.isBlank()
                    ? null
                    : format.trim();
        }

        return null;
    }

    /**
     * Reports body content that the renderer drops, moves or changes.
     *
     * @param insideCell whether the node already lies inside a table cell
     */
    private void inspectContent(
            Node node,
            boolean insideCell,
            String location
    ) {
        ContentFindings findings = new ContentFindings();

        scanContent(node, insideCell, findings);

        if (findings.floatingImages > 0) {
            warnings.add(new RenderWarning(
                    FLOATING_IMAGE_WARNING_CODE,
                    location
                            + " contains "
                            + findings.floatingImages
                            + " floating image(s); they are positioned "
                            + "from their anchor but text does not wrap "
                            + "around them"
            ));
        }

        if (findings.unsupportedDrawings > 0) {
            warnings.add(new RenderWarning(
                    UNSUPPORTED_DRAWING_WARNING_CODE,
                    location
                            + " contains "
                            + findings.unsupportedDrawings
                            + " drawing object(s) such as charts, "
                            + "shapes, text boxes, SmartArt or VML; "
                            + "they are not rendered"
            ));
        }

        if (findings.trackedChanges > 0) {
            warnings.add(new RenderWarning(
                    TRACKED_CHANGES_WARNING_CODE,
                    location
                            + " contains "
                            + findings.trackedChanges
                            + " tracked change(s); insertions are "
                            + "shown and deletions are omitted as if "
                            + "all changes were accepted"
            ));
        }

        if (findings.notes > 0) {
            warnings.add(new RenderWarning(
                    NOTES_WARNING_CODE,
                    location
                            + " contains "
                            + findings.notes
                            + " footnote or endnote reference(s); "
                            + "note text is not rendered"
            ));
        }

        if (findings.frames > 0) {
            warnings.add(new RenderWarning(
                    FRAME_WARNING_CODE,
                    location
                            + " contains "
                            + findings.frames
                            + " framed paragraph(s) or drop cap(s); "
                            + "they are laid out inline instead of at "
                            + "their frame position"
            ));
        }

        if (findings.verticalCells > 0) {
            warnings.add(new RenderWarning(
                    VERTICAL_TEXT_WARNING_CODE,
                    location
                            + " contains "
                            + findings.verticalCells
                            + " table cell(s) with vertical text; "
                            + "their text is drawn horizontally"
            ));
        }
    }

    private void scanContent(
            Node node,
            boolean insideCell,
            ContentFindings findings
    ) {
        if (!(node instanceof Element element)) {
            return;
        }

        String namespace = element.getNamespaceURI();
        String localName = element.getLocalName();

        if (MARKUP_COMPATIBILITY_NAMESPACE.equals(namespace)
                && "AlternateContent".equals(localName)) {
            // The renderer reads one branch, as the collector does.
            Element branch = DocxShapeReader.alternative(element);

            if (branch == null) {
                findings.unsupportedDrawings++;
                return;
            }

            NodeList branchChildren = branch.getChildNodes();

            for (int index = 0; index < branchChildren.getLength(); index++) {
                scanContent(branchChildren.item(index), insideCell, findings);
            }

            return;
        }

        boolean childInsideCell = insideCell;

        if (WORD_NAMESPACE.equals(namespace)
                && localName != null) {
            switch (localName) {
                case "drawing" -> {
                    inspectDrawing(element, insideCell, findings);
                    return;
                }

                case "pict" -> {
                    inspectVml(element, insideCell, findings);
                    return;
                }

                case "object" -> {
                    findings.unsupportedDrawings++;
                    return;
                }

                case "ins", "del", "moveFrom", "moveTo" -> {
                    if (isRunLevelRevision(element)) {
                        findings.trackedChanges++;
                    }
                }

                case "footnoteReference", "endnoteReference" ->
                        findings.notes++;

                case "framePr" -> {
                    if ("pPr".equals(parentName(element))) {
                        findings.frames++;
                    }
                }

                case "textDirection" -> {
                    if ("tcPr".equals(parentName(element))
                            && isVertical(element.getAttributeNS(WORD_NAMESPACE, "val"))) {
                        findings.verticalCells++;
                    }
                }

                case "tc" -> childInsideCell = true;

                default -> {
                }
            }
        }

        NodeList children = element.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            scanContent(
                    children.item(index),
                    childInsideCell,
                    findings
            );
        }
    }

    /**
     * VML shapes carrying an image (Word picture watermarks) are rendered;
     * any other VML content such as text boxes or WordArt is not.
     */
    private void inspectVml(
            Element pict,
            boolean insideCell,
            ContentFindings findings
    ) {
        NodeList shapes = pict.getElementsByTagNameNS(VML_NAMESPACE, "shape");
        int pictures = 0;

        for (int index = 0; index < shapes.getLength(); index++) {
            if (((Element) shapes.item(index))
                    .getElementsByTagNameNS(VML_NAMESPACE, "imagedata")
                    .getLength() > 0) {
                pictures++;
            }
        }

        int simpleShapes = 0;

        for (Node child = pict.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element && DocxShapeReader.isVmlShape(element)) {
                simpleShapes++;
            }
        }

        if (pictures == 0 && simpleShapes == 0) {
            findings.unsupportedDrawings++;
        } else {
            findings.floatingImages += pictures;
        }
    }

    private void inspectDrawing(
            Element drawing,
            boolean insideCell,
            ContentFindings findings
    ) {
        NodeList anchors = drawing.getElementsByTagNameNS(
                WORDPROCESSING_DRAWING_NAMESPACE,
                "anchor"
        );
        boolean floating = anchors.getLength() > 0;
        NodeList inlines = drawing.getElementsByTagNameNS(
                WORDPROCESSING_DRAWING_NAMESPACE,
                "inline"
        );
        Element frame = floating
                ? (Element) anchors.item(0)
                : inlines.getLength() > 0 ? (Element) inlines.item(0) : null;
        List<DocxShapeReader.Part> parts = frame == null
                ? List.of()
                : DocxShapeReader.parts(frame, 0.0f, 0.0f);

        if (!parts.isEmpty()) {
            inspectShapes(frame, parts, floating, insideCell, findings);
            return;
        }

        int pictureCount =
                drawing.getElementsByTagNameNS(
                        PICTURE_NAMESPACE,
                        "pic"
                ).getLength();

        if (pictureCount == 0) {
            findings.unsupportedDrawings++;
            return;
        }

        if (floating) {
            findings.floatingImages += pictureCount;
        } else {
            findings.inlineImages += pictureCount;
        }
    }

    /**
     * Reports the shapes, text boxes and groups of a frame: drawn ones only
     * warn about wrapping, the rest count as unsupported drawings. Text box
     * content is scanned like any other body content.
     */
    private void inspectShapes(
            Element frame,
            List<DocxShapeReader.Part> parts,
            boolean floating,
            boolean insideCell,
            ContentFindings findings
    ) {
        int drawn = 0;
        int pictures = 0;

        for (DocxShapeReader.Part part : parts) {
            if (part.picture() != null) {
                pictures++;
                drawn++;
            } else if (part.shape() != null) {
                drawn++;
            } else {
                findings.unsupportedDrawings++;
            }
        }

        if (drawn == 0) {
            return;
        }

        if (!floating) {
            // An inline frame keeps its slot in the text flow, drawn like a picture of the frame's size.
            if (parts.size() == 1 && pictures == 1) {
                findings.inlineImages++;
            }

            for (Element content : DocxShapeReader.textBoxContents(frame)) {
                scanContent(content, insideCell, findings);
            }

            return;
        }

        if (frame.getElementsByTagNameNS(WORDPROCESSING_DRAWING_NAMESPACE, "wrapNone").getLength() == 0) {
            findings.floatingImages += drawn;
        }

        for (Element content : DocxShapeReader.textBoxContents(frame)) {
            scanContent(content, insideCell, findings);
        }
    }

    /**
     * Revision marks inside run, paragraph, row or cell properties only record
     * formatting or structure history and do not change visible text.
     */
    private boolean isRunLevelRevision(Element revision) {
        Node parent = revision.getParentNode();

        if (parent == null) {
            return false;
        }

        String parentName = parent.getLocalName();

        return !"rPr".equals(parentName)
                && !"pPr".equals(parentName)
                && !"trPr".equals(parentName)
                && !"tcPr".equals(parentName)
                && !"numPr".equals(parentName);
    }

    List<RenderWarning> warnings() {
        return List.copyOf(warnings);
    }

    private int equationCount(Node node) {
        if (!(node instanceof Element element)) {
            return 0;
        }

        /*
         * m:oMathPara always wraps one or more m:oMath elements, so counting
         * m:oMath covers both inline and display equations.
         */
        return element.getElementsByTagNameNS(
                MATH_NAMESPACE,
                "oMath"
        ).getLength();
    }

    private static final class ContentFindings {

        private int floatingImages;
        private int inlineImages;
        private int unsupportedDrawings;
        private int trackedChanges;
        private int notes;
        private int frames;
        private int verticalCells;
    }

    private static String parentName(Element element) {
        Node parent = element.getParentNode();

        return parent == null ? null : parent.getLocalName();
    }

    private void addEquationWarning(
            String location,
            int equationCount
    ) {
        warnings.add(new RenderWarning(
                EQUATION_WARNING_CODE,
                location
                        + " contains "
                        + equationCount
                        + " OMML equation(s); "
                        + "equation content is not rendered"
        ));
    }
}