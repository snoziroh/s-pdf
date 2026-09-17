package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Reads table geometry that the renderer needs: grid column widths, borders,
 * cell margins, shading and row heights.
 *
 * <p>Direct table properties override the table style chain. Conditional
 * table style formatting (first row, banding) is not applied.</p>
 */
final class DocxTableGeometryResolver {

    private static final String WORD_NAMESPACE =
            "http://schemas.openxmlformats.org/"
                    + "wordprocessingml/2006/main";

    private static final String DEFAULT_TABLE_STYLE_ID =
            "TableNormal";

    /*
     * Word's default table cell margins: 108 twips left and right, none on
     * top and bottom.
     */
    private static final float DEFAULT_HORIZONTAL_MARGIN = 5.4f;
    private static final float DEFAULT_VERTICAL_MARGIN = 0.0f;

    private final Element tableProperties;
    private final Element tableGrid;
    private final List<Element> styleTableProperties;

    DocxTableGeometryResolver(XWPFTable table) {
        Element tableElement =
                (Element) table.getCTTbl().getDomNode();

        this.tableProperties =
                firstChild(tableElement, "tblPr");

        this.tableGrid =
                firstChild(tableElement, "tblGrid");

        this.styleTableProperties =
                styleTableProperties(table);
    }

    /**
     * Returns w:tblGrid column widths in points; empty when the grid is
     * missing or incomplete.
     */
    List<Float> gridColumnWidths() {
        List<Float> widths = new ArrayList<>();

        if (tableGrid == null) {
            return widths;
        }

        for (Element column
                : children(tableGrid, "gridCol")) {
            float width = twips(attribute(column, "w"));

            if (width <= 0.0f) {
                return new ArrayList<>();
            }

            widths.add(width);
        }

        return widths;
    }

    /**
     * Resolves a table-level border: top, left, bottom, right, insideH or
     * insideV. Returns null when neither the table nor its style defines it.
     */
    Border tableBorder(String side) {
        Border direct = border(
                firstChild(tableProperties, "tblBorders"),
                side
        );

        if (direct != null) {
            return direct;
        }

        for (Element properties
                : styleTableProperties) {
            Border styled = border(
                    firstChild(properties, "tblBorders"),
                    side
            );

            if (styled != null) {
                return styled;
            }
        }

        return null;
    }

    /**
     * Resolves a cell-level border: top, left, bottom or right. Returns null
     * when the cell does not override the table border.
     */
    Border cellBorder(
            XWPFTableCell cell,
            String side
    ) {
        return border(
                firstChild(
                        cellProperties(cell),
                        "tcBorders"
                ),
                side
        );
    }

    CellMargins cellMargins(XWPFTableCell cell) {
        Element cellMargins = firstChild(
                cellProperties(cell),
                "tcMar"
        );

        return new CellMargins(
                margin(cellMargins, "top", DEFAULT_VERTICAL_MARGIN),
                margin(cellMargins, "left", DEFAULT_HORIZONTAL_MARGIN),
                margin(cellMargins, "bottom", DEFAULT_VERTICAL_MARGIN),
                margin(cellMargins, "right", DEFAULT_HORIZONTAL_MARGIN)
        );
    }

    /**
     * Returns the w:shd fill color as RGB, or null for no or automatic fill.
     */
    int[] shading(XWPFTableCell cell) {
        Element shading = firstChild(
                cellProperties(cell),
                "shd"
        );

        return hexColor(attribute(shading, "fill"));
    }

    /**
     * Returns the w:trHeight value in points, or zero when unspecified.
     */
    float rowHeight(XWPFTableRow row) {
        Element rowProperties = firstChild(
                row.getCtRow().getDomNode(),
                "trPr"
        );

        return twips(attribute(
                firstChild(rowProperties, "trHeight"),
                "val"
        ));
    }

    /**
     * Returns the number of grid columns skipped before the first cell.
     */
    int gridBefore(XWPFTableRow row) {
        Element rowProperties = firstChild(
                row.getCtRow().getDomNode(),
                "trPr"
        );

        String value = attribute(
                firstChild(rowProperties, "gridBefore"),
                "val"
        );

        if (value == null) {
            return 0;
        }

        try {
            return Math.max(0, Integer.parseInt(value.trim()));
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private float margin(
            Element cellMargins,
            String side,
            float defaultValue
    ) {
        Float direct = marginValue(cellMargins, side);

        if (direct != null) {
            return direct;
        }

        Float table = marginValue(
                firstChild(tableProperties, "tblCellMar"),
                side
        );

        if (table != null) {
            return table;
        }

        for (Element properties
                : styleTableProperties) {
            Float styled = marginValue(
                    firstChild(properties, "tblCellMar"),
                    side
            );

            if (styled != null) {
                return styled;
            }
        }

        return defaultValue;
    }

    private Float marginValue(
            Element margins,
            String side
    ) {
        Element margin = sideElement(margins, side);

        if (margin == null) {
            return null;
        }

        String type = attribute(margin, "type");

        /*
         * Only absolute twips are supported; other units fall back to the
         * next level instead of being misread.
         */
        if (type != null
                && !type.equalsIgnoreCase("dxa")) {
            return null;
        }

        String value = attribute(margin, "w");

        if (value == null) {
            return null;
        }

        return Math.max(0.0f, twips(value));
    }

    private Border border(
            Element borders,
            String side
    ) {
        Element border = sideElement(borders, side);

        if (border == null) {
            return null;
        }

        String value = attribute(border, "val");

        if (value == null
                || value.equalsIgnoreCase("nil")
                || value.equalsIgnoreCase("none")) {
            return Border.NONE;
        }

        float width = 0.5f;
        String size = attribute(border, "sz");

        if (size != null) {
            try {
                /*
                 * w:sz is measured in eighths of a point.
                 */
                width = Integer.parseInt(size.trim()) / 8.0f;
            } catch (NumberFormatException ignored) {
                width = 0.5f;
            }
        }

        int[] color = hexColor(attribute(border, "color"));

        if (color == null) {
            color = new int[]{0, 0, 0};
        }

        return new Border(
                true,
                Math.max(0.25f, width),
                color[0],
                color[1],
                color[2]
        );
    }

    /**
     * Finds a side element, accepting the bidi-neutral start/end names used
     * by newer Word versions for left/right.
     */
    private Element sideElement(
            Element parent,
            String side
    ) {
        Element element = firstChild(parent, side);

        if (element != null) {
            return element;
        }

        if (side.equals("left")) {
            return firstChild(parent, "start");
        }

        if (side.equals("right")) {
            return firstChild(parent, "end");
        }

        return null;
    }

    private Element cellProperties(XWPFTableCell cell) {
        return firstChild(
                cell.getCTTc().getDomNode(),
                "tcPr"
        );
    }

    private static List<Element> styleTableProperties(
            XWPFTable table
    ) {
        List<Element> result = new ArrayList<>();

        XWPFDocument document =
                table.getBody().getXWPFDocument();

        XWPFStyles styles = document == null
                ? null
                : document.getStyles();

        if (styles == null) {
            return result;
        }

        String styleId = table.getStyleID();

        if (styleId == null || styleId.isBlank()) {
            styleId = DEFAULT_TABLE_STYLE_ID;
        }

        Set<String> visited = new HashSet<>();

        while (styleId != null
                && visited.add(styleId)) {
            XWPFStyle style = styles.getStyle(styleId);

            if (style == null) {
                break;
            }

            if (style.getCTStyle().isSetTblPr()) {
                result.add((Element) style.getCTStyle()
                        .getTblPr()
                        .getDomNode());
            }

            styleId = style.getBasisStyleID();
        }

        return result;
    }

    private static int[] hexColor(String value) {
        if (value == null) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.length() != 6
                || normalized.equalsIgnoreCase("auto")) {
            return null;
        }

        try {
            return new int[]{
                    Integer.parseInt(normalized.substring(0, 2), 16),
                    Integer.parseInt(normalized.substring(2, 4), 16),
                    Integer.parseInt(normalized.substring(4, 6), 16)
            };
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private static float twips(String value) {
        if (value == null || value.isBlank()) {
            return 0.0f;
        }

        try {
            return Float.parseFloat(value.trim()) / 20.0f;
        } catch (NumberFormatException ignored) {
            return 0.0f;
        }
    }

    private static Element firstChild(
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
                    && localName.equals(child.getLocalName())) {
                return element;
            }
        }

        return null;
    }

    private static List<Element> children(
            Node node,
            String localName
    ) {
        List<Element> result = new ArrayList<>();
        NodeList children = node.getChildNodes();

        for (int index = 0;
             index < children.getLength();
             index++) {
            Node child = children.item(index);

            if (child instanceof Element element
                    && localName.equals(child.getLocalName())) {
                result.add(element);
            }
        }

        return result;
    }

    private static String attribute(
            Node node,
            String localName
    ) {
        if (!(node instanceof Element element)) {
            return null;
        }

        String value = element.getAttributeNS(
                WORD_NAMESPACE,
                localName
        );

        if (value.isEmpty()) {
            value = element.getAttribute(localName);
        }

        return value.isEmpty()
                ? null
                : value;
    }

    /**
     * A resolved border side. {@link #NONE} is an explicit "no border" that
     * stops inheritance from the table level.
     */
    record Border(
            boolean visible,
            float width,
            int red,
            int green,
            int blue
    ) {
        static final Border NONE =
                new Border(false, 0.0f, 0, 0, 0);
    }

    record CellMargins(
            float top,
            float left,
            float bottom,
            float right
    ) {
    }
}
