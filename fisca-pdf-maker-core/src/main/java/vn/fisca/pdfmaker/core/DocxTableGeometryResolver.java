package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.List;

/**
 * Reads table geometry: grid, indentation, alignment, borders, cell margins,
 * shading and row properties.
 *
 * <p>Direct table properties override the table style chain. Conditional
 * table style formatting (first row, banding) is not applied.</p>
 */
final class DocxTableGeometryResolver {

    /** Word's default cell margins: 108 twips left and right. */
    private static final float DEFAULT_HORIZONTAL_MARGIN = 5.4f;

    private final Element tableProperties;
    private final Element tableGrid;
    private final List<Element> styleTableProperties = new ArrayList<>();
    private final String styleId;

    DocxTableGeometryResolver(XWPFTable table, DocxStyles styles) {
        Element tableElement = (Element) table.getCTTbl().getDomNode();
        tableProperties = DocxStyles.child(tableElement, "tblPr");
        tableGrid = DocxStyles.child(tableElement, "tblGrid");

        String id = DocxStyles.attr(DocxStyles.child(tableProperties, "tblStyle"), "val");
        styleId = id != null && styles.style(id) != null ? id : styles.defaultTableStyleId();

        List<Element> chain = styles.chain(styleId);

        for (int index = chain.size() - 1; index >= 0; index--) {
            Element properties = DocxStyles.child(chain.get(index), "tblPr");

            if (properties != null) {
                styleTableProperties.add(properties);
            }
        }
    }

    /** Style used for the paragraphs and runs inside the table. */
    String styleId() {
        return styleId;
    }

    /**
     * Returns w:tblGrid column widths in points; empty when the grid is
     * missing or incomplete.
     */
    List<Float> gridColumnWidths() {
        List<Float> widths = new ArrayList<>();

        for (Element column : DocxStyles.children(tableGrid, "gridCol")) {
            Float width = DocxStyles.twips(DocxStyles.attr(column, "w"));

            if (width == null || width <= 0.0f) {
                return new ArrayList<>();
            }

            widths.add(width);
        }

        return widths;
    }

    /** Table indentation from the leading margin in points. */
    float indentation() {
        Element indentation = property("tblInd");

        if (indentation == null) {
            return 0.0f;
        }

        String type = DocxStyles.attr(indentation, "type");
        Float width = DocxStyles.twips(DocxStyles.attr(indentation, "w"));

        return width == null || (type != null && !"dxa".equals(type)) ? 0.0f : width;
    }

    /** Table alignment: left, center or right. */
    String alignment() {
        String value = DocxStyles.attr(property("jc"), "val");

        if (value == null) {
            return "left";
        }

        return switch (value) {
            case "center" -> "center";
            case "right", "end" -> "right";
            default -> "left";
        };
    }

    boolean fixedLayout() {
        return "fixed".equals(DocxStyles.attr(property("tblLayout"), "type"));
    }

    /** Preferred table width in points when given in twips, otherwise null. */
    Float preferredWidth() {
        Element width = DocxStyles.child(tableProperties, "tblW");

        if (width == null || !"dxa".equals(DocxStyles.attr(width, "type"))) {
            return null;
        }

        Float value = DocxStyles.twips(DocxStyles.attr(width, "w"));
        return value == null || value <= 0.0f ? null : value;
    }

    private Element property(String name) {
        Element direct = DocxStyles.child(tableProperties, name);

        if (direct != null) {
            return direct;
        }

        for (Element properties : styleTableProperties) {
            Element styled = DocxStyles.child(properties, name);

            if (styled != null) {
                return styled;
            }
        }

        return null;
    }

    /**
     * Resolves a table-level border: top, left, bottom, right, insideH or
     * insideV. Returns null when neither the table nor its style defines it.
     */
    Border tableBorder(String side) {
        Border direct = border(DocxStyles.child(tableProperties, "tblBorders"), side);

        if (direct != null) {
            return direct;
        }

        for (Element properties : styleTableProperties) {
            Border styled = border(DocxStyles.child(properties, "tblBorders"), side);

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
    Border cellBorder(XWPFTableCell cell, String side) {
        return border(DocxStyles.child(cellProperties(cell), "tcBorders"), side);
    }

    CellMargins cellMargins(XWPFTableCell cell) {
        Element cellMargins = DocxStyles.child(cellProperties(cell), "tcMar");

        return new CellMargins(
                margin(cellMargins, "top", 0.0f),
                margin(cellMargins, "left", DEFAULT_HORIZONTAL_MARGIN),
                margin(cellMargins, "bottom", 0.0f),
                margin(cellMargins, "right", DEFAULT_HORIZONTAL_MARGIN)
        );
    }

    /**
     * Returns the w:shd fill color as RGB, or null for no or automatic fill.
     */
    int[] shading(XWPFTableCell cell) {
        return DocxStyles.hexColor(DocxStyles.attr(DocxStyles.child(cellProperties(cell), "shd"), "fill"));
    }

    /** Vertical alignment of cell content: top, center or bottom. */
    String verticalAlignment(XWPFTableCell cell) {
        String value = DocxStyles.attr(DocxStyles.child(cellProperties(cell), "vAlign"), "val");
        return value == null ? "top" : value;
    }

    /** Row height in points and whether it is exact. */
    RowHeight rowHeight(XWPFTableRow row) {
        Element height = DocxStyles.child(rowProperties(row), "trHeight");
        Float value = DocxStyles.twips(DocxStyles.attr(height, "val"));

        return new RowHeight(
                value == null ? 0.0f : value,
                "exact".equals(DocxStyles.attr(height, "hRule"))
        );
    }

    boolean cantSplit(XWPFTableRow row) {
        return DocxStyles.onOff(DocxStyles.child(rowProperties(row), "cantSplit"), false);
    }

    boolean repeatsAsHeader(XWPFTableRow row) {
        return DocxStyles.onOff(DocxStyles.child(rowProperties(row), "tblHeader"), false);
    }

    /**
     * Returns the number of grid columns skipped before the first cell.
     */
    int gridBefore(XWPFTableRow row) {
        Integer value = DocxStyles.integer(
                DocxStyles.attr(DocxStyles.child(rowProperties(row), "gridBefore"), "val"));
        return value == null ? 0 : Math.max(0, value);
    }

    private static Element rowProperties(XWPFTableRow row) {
        return DocxStyles.child(row.getCtRow().getDomNode(), "trPr");
    }

    private float margin(Element cellMargins, String side, float defaultValue) {
        Float direct = marginValue(cellMargins, side);

        if (direct != null) {
            return direct;
        }

        Float table = marginValue(DocxStyles.child(tableProperties, "tblCellMar"), side);

        if (table != null) {
            return table;
        }

        for (Element properties : styleTableProperties) {
            Float styled = marginValue(DocxStyles.child(properties, "tblCellMar"), side);

            if (styled != null) {
                return styled;
            }
        }

        return defaultValue;
    }

    private static Float marginValue(Element margins, String side) {
        Element margin = sideElement(margins, side);

        if (margin == null) {
            return null;
        }

        String type = DocxStyles.attr(margin, "type");

        /*
         * Only absolute twips are supported; other units fall back to the
         * next level instead of being misread.
         */
        if (type != null && !type.equalsIgnoreCase("dxa")) {
            return null;
        }

        Float value = DocxStyles.twips(DocxStyles.attr(margin, "w"));
        return value == null ? null : Math.max(0.0f, value);
    }

    private static Border border(Element borders, String side) {
        Element border = sideElement(borders, side);

        if (border == null) {
            return null;
        }

        String value = DocxStyles.attr(border, "val");

        if (value == null || value.equalsIgnoreCase("nil") || value.equalsIgnoreCase("none")) {
            return Border.NONE;
        }

        Integer size = DocxStyles.integer(DocxStyles.attr(border, "sz"));
        float width = size == null ? 0.5f : size / 8.0f;
        int[] color = DocxStyles.hexColor(DocxStyles.attr(border, "color"));

        if (color == null) {
            color = new int[]{0, 0, 0};
        }

        boolean doubled = value.equalsIgnoreCase("double");
        float line = Math.max(0.25f, width);

        return new Border(true, doubled ? line * 3.0f : line, color[0], color[1], color[2], doubled);
    }

    /**
     * Finds a side element, accepting the bidi-neutral start/end names used
     * by newer Word versions for left/right.
     */
    private static Element sideElement(Element parent, String side) {
        Element element = DocxStyles.child(parent, side);

        if (element != null) {
            return element;
        }

        if (side.equals("left")) {
            return DocxStyles.child(parent, "start");
        }

        if (side.equals("right")) {
            return DocxStyles.child(parent, "end");
        }

        return null;
    }

    private static Element cellProperties(XWPFTableCell cell) {
        return DocxStyles.child(cell.getCTTc().getDomNode(), "tcPr");
    }

    /**
     * A resolved border side. {@link #NONE} is an explicit "no border" that
     * stops inheritance from the table level.
     */
    /**
     * @param width total width; a double border is two lines of a third of
     *              it separated by an equal gap
     */
    record Border(boolean visible, float width, int red, int green, int blue, boolean doubled) {
        static final Border NONE = new Border(false, 0.0f, 0, 0, 0, false);
    }

    record CellMargins(float top, float left, float bottom, float right) {
    }

    record RowHeight(float value, boolean exact) {
    }
}
