package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Resolves the subset of DOCX run styling required by CODE-02.
 *
 * <p>Resolution order:</p>
 *
 * <ol>
 *     <li>renderer defaults;</li>
 *     <li>base paragraph styles;</li>
 *     <li>paragraph style;</li>
 *     <li>run character style;</li>
 *     <li>direct run properties.</li>
 * </ol>
 */
final class DocxRunStyleResolver {

    private static final float DEFAULT_FONT_SIZE = 11.0f;

    private final XWPFStyles styles;

    DocxRunStyleResolver(XWPFDocument document) {
        this.styles = document.getStyles();
    }

    ResolvedRunStyle resolve(
            XWPFParagraph paragraph,
            XWPFRun run
    ) {
        MutableRunStyle resolved =
                new MutableRunStyle();

        applyStyleChain(
                paragraph.getStyle(),
                resolved
        );

        Element directRunProperties = directChild(
                run.getCTR().getDomNode(),
                "rPr"
        );

        String characterStyleId = childAttribute(
                directRunProperties,
                "rStyle",
                "val"
        );

        applyStyleChain(
                characterStyleId,
                resolved
        );

        applyRunProperties(
                directRunProperties,
                resolved
        );

        return resolved.toResolved();
    }

    private void applyStyleChain(
            String styleId,
            MutableRunStyle target
    ) {
        if (styles == null
                || styleId == null
                || styleId.isBlank()) {
            return;
        }

        List<Element> chain = new ArrayList<>();
        Set<String> visited = new HashSet<>();

        String currentStyleId = styleId;

        while (currentStyleId != null
                && !currentStyleId.isBlank()
                && visited.add(currentStyleId)) {
            XWPFStyle style =
                    styles.getStyle(currentStyleId);

            if (style == null) {
                break;
            }

            Element styleElement =
                    asElement(
                            style.getCTStyle()
                                    .getDomNode()
                    );

            if (styleElement == null) {
                break;
            }

            chain.add(styleElement);

            currentStyleId = childAttribute(
                    styleElement,
                    "basedOn",
                    "val"
            );
        }

        for (int index = chain.size() - 1;
             index >= 0;
             index--) {
            Element runProperties = directChild(
                    chain.get(index),
                    "rPr"
            );

            applyRunProperties(
                    runProperties,
                    target
            );
        }
    }

    private void applyRunProperties(
            Element runProperties,
            MutableRunStyle target
    ) {
        if (runProperties == null) {
            return;
        }

        Element bold = directChild(
                runProperties,
                "b"
        );

        if (bold != null) {
            target.bold = booleanProperty(bold);
        }

        Element italic = directChild(
                runProperties,
                "i"
        );

        if (italic != null) {
            target.italic = booleanProperty(italic);
        }

        String sizeValue = childAttribute(
                runProperties,
                "sz",
                "val"
        );

        if (sizeValue != null) {
            try {
                float halfPoints =
                        Float.parseFloat(sizeValue);

                if (halfPoints > 0.0f) {
                    target.fontSize =
                            halfPoints / 2.0f;
                }
            } catch (NumberFormatException ignored) {
                // Keep the previously resolved size.
            }
        }

        String colorValue = childAttribute(
                runProperties,
                "color",
                "val"
        );

        RgbColor parsedColor =
                parseColor(colorValue);

        if (parsedColor != null) {
            target.red = parsedColor.red();
            target.green = parsedColor.green();
            target.blue = parsedColor.blue();
        }
    }

    private boolean booleanProperty(Element element) {
        String value = attribute(element, "val");

        if (value == null || value.isBlank()) {
            return true;
        }

        return switch (value.trim().toLowerCase()) {
            case "0", "false", "off", "no" -> false;
            default -> true;
        };
    }

    private RgbColor parseColor(String value) {
        if (value == null
                || value.isBlank()
                || "auto".equalsIgnoreCase(value)) {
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
            return null;
        }
    }

    private String childAttribute(
            Element parent,
            String childName,
            String attributeName
    ) {
        Element child = directChild(
                parent,
                childName
        );

        return child == null
                ? null
                : attribute(child, attributeName);
    }

    private Element directChild(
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
            Element element,
            String localName
    ) {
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

    private Element asElement(Node node) {
        return node instanceof Element element
                ? element
                : null;
    }

    record ResolvedRunStyle(
            boolean bold,
            boolean italic,
            float fontSize,
            int red,
            int green,
            int blue
    ) {
    }

    private record RgbColor(
            int red,
            int green,
            int blue
    ) {
    }

    private static final class MutableRunStyle {

        private boolean bold;
        private boolean italic;
        private float fontSize = DEFAULT_FONT_SIZE;
        private int red;
        private int green;
        private int blue;

        private ResolvedRunStyle toResolved() {
            return new ResolvedRunStyle(
                    bold,
                    italic,
                    fontSize,
                    red,
                    green,
                    blue
            );
        }
    }
}