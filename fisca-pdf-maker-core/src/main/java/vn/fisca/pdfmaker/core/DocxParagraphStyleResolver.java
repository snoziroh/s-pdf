package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFStyle;
import org.apache.poi.xwpf.usermodel.XWPFStyles;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Resolves paragraph alignment and spacing through the DOCX style chain.
 */
final class DocxParagraphStyleResolver {

    private static final float DEFAULT_LINE_HEIGHT = 18.0f;
    private static final float DEFAULT_SPACING_AFTER = 6.0f;

    private final XWPFStyles styles;

    DocxParagraphStyleResolver(XWPFDocument document) {
        this.styles = document.getStyles();
    }

    ResolvedParagraphStyle resolve(
            XWPFParagraph paragraph
    ) {
        MutableParagraphStyle resolved =
                new MutableParagraphStyle();

        applyStyleChain(
                paragraph.getStyle(),
                resolved
        );

        Element directParagraphProperties =
                directChild(
                        paragraph.getCTP()
                                .getDomNode(),
                        "pPr"
                );

        applyParagraphProperties(
                directParagraphProperties,
                resolved
        );

        return resolved.toResolved();
    }

    private void applyStyleChain(
            String styleId,
            MutableParagraphStyle target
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
            Element paragraphProperties =
                    directChild(
                            chain.get(index),
                            "pPr"
                    );

            applyParagraphProperties(
                    paragraphProperties,
                    target
            );
        }
    }

    private void applyParagraphProperties(
            Element paragraphProperties,
            MutableParagraphStyle target
    ) {
        if (paragraphProperties == null) {
            return;
        }

        String alignment = childAttribute(
                paragraphProperties,
                "jc",
                "val"
        );

        if (alignment != null) {
            target.alignment =
                    parseAlignment(alignment);
        }

        Element spacing = directChild(
                paragraphProperties,
                "spacing"
        );

        if (spacing == null) {
            return;
        }

        Float before = twips(
                attribute(spacing, "before")
        );

        if (before != null) {
            target.spacingBefore = before;
        }

        Float after = twips(
                attribute(spacing, "after")
        );

        if (after != null) {
            target.spacingAfter = after;
        }

        String lineValue =
                attribute(spacing, "line");

        if (lineValue == null) {
            return;
        }

        float numericLine;

        try {
            numericLine =
                    Float.parseFloat(lineValue);
        } catch (NumberFormatException ignored) {
            return;
        }

        if (numericLine <= 0.0f) {
            return;
        }

        String lineRule =
                attribute(spacing, "lineRule");

        String normalizedRule = lineRule == null
                ? "auto"
                : lineRule.trim()
                .toLowerCase(Locale.ROOT);

        switch (normalizedRule) {
            case "exact" ->
                    target.lineHeight =
                            numericLine / 20.0f;

            case "atleast", "at-least" ->
                    target.lineHeight = Math.max(
                            target.lineHeight,
                            numericLine / 20.0f
                    );

            default ->
                    target.lineHeight =
                            DEFAULT_LINE_HEIGHT
                                    * numericLine
                                    / 240.0f;
        }
    }

    private ParagraphAlignment parseAlignment(
            String value
    ) {
        return switch (
                value.trim().toLowerCase(Locale.ROOT)
                ) {
            case "center" ->
                    ParagraphAlignment.CENTER;

            case "right", "end" ->
                    ParagraphAlignment.RIGHT;

            case "both", "distribute",
                 "thai-distribute" ->
                    ParagraphAlignment.JUSTIFY;

            default ->
                    ParagraphAlignment.LEFT;
        };
    }

    private Float twips(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return Float.parseFloat(value)
                    / 20.0f;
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

    enum ParagraphAlignment {
        LEFT,
        CENTER,
        RIGHT,
        JUSTIFY
    }

    record ResolvedParagraphStyle(
            ParagraphAlignment alignment,
            float spacingBefore,
            float spacingAfter,
            float lineHeight
    ) {
    }

    private static final class MutableParagraphStyle {

        private ParagraphAlignment alignment =
                ParagraphAlignment.LEFT;

        private float spacingBefore;
        private float spacingAfter =
                DEFAULT_SPACING_AFTER;

        private float lineHeight =
                DEFAULT_LINE_HEIGHT;

        private ResolvedParagraphStyle toResolved() {
            return new ResolvedParagraphStyle(
                    alignment,
                    spacingBefore,
                    spacingAfter,
                    lineHeight
            );
        }
    }
}