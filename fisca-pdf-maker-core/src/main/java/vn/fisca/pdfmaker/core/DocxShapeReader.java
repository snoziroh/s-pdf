package vn.fisca.pdfmaker.core;

import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.Locale;
import java.util.Set;

/**
 * Reads simple drawing shapes without text: lines, rectangles, rounded
 * rectangles and ellipses, from DrawingML ({@code wps:wsp}) or legacy VML
 * ({@code v:line}, {@code v:rect}, {@code v:roundrect}, {@code v:oval}).
 * Text boxes, groups, charts and other geometries are not shapes this
 * reader understands and yield {@code null}.
 */
final class DocxShapeReader {

    static final String MARKUP_COMPATIBILITY = "http://schemas.openxmlformats.org/markup-compatibility/2006";

    private static final String DRAWINGML = "http://schemas.openxmlformats.org/drawingml/2006/main";
    private static final String WORD_SHAPE = "http://schemas.microsoft.com/office/word/2010/wordprocessingShape";
    private static final String VML = "urn:schemas-microsoft-com:vml";

    /** Namespace prefixes an mc:Choice may require for this renderer to take it. */
    private static final Set<String> UNDERSTOOD_PREFIXES = Set.of("wps");

    /** Line widths of the Office theme's line styles, referenced by a:lnRef idx 1 to 3. */
    private static final float[] THEME_LINE_WIDTHS = {0.5f, 1.0f, 1.5f};

    private DocxShapeReader() {
    }

    enum Geometry { LINE, RECT, ROUND_RECT, ELLIPSE }

    /**
     * A shape in points. {@code stroke} or {@code fill} is {@code null} when
     * not painted; a line runs from the top-left to the bottom-right corner
     * of its box unless flipped.
     */
    record DocxShape(
            Geometry geometry,
            float width,
            float height,
            int[] stroke,
            float strokeWidth,
            int[] fill,
            boolean flipHorizontal,
            boolean flipVertical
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

    /** Reads the shape of a {@code wp:inline} or {@code wp:anchor} frame. */
    static DocxShape drawingShape(Element frame, float width, float height) {
        NodeList shapes = frame.getElementsByTagNameNS(WORD_SHAPE, "wsp");

        if (shapes.getLength() != 1) {
            return null;
        }

        Element shape = (Element) shapes.item(0);

        if (child(shape, WORD_SHAPE, "txbx") != null || hasText(shape)) {
            return null;
        }

        Element properties = child(shape, WORD_SHAPE, "spPr");
        Element preset = child(properties, DRAWINGML, "prstGeom");
        Geometry geometry = preset == null ? null : switch (preset.getAttribute("prst")) {
            case "line", "straightConnector1" -> Geometry.LINE;
            case "rect" -> Geometry.RECT;
            case "roundRect" -> Geometry.ROUND_RECT;
            case "ellipse" -> Geometry.ELLIPSE;
            default -> null;
        };

        if (geometry == null) {
            return null;
        }

        Element transform = child(properties, DRAWINGML, "xfrm");
        Element style = child(shape, WORD_SHAPE, "style");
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
                transform != null && "1".equals(transform.getAttribute("flipV"))
        );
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
                    stroke, strokeWidth, null, false, flipVertical);
        }

        Geometry geometry = switch (element.getLocalName()) {
            case "roundrect" -> Geometry.ROUND_RECT;
            case "oval" -> Geometry.ELLIPSE;
            default -> Geometry.RECT;
        };

        return new DocxShape(geometry, css.length("width"), css.length("height"), stroke, strokeWidth,
                filled ? vmlColor(element.getAttribute("fillcolor"), new int[]{255, 255, 255}) : null,
                false, false);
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

    private static boolean hasText(Element shape) {
        return shape.getElementsByTagNameNS(DocxStyles.W, "t").getLength() > 0;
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
