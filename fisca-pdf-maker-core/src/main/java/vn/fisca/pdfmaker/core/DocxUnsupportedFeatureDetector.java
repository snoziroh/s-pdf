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

/**
 * Detects DOCX features that the current renderer does not draw and reports
 * them as stable render warnings instead of dropping them silently.
 */
final class DocxUnsupportedFeatureDetector {

    static final String EQUATION_WARNING_CODE =
            "DOCX_UNSUPPORTED_EQUATION";

    static final String NESTED_TABLE_WARNING_CODE =
            "DOCX_NESTED_TABLE_FLATTENED";

    static final String HEADER_FOOTER_TABLE_WARNING_CODE =
            "DOCX_HEADER_FOOTER_TABLE_FLATTENED";

    static final String PAGE_NUMBER_FORMAT_WARNING_CODE =
            "DOCX_PAGE_NUMBER_FORMAT_UNSUPPORTED";

    static final String FLOATING_IMAGE_WARNING_CODE =
            "DOCX_FLOATING_IMAGE_INLINED";

    static final String TABLE_CELL_IMAGE_WARNING_CODE =
            "DOCX_TABLE_CELL_IMAGE_NOT_RENDERED";

    static final String UNSUPPORTED_DRAWING_WARNING_CODE =
            "DOCX_UNSUPPORTED_DRAWING";

    static final String TRACKED_CHANGES_WARNING_CODE =
            "DOCX_TRACKED_CHANGES_ACCEPTED";

    static final String NOTES_WARNING_CODE =
            "DOCX_NOTES_NOT_RENDERED";

    static final String HEADER_FOOTER_DRAWING_WARNING_CODE =
            "DOCX_HEADER_FOOTER_DRAWING_NOT_RENDERED";

    private static final String MATH_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "officeDocument/2006/math";

    private static final String WORD_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "wordprocessingml/2006/main";

    private static final String PICTURE_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "drawingml/2006/picture";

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
        List<XWPFTableRow> rows = table.getRows();

        for (int rowIndex = 0;
             rowIndex < rows.size();
             rowIndex++) {
            List<XWPFTableCell> cells =
                    rows.get(rowIndex).getTableCells();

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
                 * nested tables, which the table renderer does not draw.
                 */
                int equationCount =
                        equationCount(cellNode);

                if (equationCount > 0) {
                    addEquationWarning(
                            location,
                            equationCount
                    );
                }

                int nestedTableCount =
                        nestedTableCount(cellNode);

                if (nestedTableCount > 0) {
                    addNestedTableWarning(
                            location,
                            nestedTableCount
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

        int nestedTableCount =
                nestedTableCount(node);

        if (nestedTableCount > 0) {
            addNestedTableWarning(
                    location,
                    nestedTableCount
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

        int drawingCount = findings.floatingImages
                + findings.inlineImages
                + findings.cellImages
                + findings.unsupportedDrawings;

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
                            + " image(s) or drawing object(s); "
                            + "header and footer drawings are "
                            + "not rendered"
            ));
        }

        int tableCount =
                element.getElementsByTagNameNS(
                        WORD_NAMESPACE,
                        "tbl"
                ).getLength();

        if (tableCount == 0) {
            return;
        }

        warnings.add(new RenderWarning(
                HEADER_FOOTER_TABLE_WARNING_CODE,
                "DOCX "
                        + kind
                        + " part "
                        + headerFooter.getPackagePart()
                        .getPartName()
                        .getName()
                        + " contains "
                        + tableCount
                        + " table(s); "
                        + "table text is flattened into "
                        + "decoration lines without its grid"
        ));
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
            String format = pageNumberFormat(
                    sections.get(index).getDomNode()
            );

            if (format == null
                    || format.equals("decimal")) {
                continue;
            }

            warnings.add(new RenderWarning(
                    PAGE_NUMBER_FORMAT_WARNING_CODE,
                    "DOCX section "
                            + (index + 1)
                            + " uses page number format "
                            + format
                            + "; page numbers are rendered "
                            + "as decimal"
            ));
        }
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
                            + " floating image(s); they are rendered "
                            + "inline at the anchor paragraph without "
                            + "text wrapping or absolute position"
            ));
        }

        if (findings.cellImages > 0) {
            warnings.add(new RenderWarning(
                    TABLE_CELL_IMAGE_WARNING_CODE,
                    location
                            + " contains "
                            + findings.cellImages
                            + " image(s) inside table cells; "
                            + "cell images are not rendered"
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
            /*
             * The renderer does not read alternate content, so every choice
             * (typically a DrawingML shape with a VML fallback) is lost.
             */
            findings.unsupportedDrawings++;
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

                case "pict", "object" -> {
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

    private void inspectDrawing(
            Element drawing,
            boolean insideCell,
            ContentFindings findings
    ) {
        int pictureCount =
                drawing.getElementsByTagNameNS(
                        PICTURE_NAMESPACE,
                        "pic"
                ).getLength();

        if (pictureCount == 0) {
            findings.unsupportedDrawings++;
            return;
        }

        if (insideCell) {
            findings.cellImages += pictureCount;
            return;
        }

        boolean floating =
                drawing.getElementsByTagNameNS(
                        WORDPROCESSING_DRAWING_NAMESPACE,
                        "anchor"
                ).getLength() > 0;

        if (floating) {
            findings.floatingImages += pictureCount;
        } else {
            findings.inlineImages += pictureCount;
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

    /**
     * Counts w:tbl elements located inside a w:tc under the given root.
     * When the root itself is a w:tc, every table below it is nested.
     */
    private int nestedTableCount(Node node) {
        if (!(node instanceof Element root)) {
            return 0;
        }

        NodeList tables =
                root.getElementsByTagNameNS(
                        WORD_NAMESPACE,
                        "tbl"
                );

        int count = 0;

        for (int index = 0;
             index < tables.getLength();
             index++) {
            Node parent =
                    tables.item(index).getParentNode();

            while (parent != null) {
                if ("tc".equals(parent.getLocalName())) {
                    count++;
                    break;
                }

                if (parent == root) {
                    break;
                }

                parent = parent.getParentNode();
            }
        }

        return count;
    }

    private static final class ContentFindings {

        private int floatingImages;
        private int inlineImages;
        private int cellImages;
        private int unsupportedDrawings;
        private int trackedChanges;
        private int notes;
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

    private void addNestedTableWarning(
            String location,
            int nestedTableCount
    ) {
        warnings.add(new RenderWarning(
                NESTED_TABLE_WARNING_CODE,
                location
                        + " contains "
                        + nestedTableCount
                        + " nested table(s); "
                        + "nested table text is flattened "
                        + "into the cell without its grid"
        ));
    }
}