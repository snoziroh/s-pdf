package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.w3c.dom.Element;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Resolves paragraph formatting through Word's style hierarchy: document
 * defaults, table style, paragraph style chain, the numbering level, then
 * direct paragraph properties.
 */
final class DocxParagraphStyleResolver {

    private final DocxStyles styles;

    DocxParagraphStyleResolver(DocxStyles styles) {
        this.styles = styles;
    }

    ResolvedParagraphStyle resolve(XWPFParagraph paragraph) {
        return resolve(paragraph, null, null);
    }

    /**
     * @param tableStyleId style of the enclosing table, or {@code null}
     * @param numbering numbering definitions used to apply list level
     *                  indentation, or {@code null}
     */
    ResolvedParagraphStyle resolve(
            XWPFParagraph paragraph,
            String tableStyleId,
            DocxNumbering numbering
    ) {
        MutableParagraphStyle style = new MutableParagraphStyle();
        apply(styles.paragraphDefaults(), style);
        Alignment tableAlignment = null;

        if (tableStyleId != null) {
            for (Element tableStyle : styles.chain(tableStyleId)) {
                Element properties = DocxStyles.child(tableStyle, "pPr");
                apply(properties, style);

                if (DocxStyles.child(properties, "jc") != null) {
                    tableAlignment = style.alignment;
                }
            }
        }

        String paragraphStyleId = paragraph.getStyle();
        String effectiveStyleId = paragraphStyleId == null
                ? styles.defaultParagraphStyleId()
                : paragraphStyleId;
        Element defaultStyle = styles.style(styles.defaultParagraphStyleId());
        String defaultsAlignment = DocxStyles.attr(
                DocxStyles.child(styles.paragraphDefaults(), "jc"), "val");

        for (Element paragraphStyle : styles.chain(effectiveStyleId)) {
            Element properties = DocxStyles.child(paragraphStyle, "pPr");
            apply(properties, style);

            if (paragraphStyle == defaultStyle && tableAlignment != null) {
                String normalAlignment = DocxStyles.attr(DocxStyles.child(properties, "jc"), "val");

                /*
                 * The table style's justification beats the Normal style
                 * unless overrideTableStyleFontSizeAndJustification is set
                 * and Normal differs from the document defaults.
                 */
                if (normalAlignment == null
                        || !styles.normalOverridesTableStyleSizeAndJustification()
                        || normalAlignment.equals(defaultsAlignment)) {
                    style.alignment = tableAlignment;
                }
            }
        }

        Element direct = DocxStyles.child(paragraph.getCTP().getDomNode(), "pPr");
        Element directNumbering = DocxStyles.child(direct, "numPr");

        if (directNumbering != null) {
            readNumbering(directNumbering, style);
        }

        if (numbering != null && style.numId != null) {
            DocxNumbering.Level level = numbering.level(style.numId, style.numLevel);

            if (level != null) {
                apply(level.paragraphProperties(), style);
            }
        }

        apply(direct, style);
        style.styleId = effectiveStyleId;

        if ("0".equals(style.numId)) {
            style.numId = null;
        }

        return style.toResolved();
    }

    private void apply(Element properties, MutableParagraphStyle target) {
        if (properties == null) {
            return;
        }

        String alignment = DocxStyles.attr(DocxStyles.child(properties, "jc"), "val");

        if (alignment != null) {
            target.alignment = switch (alignment.toLowerCase(Locale.ROOT)) {
                case "center" -> Alignment.CENTER;
                case "right", "end" -> Alignment.RIGHT;
                case "both", "distribute", "thaidistribute", "lowkashida",
                     "mediumkashida", "highkashida" -> Alignment.JUSTIFY;
                default -> Alignment.LEFT;
            };
        }

        Element spacing = DocxStyles.child(properties, "spacing");

        if (spacing != null) {
            Float before = DocxStyles.twips(DocxStyles.attr(spacing, "before"));
            Float after = DocxStyles.twips(DocxStyles.attr(spacing, "after"));

            if (before != null) {
                target.spacingBefore = before;
            }

            if (after != null) {
                target.spacingAfter = after;
            }

            String beforeAuto = DocxStyles.attr(spacing, "beforeAutospacing");
            String afterAuto = DocxStyles.attr(spacing, "afterAutospacing");

            if (beforeAuto != null) {
                target.beforeAutospacing = isTrue(beforeAuto);
            }

            if (afterAuto != null) {
                target.afterAutospacing = isTrue(afterAuto);
            }

            Integer line = DocxStyles.integer(DocxStyles.attr(spacing, "line"));

            if (line != null && line > 0) {
                String rule = DocxStyles.attr(spacing, "lineRule");
                target.lineRule = rule == null
                        ? LineRule.AUTO
                        : switch (rule.toLowerCase(Locale.ROOT)) {
                    case "exact" -> LineRule.EXACT;
                    case "atleast" -> LineRule.AT_LEAST;
                    default -> LineRule.AUTO;
                };
                target.line = target.lineRule == LineRule.AUTO
                        ? line / 240.0f
                        : line / 20.0f;
            }
        }

        Element indentation = DocxStyles.child(properties, "ind");

        if (indentation != null) {
            Float left = DocxStyles.twips(DocxStyles.attr(indentation, "left"));

            if (left == null) {
                left = DocxStyles.twips(DocxStyles.attr(indentation, "start"));
            }

            Float right = DocxStyles.twips(DocxStyles.attr(indentation, "right"));

            if (right == null) {
                right = DocxStyles.twips(DocxStyles.attr(indentation, "end"));
            }

            Float firstLine = DocxStyles.twips(DocxStyles.attr(indentation, "firstLine"));
            Float hanging = DocxStyles.twips(DocxStyles.attr(indentation, "hanging"));

            if (left != null) {
                target.indentLeft = left;
            }

            if (right != null) {
                target.indentRight = right;
            }

            if (hanging != null) {
                target.indentFirstLine = -hanging;
            } else if (firstLine != null) {
                target.indentFirstLine = firstLine;
            }
        }

        for (Element tab : DocxStyles.children(DocxStyles.child(properties, "tabs"), "tab")) {
            Float position = DocxStyles.twips(DocxStyles.attr(tab, "pos"));
            String type = DocxStyles.attr(tab, "val");

            if (position == null || type == null) {
                continue;
            }

            float stop = position;
            target.tabs.removeIf(existing -> Math.abs(existing.position() - stop) < 0.01f);

            TabType tabType = switch (type) {
                case "clear" -> null;
                case "center" -> TabType.CENTER;
                case "right", "end" -> TabType.RIGHT;
                case "decimal" -> TabType.DECIMAL;
                case "bar" -> TabType.BAR;
                case "num" -> TabType.LEFT;
                default -> TabType.LEFT;
            };

            if (tabType != null) {
                target.tabs.add(new TabStop(position, tabType, DocxStyles.attr(tab, "leader")));
            }
        }

        Element borders = DocxStyles.child(properties, "pBdr");

        if (borders != null) {
            target.top = border(DocxStyles.child(borders, "top"), target.top);
            target.bottom = border(DocxStyles.child(borders, "bottom"), target.bottom);
            target.left = border(DocxStyles.child(borders, "left"), target.left);
            target.right = border(DocxStyles.child(borders, "right"), target.right);
            target.between = border(DocxStyles.child(borders, "between"), target.between);
        }

        Element shading = DocxStyles.child(properties, "shd");

        if (shading != null) {
            target.shading = DocxStyles.hexColor(DocxStyles.attr(shading, "fill"));
        }

        target.contextualSpacing = DocxStyles.onOff(
                DocxStyles.child(properties, "contextualSpacing"), target.contextualSpacing);
        target.keepNext = DocxStyles.onOff(DocxStyles.child(properties, "keepNext"), target.keepNext);
        target.keepLines = DocxStyles.onOff(DocxStyles.child(properties, "keepLines"), target.keepLines);
        target.widowControl = DocxStyles.onOff(
                DocxStyles.child(properties, "widowControl"), target.widowControl);
        target.pageBreakBefore = DocxStyles.onOff(
                DocxStyles.child(properties, "pageBreakBefore"), target.pageBreakBefore);

        Element numbering = DocxStyles.child(properties, "numPr");

        if (numbering != null) {
            readNumbering(numbering, target);
        }
    }

    private static void readNumbering(Element numbering, MutableParagraphStyle target) {
        String numId = DocxStyles.attr(DocxStyles.child(numbering, "numId"), "val");
        Integer level = DocxStyles.integer(DocxStyles.attr(DocxStyles.child(numbering, "ilvl"), "val"));

        if (numId != null) {
            target.numId = numId;
        }

        if (level != null) {
            target.numLevel = Math.max(0, Math.min(8, level));
        }
    }

    private static Border border(Element element, Border inherited) {
        if (element == null) {
            return inherited;
        }

        String value = DocxStyles.attr(element, "val");

        if (value == null || "nil".equals(value) || "none".equals(value)) {
            return null;
        }

        Integer size = DocxStyles.integer(DocxStyles.attr(element, "sz"));
        Integer space = DocxStyles.integer(DocxStyles.attr(element, "space"));
        int[] color = DocxStyles.hexColor(DocxStyles.attr(element, "color"));
        float width = size == null ? 0.5f : Math.max(0.25f, size / 8.0f);

        if ("double".equals(value)) {
            width *= 3.0f;
        }

        return new Border(
                width,
                space == null ? 0.0f : space,
                color == null ? new int[]{0, 0, 0} : color
        );
    }

    private static boolean isTrue(String value) {
        return "1".equals(value) || "true".equalsIgnoreCase(value) || "on".equalsIgnoreCase(value);
    }

    enum Alignment {
        LEFT,
        CENTER,
        RIGHT,
        JUSTIFY
    }

    enum LineRule {
        AUTO,
        EXACT,
        AT_LEAST
    }

    enum TabType {
        LEFT,
        CENTER,
        RIGHT,
        DECIMAL,
        BAR
    }

    record TabStop(float position, TabType type, String leader) {
    }

    /**
     * Paragraph border side.
     *
     * @param width line width in points
     * @param space distance from text in points
     * @param color RGB components
     */
    record Border(float width, float space, int[] color) {

        boolean sameAs(Border other) {
            return other != null
                    && width == other.width
                    && space == other.space
                    && java.util.Arrays.equals(color, other.color);
        }
    }

    /**
     * Resolved paragraph formatting. Lengths are in points;
     * {@code indentFirstLine} is negative for a hanging indent and
     * {@code line} is a multiplier for {@link LineRule#AUTO}.
     */
    record ResolvedParagraphStyle(
            String styleId,
            Alignment alignment,
            float spacingBefore,
            float spacingAfter,
            boolean beforeAutospacing,
            boolean afterAutospacing,
            LineRule lineRule,
            float line,
            boolean contextualSpacing,
            float indentLeft,
            float indentRight,
            float indentFirstLine,
            List<TabStop> tabs,
            Border top,
            Border bottom,
            Border left,
            Border right,
            Border between,
            int[] shading,
            boolean keepNext,
            boolean keepLines,
            boolean widowControl,
            boolean pageBreakBefore,
            String numId,
            int numLevel
    ) {
        ResolvedParagraphStyle {
            tabs = List.copyOf(tabs);
        }

        float effectiveSpacingBefore() {
            return beforeAutospacing ? 14.0f : spacingBefore;
        }

        float effectiveSpacingAfter() {
            return afterAutospacing ? 14.0f : spacingAfter;
        }

        boolean hasBorders() {
            return top != null || bottom != null || left != null || right != null;
        }

        /** Whether two consecutive paragraphs share one border box. */
        boolean sharesBorderBoxWith(ResolvedParagraphStyle other) {
            return hasBorders()
                    && sameBorder(top, other.top)
                    && sameBorder(bottom, other.bottom)
                    && sameBorder(left, other.left)
                    && sameBorder(right, other.right)
                    && indentLeft == other.indentLeft
                    && indentRight == other.indentRight;
        }

        private static boolean sameBorder(Border first, Border second) {
            return first == null ? second == null : first.sameAs(second);
        }
    }

    private static final class MutableParagraphStyle {

        private String styleId;
        private Alignment alignment = Alignment.LEFT;
        private float spacingBefore;
        private float spacingAfter;
        private boolean beforeAutospacing;
        private boolean afterAutospacing;
        private LineRule lineRule = LineRule.AUTO;
        private float line = 1.0f;
        private boolean contextualSpacing;
        private float indentLeft;
        private float indentRight;
        private float indentFirstLine;
        private final List<TabStop> tabs = new ArrayList<>();
        private Border top;
        private Border bottom;
        private Border left;
        private Border right;
        private Border between;
        private int[] shading;
        private boolean keepNext;
        private boolean keepLines;
        /**
         * Word applies widow/orphan control unless the style hierarchy turns
         * it off: files it writes carry {@code w:widowControl w:val="0"},
         * never a bare "on". Measured with a real contract that declares it
         * nowhere: Word moved a paragraph's lone first line to the next page,
         * and kept it once the paragraph set {@code w:val="0"}.
         */
        private boolean widowControl = true;
        private boolean pageBreakBefore;
        private String numId;
        private int numLevel;

        private ResolvedParagraphStyle toResolved() {
            tabs.sort(Comparator.comparingDouble(TabStop::position));

            return new ResolvedParagraphStyle(
                    styleId,
                    alignment,
                    spacingBefore,
                    spacingAfter,
                    beforeAutospacing,
                    afterAutospacing,
                    lineRule,
                    line,
                    contextualSpacing,
                    indentLeft,
                    indentRight,
                    indentFirstLine,
                    tabs,
                    top,
                    bottom,
                    left,
                    right,
                    between,
                    shading,
                    keepNext,
                    keepLines,
                    widowControl,
                    pageBreakBefore,
                    numId,
                    numLevel
            );
        }
    }
}
