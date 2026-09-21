package vn.fisca.pdfmaker.core;

import org.apache.poi.ooxml.POIXMLDocumentPart;
import org.apache.poi.openxml4j.exceptions.InvalidFormatException;
import org.apache.poi.openxml4j.opc.PackagePart;
import org.apache.poi.openxml4j.opc.PackageRelationship;
import org.apache.poi.util.XMLHelper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.apache.poi.xwpf.usermodel.XWPFSettings;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;
import org.xml.sax.SAXException;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Document-wide WordprocessingML definitions: styles, document defaults,
 * theme fonts, settings and numbering.
 *
 * <p>Parts are parsed once with the JDK DOM so the resolvers can use the
 * full DOM API. Element and attribute helpers also accept the XmlBeans DOM
 * nodes of document content.</p>
 */
final class DocxStyles {

    static final String W =
            "http://schemas.openxmlformats.org/wordprocessingml/2006/main";

    private static final String DRAWINGML =
            "http://schemas.openxmlformats.org/drawingml/2006/main";

    private final Map<String, Element> styles = new HashMap<>();
    private final Map<String, Element> abstractNumbering = new HashMap<>();
    private final Map<String, Element> numberingInstances = new HashMap<>();
    private Element runDefaults;
    private Element paragraphDefaults;
    private String defaultParagraphStyleId;
    private String defaultTableStyleId;
    private String minorLatinFont;
    private String majorLatinFont;
    private float defaultTabStop = 36.0f;
    /*
     * Packages without a compatibilityMode setting are treated as current
     * Word documents; only an explicit older mode changes table placement.
     */
    private int compatibilityMode = 15;
    private boolean normalOverridesTableStyleSizeAndJustification;
    private boolean evenAndOddHeaders;
    private boolean hasStylesPart;
    /** Font table entries by lower-case name: {altName, family class}. */
    private final Map<String, String[]> fontTable = new HashMap<>();
    private final Map<String, String> effectiveFonts = new HashMap<>();
    private java.util.function.Predicate<String> fontAvailable = family -> true;

    private DocxStyles() {
    }

    static DocxStyles load(XWPFDocument document) throws IOException {
        DocxStyles result = new DocxStyles();

        for (POIXMLDocumentPart.RelationPart relation
                : document.getRelationParts()) {
            POIXMLDocumentPart part = relation.getDocumentPart();

            if (part instanceof XWPFStyles) {
                result.readStyles(parse(part.getPackagePart()));
            } else if (part instanceof XWPFSettings) {
                result.readSettings(parse(part.getPackagePart()));
            } else if (part instanceof XWPFNumbering) {
                result.readNumbering(parse(part.getPackagePart()));
            }
        }

        try {
            for (PackageRelationship relationship
                    : document.getPackagePart().getRelationships()) {
                if (relationship.getRelationshipType().endsWith("/fontTable")) {
                    PackagePart fontTable = document.getPackagePart().getRelatedPart(relationship);

                    if (fontTable != null) {
                        result.readFontTable(parse(fontTable));
                    }
                }

                if (relationship.getRelationshipType().endsWith("/theme")) {
                    PackagePart theme = document.getPackagePart()
                            .getRelatedPart(relationship);

                    if (theme != null) {
                        result.readTheme(parse(theme));
                    }
                }
            }
        } catch (InvalidFormatException exception) {
            throw new IOException("Could not read DOCX theme part", exception);
        }

        return result;
    }

    /** Styles for a package without styles, settings or numbering parts. */
    static DocxStyles empty() {
        return new DocxStyles();
    }

    private static Document parse(PackagePart part) throws IOException {
        try (InputStream input = part.getInputStream()) {
            return XMLHelper.newDocumentBuilder().parse(input);
        } catch (SAXException exception) {
            throw new IOException(
                    "Could not read DOCX part " + part.getPartName(),
                    exception
            );
        }
    }

    private void readStyles(Document xml) {
        hasStylesPart = true;
        Element root = xml.getDocumentElement();
        Element docDefaults = child(root, "docDefaults");
        runDefaults = child(child(docDefaults, "rPrDefault"), "rPr");
        paragraphDefaults = child(child(docDefaults, "pPrDefault"), "pPr");

        for (Element style : children(root, "style")) {
            String id = attr(style, "styleId");

            if (id == null) {
                continue;
            }

            styles.put(id, style);

            if (isOn(style, "default")) {
                String type = attr(style, "type");

                if ("paragraph".equals(type)) {
                    defaultParagraphStyleId = id;
                } else if ("table".equals(type)) {
                    defaultTableStyleId = id;
                }
            }
        }
    }

    private void readSettings(Document xml) {
        Element root = xml.getDocumentElement();
        Float tabStop = twips(attr(child(root, "defaultTabStop"), "val"));

        if (tabStop != null && tabStop > 0.0f) {
            defaultTabStop = tabStop;
        }

        evenAndOddHeaders = onOff(child(root, "evenAndOddHeaders"), false);

        for (Element setting : children(child(root, "compat"), "compatSetting")) {
            String name = attr(setting, "name");
            String value = attr(setting, "val");

            if ("compatibilityMode".equals(name) && value != null) {
                try {
                    compatibilityMode = Integer.parseInt(value.trim());
                } catch (NumberFormatException ignored) {
                    // Keep the current Word default.
                }
            } else if ("overrideTableStyleFontSizeAndJustification".equals(name)) {
                normalOverridesTableStyleSizeAndJustification =
                        "1".equals(value) || "true".equalsIgnoreCase(value);
            }
        }
    }

    private void readFontTable(Document xml) {
        NodeList fonts = xml.getElementsByTagNameNS(W, "font");

        for (int index = 0; index < fonts.getLength(); index++) {
            Element font = (Element) fonts.item(index);
            String name = attr(font, "name");

            if (name != null) {
                fontTable.put(name.trim().toLowerCase(Locale.ROOT),
                        new String[]{attr(child(font, "altName"), "val"), attr(child(font, "family"), "val")});
            }
        }
    }

    /**
     * Tells the styles which families can be drawn, so {@link #effectiveFont}
     * can replace the others the way Word does.
     */
    void useFontAvailability(java.util.function.Predicate<String> available) {
        this.fontAvailable = available;
        effectiveFonts.clear();
    }

    /**
     * The family Word draws for a requested one: the family itself when it
     * can be drawn here or is a font Office machines have (one with known
     * metrics, such as Aptos); otherwise the font table's {@code w:altName}
     * when that one can be drawn.
     *
     * <p>Measured on hd-hkd.docx: an empty paragraph in "Arial MT", which no
     * machine has, whose font table entry reads {@code altName="Arial"}, is
     * one Arial line high in Word's PDF; drawn in the default Noto Sans it was
     * 3.8pt taller at 12pt and 1.5 spacing.</p>
     */
    String effectiveFont(String family) {
        if (family == null) {
            return null;
        }

        return effectiveFonts.computeIfAbsent(family, requested -> {
            if (DocxFontMetrics.known(requested) || fontAvailable.test(requested)) {
                return requested;
            }

            String[] entry = fontTable.get(requested.trim().toLowerCase(Locale.ROOT));
            String alternative = entry == null ? null : entry[0];

            return alternative != null && !alternative.isBlank() && fontAvailable.test(alternative)
                    ? alternative
                    : requested;
        });
    }

    private void readTheme(Document xml) {
        NodeList majors = xml.getElementsByTagNameNS(DRAWINGML, "majorFont");
        NodeList minors = xml.getElementsByTagNameNS(DRAWINGML, "minorFont");

        majorLatinFont = latinTypeface(majors);
        minorLatinFont = latinTypeface(minors);
    }

    private static String latinTypeface(NodeList fonts) {
        if (fonts.getLength() == 0) {
            return null;
        }

        NodeList latin = ((Element) fonts.item(0))
                .getElementsByTagNameNS(DRAWINGML, "latin");

        if (latin.getLength() == 0) {
            return null;
        }

        String typeface = ((Element) latin.item(0)).getAttribute("typeface");

        return typeface.isBlank() ? null : typeface;
    }

    private void readNumbering(Document xml) {
        Element root = xml.getDocumentElement();

        for (Element abstractNum : children(root, "abstractNum")) {
            String id = attr(abstractNum, "abstractNumId");

            if (id != null) {
                abstractNumbering.put(id, abstractNum);
            }
        }

        for (Element num : children(root, "num")) {
            String id = attr(num, "numId");

            if (id != null) {
                numberingInstances.put(id, num);
            }
        }
    }

    Element style(String id) {
        return id == null ? null : styles.get(id);
    }

    /**
     * Returns the style and its basedOn ancestors, root first.
     */
    List<Element> chain(String styleId) {
        List<Element> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();
        String current = styleId;

        while (current != null && visited.add(current)) {
            Element style = styles.get(current);

            if (style == null) {
                break;
            }

            chain.addFirst(style);
            current = attr(child(style, "basedOn"), "val");
        }

        return chain;
    }

    Element runDefaults() {
        return runDefaults;
    }

    /**
     * Font size when no {@code w:sz} appears anywhere in the style hierarchy.
     * With a styles part Word uses 10pt, the OOXML default: measured on
     * YeuCauTamDungDungChuKySo-CSG-2.docx, whose Times New Roman lines at
     * 1.3 spacing sit 15.0pt apart (10pt), not 16.4pt (11pt). Without one
     * Word falls back to its own Normal template, Calibri 11pt.
     */
    float defaultFontSize() {
        return hasStylesPart ? 10.0f : DocxRunStyleResolver.DEFAULT_FONT_SIZE;
    }

    Element paragraphDefaults() {
        return paragraphDefaults;
    }

    String defaultParagraphStyleId() {
        return defaultParagraphStyleId;
    }

    String defaultTableStyleId() {
        return defaultTableStyleId;
    }

    float defaultTabStop() {
        return defaultTabStop;
    }

    int compatibilityMode() {
        return compatibilityMode;
    }

    boolean normalOverridesTableStyleSizeAndJustification() {
        return normalOverridesTableStyleSizeAndJustification;
    }

    boolean evenAndOddHeaders() {
        return evenAndOddHeaders;
    }

    Element abstractNumbering(String id) {
        return id == null ? null : abstractNumbering.get(id);
    }

    Element numberingInstance(String id) {
        return id == null ? null : numberingInstances.get(id);
    }

    /**
     * Resolves a theme font reference such as {@code minorHAnsi}.
     */
    String themeFont(String reference) {
        if (reference == null) {
            return null;
        }

        String normalized = reference.toLowerCase(Locale.ROOT);

        if (normalized.startsWith("major")) {
            return majorLatinFont;
        }

        if (normalized.startsWith("minor")) {
            return minorLatinFont;
        }

        return null;
    }

    static Element child(Node parent, String localName) {
        if (parent == null) {
            return null;
        }

        NodeList nodes = parent.getChildNodes();

        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);

            if (node instanceof Element element
                    && localName.equals(element.getLocalName())
                    && W.equals(element.getNamespaceURI())) {
                return element;
            }
        }

        return null;
    }

    static List<Element> children(Node parent, String localName) {
        List<Element> result = new ArrayList<>();

        if (parent == null) {
            return result;
        }

        NodeList nodes = parent.getChildNodes();

        for (int index = 0; index < nodes.getLength(); index++) {
            Node node = nodes.item(index);

            if (node instanceof Element element
                    && localName.equals(element.getLocalName())
                    && W.equals(element.getNamespaceURI())) {
                result.add(element);
            }
        }

        return result;
    }

    static String attr(Node node, String localName) {
        if (!(node instanceof Element element)) {
            return null;
        }

        String value = element.getAttributeNS(W, localName);

        if (value.isEmpty()) {
            value = element.getAttribute("w:" + localName);
        }

        return value.isEmpty() ? null : value;
    }

    /**
     * Reads an on/off property element; a missing element yields
     * {@code fallback}.
     */
    static boolean onOff(Element element, boolean fallback) {
        if (element == null) {
            return fallback;
        }

        String value = attr(element, "val");

        if (value == null) {
            return true;
        }

        return switch (value.trim().toLowerCase(Locale.ROOT)) {
            case "0", "false", "off", "none" -> false;
            default -> true;
        };
    }

    private static boolean isOn(Element element, String attribute) {
        String value = attr(element, attribute);

        return value != null
                && ("1".equals(value) || "true".equalsIgnoreCase(value)
                || "on".equalsIgnoreCase(value));
    }

    static Float twips(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return Float.parseFloat(value.trim()) / 20.0f;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    static Integer integer(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return Integer.parseInt(value.trim());
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    /**
     * Parses a six-digit hex color; {@code auto} and invalid values yield
     * {@code null}.
     */
    static int[] hexColor(String value) {
        if (value == null
                || value.isBlank()
                || "auto".equalsIgnoreCase(value.trim())) {
            return null;
        }

        String normalized = value.trim();

        if (normalized.startsWith("#")) {
            normalized = normalized.substring(1);
        }

        if (normalized.length() != 6) {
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

    /**
     * Concatenates the text nodes below a node. XmlBeans DOM nodes do not
     * implement {@link Node#getTextContent()}.
     */
    static String text(Node node) {
        StringBuilder result = new StringBuilder();
        appendText(node, result);
        return result.toString();
    }

    private static void appendText(Node node, StringBuilder result) {
        if (node == null) {
            return;
        }

        short type = node.getNodeType();

        if (type == Node.TEXT_NODE || type == Node.CDATA_SECTION_NODE) {
            String value = node.getNodeValue();

            if (value != null) {
                result.append(value);
            }

            return;
        }

        NodeList nodes = node.getChildNodes();

        for (int index = 0; index < nodes.getLength(); index++) {
            appendText(nodes.item(index), result);
        }
    }
}
