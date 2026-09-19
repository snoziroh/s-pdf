package vn.fisca.pdfmaker.core;

import org.apache.xmlbeans.XmlBeans;
import org.apache.xmlbeans.XmlObject;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTxbxContent;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Reads the drawing parts of a {@code wp:inline} or {@code wp:anchor} frame:
 * shapes ({@code wps:wsp}), text boxes, pictures and groups
 * ({@code wpg:wgp}), or legacy VML ({@code v:line}, {@code v:rect},
 * {@code v:roundrect}, {@code v:oval}).
 *
 * <p>Shape geometries other than lines, rectangles, rounded rectangles and
 * ellipses are reported as parts with neither a shape nor a picture so the
 * caller can warn about them.</p>
 */
final class DocxShapeReader {

    static final String MARKUP_COMPATIBILITY = "http://schemas.openxmlformats.org/markup-compatibility/2006";

    private static final String DRAWINGML = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String PICTURE = "http://schemas.openxmlformats.org/drawingml/2006/picture";
    private static final String WORD_SHAPE = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape";
    private static final String WORD_GROUP = "http://schemas.microsoft.com/office/word/2010/wordprocessingGroup";
    private static final String VML = "urn:schemas-microsoft-com:vml";

    /** Namespace prefixes an mc:Choice may require for this renderer to take it. */
    private static final Set<String> UNDERSTOOD_PREFIXES = Set.of("wps", "wpg");

    /** Line widths of the Office theme's line styles, referenced by a:lnRef idx 1 to 3. */
    private static final float[] THEME_LINE_WIDTHS = {0.5f, 1.0f, 1.5f};

    /** Word's default text box insets: 0.1 inch left and right, 0.05 inch top and bottom. */
    private static final float DEFAULT_SIDE_INSET = 7.2f;
    private static final float DEFAULT_VERTICAL_INSET = 3.6f;

    /** Guard against a group nesting itself deeper than any real document does. */
    private static final int MAX_GROUP_DEPTH = 8;

    private DocxShapeReader() {
    }

    enum Geometry { LINE, RECT, ROUND_RECT, ELLIPSE }

    /**
     * A shape in points. {@code stroke} or {@code fill} is {@code null} when
     * not painted; a line runs from the top-left to the bottom-right corner
     * of its box unless flipped. {@code text} is the shape's text box
     * content, or {@code null} for a shape that holds no text.
     */
    record DocxShape(
            Geometry geometry,
            float width,
            float height,
            int[] stroke,
            float strokeWidth,
            int[] fill,
            boolean flipHorizontal,
            boolean flipVertical,
            ShapeText text
    ) {
    }

    /**
     * The text of a text box: its {@code w:txbxContent} as a typed block
     * container, the insets of the text area in points and the vertical
     * anchor ({@code t}, {@code ctr} or {@code b}).
     */
    record ShapeText(
            XmlObject content,
            float left,
            float top,
            float right,
            float bottom,
            String anchor
    ) {
    }

    /**
     * One drawing of a frame, placed {@code dx} right of and {@code dy}
     * below the frame's top-left corner. Exactly one of {@code shape} and
     * {@code picture} is set; both are {@code null} for a drawing this
     * reader cannot render, such as a chart or an unsupported geometry.
     *
     * @param picture the {@code pic:pic} element, for the caller to resolve
     *                against the document's relationships
     */
    record Part(
            float dx,
            float dy,
            float width,
            float height,
            float rotation,
            DocxShape shape,
            Element picture
    ) {
    }

    /**
     * Returns the branch of an {@code mc:AlternateContent} the renderer reads:
     * the first choice whose requirements it understands, else the fallback.
     */
    static Element alternative(Element alternateContent) {
        Element fallback = null;

        for (Node child = alternateContent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element) || !MARKUP_COMPATIBILITY.equals(element.getNamespaceURI())) {
                continue;
            }

            if ("Choice".equals(element.getLocalName()) && understood(element.getAttribute("Requires"))) {
                return element;
            }

            if ("Fallback".equals(element.getLocalName())) {
                fallback = element;
            }
        }

        return fallback;
    }

    private static boolean understood(String requires) {
        if (requires == null || requires.isBlank()) {
            return false;
        }

        for (String prefix : requires.trim().split("\\s+")) {
            if (!UNDERSTOOD_PREFIXES.contains(prefix)) {
                return false;
            }
        }

        return true;
    }

    /**
     * Reads the shapes, text boxes and grouped pictures of a frame. Plain
     * pictures are left to the caller and yield an empty list, so the
     * simplest and most common drawing keeps its own path.
     *
     * @param width frame width in points, from {@code wp:extent}
     * @param height frame height in points
     */
    static List<Part> parts(Element frame, float width, float height) {
        Element data = graphicData(frame);

        if (data == null) {
            return List.of();
        }

        List<Part> parts = new ArrayList<>();

        for (Node child = data.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element)) {
                continue;
            }

            if (WORD_SHAPE.equals(element.getNamespaceURI()) && "wsp".equals(element.getLocalName())) {
                parts.add(shapePart(element, 0.0f, 0.0f, width, height));
            } else if (WORD_GROUP.equals(element.getNamespaceURI()) && "wgp".equals(element.getLocalName())) {
                group(element, 0.0f, 0.0f, width, height, parts, 0);
            }
        }

        return parts;
    }

    /** The {@code a:graphicData} of a frame, or null when the frame has none. */
    private static Element graphicData(Element frame) {
        Element graphic = child(frame, DRAWINGML, "graphic");
        return graphic == null ? null : child(graphic, DRAWINGML, "graphicData");
    }

    /**
     * Adds the parts of a group, mapping each child's coordinates from the
     * group's child space ({@code a:chOff}/{@code a:chExt}) onto the box the
     * group itself occupies.
     */
    private static void group(
            Element wgp,
            float groupLeft,
            float groupTop,
            float groupWidth,
            float groupHeight,
            List<Part> parts,
            int depth
    ) {
        if (depth >= MAX_GROUP_DEPTH) {
            return;
        }

        Element transform = child(child(wgp, WORD_GROUP, "grpSpPr"), DRAWINGML, "xfrm");
        float[] childOffset = point(child(transform, DRAWINGML, "chOff"), "x", "y");
        float[] childExtent = point(child(transform, DRAWINGML, "chExt"), "cx", "cy");
        float scaleX = childExtent[0] > 0.0f ? groupWidth / childExtent[0] : 1.0f;
        float scaleY = childExtent[1] > 0.0f ? groupHeight / childExtent[1] : 1.0f;

        for (Node child = wgp.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element)) {
                continue;
            }

            String namespace = element.getNamespaceURI();
            String name = element.getLocalName();
            Element properties = WORD_GROUP.equals(namespace) && "wgp".equals(name)
                    ? child(child(element, WORD_GROUP, "grpSpPr"), DRAWINGML, "xfrm")
                    : child(shapeProperties(element), DRAWINGML, "xfrm");

            if (properties == null) {
                continue;
            }

            float[] offset = point(child(properties, DRAWINGML, "off"), "x", "y");
            float[] extent = point(child(properties, DRAWINGML, "ext"), "cx", "cy");
            float left = groupLeft + (offset[0] - childOffset[0]) * scaleX;
            float top = groupTop + (offset[1] - childOffset[1]) * scaleY;
            float width = extent[0] * scaleX;
            float height = extent[1] * scaleY;

            if (WORD_SHAPE.equals(namespace) && "wsp".equals(name)) {
                parts.add(shapePart(element, left, top, width, height));
            } else if (PICTURE.equals(namespace) && "pic".equals(name)) {
                parts.add(new Part(left, top, width, height, rotation(properties), null, element));
            } else if (WORD_GROUP.equals(namespace) && "wgp".equals(name)) {
                group(element, left, top, width, height, parts, depth + 1);
            }
        }
    }

    /** The {@code spPr} of a {@code wps:wsp} or a {@code pic:pic}. */
    private static Element shapeProperties(Element element) {
        Element properties = child(element, WORD_SHAPE, "spPr");
        return properties != null ? properties : child(element, PICTURE, "spPr");
    }

    private static Part shapePart(Element wsp, float dx, float dy, float width, float height) {
        Element properties = child(wsp, WORD_SHAPE, "spPr");
        Element transform = child(properties, DRAWINGML, "xfrm");
        Element pictureFill = child(properties, DRAWINGML, "blipFill");

        if (pictureFill != null && child(wsp, WORD_SHAPE, "txbx") == null) {
            // A shape whose fill is a picture is drawn as that picture.
            return new Part(dx, dy, width, height, rotation(transform), null, pictureFill);
        }

        return new Part(dx, dy, width, height, rotation(transform), shape(wsp, width, height), null);
    }

    /**
     * Reads one {@code wps:wsp}. Returns {@code null} for geometries this
     * renderer does not draw, unless the shape holds text: a text box is
     * drawn whatever its outline is.
     */
    private static DocxShape shape(Element wsp, float width, float height) {
        Element properties = child(wsp, WORD_SHAPE, "spPr");
        Element preset = child(properties, DRAWINGML, "prstGeom");
        Geometry geometry = preset == null ? null : switch (preset.getAttribute("prst")) {
            case "line", "straightConnector1" -> Geometry.LINE;
            case "rect" -> Geometry.RECT;
            case "roundRect" -> Geometry.ROUND_RECT;
            case "ellipse" -> Geometry.ELLIPSE;
            default -> null;
        };
        ShapeText text = text(wsp);

        if (geometry == null) {
            if (text == null) {
                return null;
            }

            // A text box whose outline is not one this renderer draws still shows its text.
            geometry = Geometry.RECT;
        }

        Element transform = child(properties, DRAWINGML, "xfrm");
        Element style = child(wsp, WORD_SHAPE, "style");
        Element line = child(properties, DRAWINGML, "ln");

        int[] stroke = null;
        float strokeWidth = 0.75f;
        Element lineReference = child(style, DRAWINGML, "lnRef");

        if (lineReference != null) {
            int index = integer(lineReference.getAttribute("idx"));

            if (index > 0) {
                stroke = color(lineReference);
                strokeWidth = THEME_LINE_WIDTHS[Math.min(index, THEME_LINE_WIDTHS.length) - 1];
            }
        }

        if (line != null) {
            if (line.hasAttribute("w")) {
                strokeWidth = integer(line.getAttribute("w")) / 12_700.0f;
            }

            if (child(line, DRAWINGML, "noFill") != null) {
                stroke = null;
            } else if (child(line, DRAWINGML, "solidFill") != null) {
                stroke = color(child(line, DRAWINGML, "solidFill"));
            }
        }

        int[] fill = null;
        Element fillReference = child(style, DRAWINGML, "fillRef");

        if (geometry != Geometry.LINE && fillReference != null && integer(fillReference.getAttribute("idx")) > 0) {
            fill = color(fillReference);
        }

        if (child(properties, DRAWINGML, "noFill") != null) {
            fill = null;
        } else if (child(properties, DRAWINGML, "solidFill") != null) {
            fill = color(child(properties, DRAWINGML, "solidFill"));
        }

        return new DocxShape(
                geometry,
                width,
                height,
                stroke,
                strokeWidth,
                geometry == Geometry.LINE ? null : fill,
                transform != null && "1".equals(transform.getAttribute("flipH")),
                transform != null && "1".equals(transform.getAttribute("flipV")),
                text
        );
    }

    /**
     * Reads the text box of a shape: its {@code w:txbxContent} retyped so a
     * block layouter can walk it, with the insets and vertical anchor of
     * {@code wps:bodyPr}.
     */
    private static ShapeText text(Element wsp) {
        Element box = child(wsp, WORD_SHAPE, "txbx");
        Element content = box == null ? null : child(box, DocxStyles.W, "txbxContent");

        if (content == null) {
            return null;
        }

        XmlObject blocks;

        try {
            // Word's schema types are not applied inside a:graphicData, whose content is lax.
            blocks = XmlBeans.nodeToXmlObject(content).copy().changeType(CTTxbxContent.type);
        } catch (RuntimeException unreadable) {
            return null;
        }

        if (!(blocks instanceof CTTxbxContent)) {
            return null;
        }

        Element body = child(wsp, WORD_SHAPE, "bodyPr");
        String anchor = body == null ? null : body.getAttribute("anchor");

        return new ShapeText(
                blocks,
                inset(body, "lIns", DEFAULT_SIDE_INSET),
                inset(body, "tIns", DEFAULT_VERTICAL_INSET),
                inset(body, "rIns", DEFAULT_SIDE_INSET),
                inset(body, "bIns", DEFAULT_VERTICAL_INSET),
                anchor == null || anchor.isEmpty() ? "t" : anchor
        );
    }

    private static float inset(Element bodyProperties, String name, float fallback) {
        if (bodyProperties == null || !bodyProperties.hasAttribute(name)) {
            return fallback;
        }

        return emu(bodyProperties.getAttribute(name));
    }

    /** Clockwise rotation in degrees of an {@code a:xfrm}. */
    private static float rotation(Element transform) {
        if (transform == null) {
            return 0.0f;
        }

        String rotation = transform.getAttribute("rot");

        try {
            return rotation.isEmpty() ? 0.0f : Long.parseLong(rotation.trim()) / 60_000.0f;
        } catch (NumberFormatException ignored) {
            return 0.0f;
        }
    }

    /** A pair of EMU attributes in points, zero when the element is absent. */
    private static float[] point(Element element, String first, String second) {
        if (element == null) {
            return new float[]{0.0f, 0.0f};
        }

        return new float[]{emu(element.getAttribute(first)), emu(element.getAttribute(second))};
    }

    private static float emu(String value) {
        if (value == null || value.isBlank()) {
            return 0.0f;
        }

        try {
            return Long.parseLong(value.trim()) / 12_700.0f;
        } catch (NumberFormatException ignored) {
            return 0.0f;
        }
    }

    /** Whether the VML element is a shape this reader draws. */
    static boolean isVmlShape(Element element) {
        return VML.equals(element.getNamespaceURI())
                && Set.of("line", "rect", "roundrect", "oval").contains(element.getLocalName())
                && element.getElementsByTagNameNS(VML, "textbox").getLength() == 0
                && element.getElementsByTagNameNS(VML, "imagedata").getLength() == 0;
    }

    /**
     * Reads a VML shape. The box of a {@code v:line} spans its from and to
     * points; {@code origin} receives the box's offset from the style
     * position.
     */
    static DocxShape vmlShape(Element element, DocxInlineCollector.VmlStyle css, float[] origin) {
        if (!isVmlShape(element)) {
            return null;
        }

        boolean stroked = !"f".equalsIgnoreCase(element.getAttribute("stroked"))
                && !"false".equalsIgnoreCase(element.getAttribute("stroked"));
        boolean filled = !"f".equalsIgnoreCase(element.getAttribute("filled"))
                && !"false".equalsIgnoreCase(element.getAttribute("filled"));
        int[] stroke = stroked ? vmlColor(element.getAttribute("strokecolor"), new int[]{0, 0, 0}) : null;
        float strokeWidth = element.hasAttribute("strokeweight")
                ? DocxInlineCollector.VmlStyle.parse("w:" + element.getAttribute("strokeweight")).length("w")
                : 0.75f;

        if ("line".equals(element.getLocalName())) {
            float[] from = vmlPoint(element.getAttribute("from"));
            float[] to = vmlPoint(element.getAttribute("to"));
            origin[0] = Math.min(from[0], to[0]);
            origin[1] = Math.min(from[1], to[1]);
            boolean flipVertical = (to[0] - from[0]) * (to[1] - from[1]) < 0.0f;

            return new DocxShape(Geometry.LINE, Math.abs(to[0] - from[0]), Math.abs(to[1] - from[1]),
                    stroke, strokeWidth, null, false, flipVertical, null);
        }

        Geometry geometry = switch (element.getLocalName()) {
            case "roundrect" -> Geometry.ROUND_RECT;
            case "oval" -> Geometry.ELLIPSE;
            default -> Geometry.RECT;
        };

        return new DocxShape(geometry, css.length("width"), css.length("height"), stroke, strokeWidth,
                filled ? vmlColor(element.getAttribute("fillcolor"), new int[]{255, 255, 255}) : null,
                false, false, null);
    }

    private static float[] vmlPoint(String value) {
        String[] parts = value == null ? new String[0] : value.split(",");
        DocxInlineCollector.VmlStyle css = DocxInlineCollector.VmlStyle.parse(
                "x:" + (parts.length > 0 ? parts[0] : "0") + ";y:" + (parts.length > 1 ? parts[1] : "0"));
        return new float[]{css.length("x"), css.length("y")};
    }

    /** A VML color such as {@code #1F4E79}, {@code black [3200]} or {@code red}. */
    private static int[] vmlColor(String value, int[] fallback) {
        if (value == null || value.isBlank()) {
            return fallback;
        }

        String color = value.trim().split("\\s+")[0].toLowerCase(Locale.ROOT);

        if (color.startsWith("#")) {
            String hex = color.substring(1);

            if (hex.length() == 3) {
                hex = "" + hex.charAt(0) + hex.charAt(0) + hex.charAt(1) + hex.charAt(1)
                        + hex.charAt(2) + hex.charAt(2);
            }

            int[] rgb = hex(hex);
            return rgb == null ? fallback : rgb;
        }

        return switch (color) {
            case "black" -> new int[]{0, 0, 0};
            case "white" -> new int[]{255, 255, 255};
            case "red" -> new int[]{255, 0, 0};
            case "green" -> new int[]{0, 128, 0};
            case "blue" -> new int[]{0, 0, 255};
            case "gray", "grey" -> new int[]{128, 128, 128};
            case "yellow" -> new int[]{255, 255, 0};
            default -> fallback;
        };
    }

    /**
     * Resolves the color inside a DrawingML color container. Scheme colors
     * use the default Office theme; luminance modifiers are ignored.
     */
    private static int[] color(Element container) {
        if (container == null) {
            return null;
        }

        for (Node child = container.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (!(child instanceof Element element) || !DRAWINGML.equals(element.getNamespaceURI())) {
                continue;
            }

            switch (element.getLocalName()) {
                case "srgbClr" -> {
                    return hex(element.getAttribute("val"));
                }
                case "sysClr" -> {
                    int[] last = hex(element.getAttribute("lastClr"));
                    return last != null ? last : "window".equals(element.getAttribute("val"))
                            ? new int[]{255, 255, 255} : new int[]{0, 0, 0};
                }
                case "prstClr" -> {
                    return "white".equals(element.getAttribute("val")) ? new int[]{255, 255, 255} : new int[]{0, 0, 0};
                }
                case "schemeClr" -> {
                    return hex(switch (element.getAttribute("val")) {
                        case "lt1", "bg1" -> "FFFFFF";
                        case "dk2", "tx2" -> "44546A";
                        case "lt2", "bg2" -> "E7E6E6";
                        case "accent1" -> "4472C4";
                        case "accent2" -> "ED7D31";
                        case "accent3" -> "A5A5A5";
                        case "accent4" -> "FFC000";
                        case "accent5" -> "5B9BD5";
                        case "accent6" -> "70AD47";
                        default -> "000000";
                    });
                }
                default -> {
                }
            }
        }

        return null;
    }

    private static int[] hex(String value) {
        if (value == null || value.length() != 6) {
            return null;
        }

        try {
            int rgb = Integer.parseInt(value, 16);
            return new int[]{(rgb >> 16) & 0xFF, (rgb >> 8) & 0xFF, rgb & 0xFF};
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /** Every {@code w:txbxContent} inside a frame, nested text boxes included. */
    static List<Element> textBoxContents(Element frame) {
        NodeList contents = frame.getElementsByTagNameNS(DocxStyles.W, "txbxContent");
        List<Element> result = new ArrayList<>(contents.getLength());

        for (int index = 0; index < contents.getLength(); index++) {
            result.add((Element) contents.item(index));
        }

        return result;
    }

    private static int integer(String value) {
        try {
            return value == null || value.isBlank() ? 0 : Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    private static Element child(Element parent, String namespace, String localName) {
        if (parent == null) {
            return null;
        }

        for (Node child = parent.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element element
                    && localName.equals(element.getLocalName())
                    && namespace.equals(element.getNamespaceURI())) {
                return element;
            }
        }

        return null;
    }
}
