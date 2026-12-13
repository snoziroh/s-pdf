package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Resolves run formatting through Word's style hierarchy.
 *
 * <p>Order: document defaults, table style, paragraph style chain,
 * character style chain, then direct run properties. The table style's font
 * size still beats the Normal style unless
 * {@code overrideTableStyleFontSizeAndJustification} is set and Normal
 * differs from the document defaults.</p>
 */
final class DocxRunStyleResolver {

    static final float DEFAULT_FONT_SIZE = 11.0f;

    private static final Map<String, int[]> HIGHLIGHTS = Map.ofEntries(
            Map.entry("black", new int[]{0, 0, 0}),
            Map.entry("blue", new int[]{0, 0, 255}),
            Map.entry("cyan", new int[]{0, 255, 255}),
            Map.entry("green", new int[]{0, 255, 0}),
            Map.entry("magenta", new int[]{255, 0, 255}),
            Map.entry("red", new int[]{255, 0, 0}),
            Map.entry("yellow", new int[]{255, 255, 0}),
            Map.entry("white", new int[]{255, 255, 255}),
            Map.entry("darkblue", new int[]{0, 0, 139}),
            Map.entry("darkcyan", new int[]{0, 139, 139}),
            Map.entry("darkgreen", new int[]{0, 100, 0}),
            Map.entry("darkmagenta", new int[]{128, 0, 128}),
            Map.entry("darkred", new int[]{139, 0, 0}),
            Map.entry("darkyellow", new int[]{128, 128, 0}),
            Map.entry("darkgray", new int[]{169, 169, 169}),
            Map.entry("lightgray", new int[]{211, 211, 211})
    );

    private final DocxStyles styles;

    DocxRunStyleResolver(DocxStyles styles) {
        this.styles = styles;
    }

    ResolvedRunStyle resolve(XWPFParagraph paragraph, XWPFRun run) {
        return resolve(paragraph, run.getCTR().getDomNode(), null);
    }

    ResolvedRunStyle resolve(XWPFParagraph paragraph, Node runNode) {
        return resolve(paragraph, runNode, null);
    }

    /**
     * Resolves a {@code w:r} node; {@code null} yields the paragraph-level
     * formatting without run properties.
     */
    ResolvedRunStyle resolve(
            XWPFParagraph paragraph,
            Node runNode,
            String tableStyleId
    ) {
        MutableRunStyle style = paragraphLevel(paragraph, tableStyleId);
        Element direct = runNode == null
                ? null
                : DocxStyles.child(runNode, "rPr");

        for (Element characterStyle
                : styles.chain(DocxStyles.attr(DocxStyles.child(direct, "rStyle"), "val"))) {
            apply(DocxStyles.child(characterStyle, "rPr"), style);
        }

        apply(direct, style);
        return style.toResolved();
    }

    /** Formatting of the paragraph mark, used for empty paragraphs. */
    ResolvedRunStyle resolveParagraphMark(
            XWPFParagraph paragraph,
            String tableStyleId
    ) {
        MutableRunStyle style = paragraphLevel(paragraph, tableStyleId);
        apply(paragraphMarkProperties(paragraph), style);
        return style.toResolved();
    }

    /**
     * Formatting of a list label: the paragraph mark properties overlaid with
     * the numbering level's run properties.
     */
    ResolvedRunStyle resolveNumberingLabel(
            XWPFParagraph paragraph,
            String tableStyleId,
            Element levelRunProperties
    ) {
        MutableRunStyle style = paragraphLevel(paragraph, tableStyleId);
        apply(paragraphMarkProperties(paragraph), style);
        style.underline = Underline.NONE;
        style.highlight = null;
        apply(levelRunProperties, style);
        return style.toResolved();
    }

    private Element paragraphMarkProperties(XWPFParagraph paragraph) {
        return DocxStyles.child(
                DocxStyles.child(paragraph.getCTP().getDomNode(), "pPr"),
                "rPr"
        );
    }

    private MutableRunStyle paragraphLevel(
            XWPFParagraph paragraph,
            String tableStyleId
    ) {
        MutableRunStyle style = new MutableRunStyle();
        style.fontSize = styles.defaultFontSize();
        apply(styles.runDefaults(), style);
        Float tableSize = null;

        if (tableStyleId != null) {
            for (Element tableStyle : styles.chain(tableStyleId)) {
                Element properties = DocxStyles.child(tableStyle, "rPr");
                apply(properties, style);
                Float size = halfPoints(DocxStyles.child(properties, "sz"));

                if (size != null) {
                    tableSize = size;
                }
            }
        }

        String paragraphStyleId = paragraph.getStyle();
        Element defaultStyle = styles.style(styles.defaultParagraphStyleId());
        Float defaultsSize = halfPoints(DocxStyles.child(styles.runDefaults(), "sz"));

        for (Element paragraphStyle : styles.chain(
                paragraphStyleId == null
                        ? styles.defaultParagraphStyleId()
                        : paragraphStyleId
        )) {
            Element properties = DocxStyles.child(paragraphStyle, "rPr");
            apply(properties, style);

            if (paragraphStyle == defaultStyle && tableSize != null) {
                Float normalSize = halfPoints(DocxStyles.child(properties, "sz"));

                /*
                 * The table style's font size beats the Normal style unless
                 * overrideTableStyleFontSizeAndJustification is set and Normal
                 * differs from the document defaults.
                 */
                if (normalSize == null
                        || !styles.normalOverridesTableStyleSizeAndJustification()
                        || normalSize.equals(defaultsSize)) {
                    style.fontSize = tableSize;
                }
            }
        }

        return style;
    }

    private static Float halfPoints(Element size) {
        String value = DocxStyles.attr(size, "val");

        if (value == null) {
            return null;
        }

        try {
            float parsed = Float.parseFloat(value.trim()) / 2.0f;
            return parsed > 0.0f ? parsed : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    private void apply(Element properties, MutableRunStyle target) {
        if (properties == null) {
            return;
        }

        Element fonts = DocxStyles.child(properties, "rFonts");

        if (fonts != null) {
            String theme = DocxStyles.attr(fonts, "asciiTheme");

            if (theme == null) {
                theme = DocxStyles.attr(fonts, "hAnsiTheme");
            }

            String family = theme == null ? null : styles.themeFont(theme);

            if (family == null) {
                family = DocxStyles.attr(fonts, "ascii");
            }

            if (family == null) {
                family = DocxStyles.attr(fonts, "hAnsi");
            }

            if (family != null) {
                target.fontFamily = styles.effectiveFont(family);
            }
        }

        target.bold = DocxStyles.onOff(DocxStyles.child(properties, "b"), target.bold);
        target.italic = DocxStyles.onOff(DocxStyles.child(properties, "i"), target.italic);
        target.strike = DocxStyles.onOff(DocxStyles.child(properties, "strike"), target.strike);
        target.doubleStrike = DocxStyles.onOff(DocxStyles.child(properties, "dstrike"), target.doubleStrike);
        target.caps = DocxStyles.onOff(DocxStyles.child(properties, "caps"), target.caps);
        target.smallCaps = DocxStyles.onOff(DocxStyles.child(properties, "smallCaps"), target.smallCaps);
        target.hidden = DocxStyles.onOff(DocxStyles.child(properties, "vanish"), target.hidden);

        String size = DocxStyles.attr(DocxStyles.child(properties, "sz"), "val");

        if (size != null) {
            try {
                float halfPoints = Float.parseFloat(size.trim());

                if (halfPoints > 0.0f) {
                    target.fontSize = halfPoints / 2.0f;
                }
            } catch (NumberFormatException ignored) {
                // Keep the inherited size.
            }
        }

        Element color = DocxStyles.child(properties, "color");

        if (color != null) {
            int[] rgb = DocxStyles.hexColor(DocxStyles.attr(color, "val"));
            target.color = rgb == null ? new int[]{0, 0, 0} : rgb;
        }

        Element underline = DocxStyles.child(properties, "u");

        if (underline != null) {
            target.underline = Underline.parse(DocxStyles.attr(underline, "val"));
        }

        String verticalAlign = DocxStyles.attr(DocxStyles.child(properties, "vertAlign"), "val");

        if (verticalAlign != null) {
            target.verticalAlign = switch (verticalAlign) {
                case "superscript" -> VerticalAlign.SUPERSCRIPT;
                case "subscript" -> VerticalAlign.SUBSCRIPT;
                default -> VerticalAlign.BASELINE;
            };
        }

        String highlight = DocxStyles.attr(DocxStyles.child(properties, "highlight"), "val");

        if (highlight != null) {
            target.highlight = HIGHLIGHTS.get(highlight.toLowerCase(Locale.ROOT));
        }

        Element shading = DocxStyles.child(properties, "shd");

        if (shading != null && target.highlight == null) {
            target.highlight = DocxStyles.hexColor(DocxStyles.attr(shading, "fill"));
        }

        Float spacing = DocxStyles.twips(DocxStyles.attr(DocxStyles.child(properties, "spacing"), "val"));

        if (spacing != null) {
            target.characterSpacing = spacing;
        }

        String position = DocxStyles.attr(DocxStyles.child(properties, "position"), "val");

        if (position != null) {
            try {
                target.position = Float.parseFloat(position.trim()) / 2.0f;
            } catch (NumberFormatException ignored) {
                // Keep the inherited position.
            }
        }
    }

    enum Underline {
        NONE,
        SINGLE,
        WORDS,
        DOUBLE,
        THICK;

        static Underline parse(String value) {
            if (value == null) {
                return SINGLE;
            }

            return switch (value) {
                case "none" -> NONE;
                case "words" -> WORDS;
                case "double" -> DOUBLE;
                case "thick", "dottedHeavy", "dashedHeavy", "dashLongHeavy",
                     "dashDotHeavy", "dashDotDotHeavy", "wavyHeavy" -> THICK;
                default -> SINGLE;
            };
        }
    }

    enum VerticalAlign {
        BASELINE,
        SUPERSCRIPT,
        SUBSCRIPT
    }

    /**
     * Resolved run formatting. Color components are 0-255; {@code highlight}
     * is null when the run has no background.
     */
    record ResolvedRunStyle(
            boolean bold,
            boolean italic,
            float fontSize,
            int red,
            int green,
            int blue,
            String fontFamily,
            Underline underline,
            boolean strike,
            boolean doubleStrike,
            boolean caps,
            boolean smallCaps,
            boolean hidden,
            VerticalAlign verticalAlign,
            int[] highlight,
            float characterSpacing,
            float position,
            int glyphFallback
    ) {
        /**
         * The same style drawn with one of the kit's glyph fallback fonts (1 is the first), for characters the run's
         * own font has no glyph for. 0 draws with the run's own font. Line metrics still come from
         * {@link #fontFamily}.
         */
        ResolvedRunStyle withGlyphFallback(int fallback) {
            return new ResolvedRunStyle(
                    bold, italic, fontSize, red, green, blue, fontFamily, underline, strike,
                    doubleStrike, caps, smallCaps, hidden, verticalAlign, highlight,
                    characterSpacing, position, fallback
            );
        }

        /** The same style drawn in another family. */
        ResolvedRunStyle withFontFamily(String family) {
            return new ResolvedRunStyle(
                    bold, italic, fontSize, red, green, blue, family, underline, strike,
                    doubleStrike, caps, smallCaps, hidden, verticalAlign, highlight,
                    characterSpacing, position, glyphFallback
            );
        }

        /** Size used for glyphs after superscript/subscript reduction. */
        float glyphSize() {
            return verticalAlign == VerticalAlign.BASELINE
                    ? fontSize
                    : fontSize * 0.65f;
        }

        /** Baseline shift upwards in points. */
        float baselineShift() {
            return switch (verticalAlign) {
                case SUPERSCRIPT -> position + fontSize * 0.33f;
                case SUBSCRIPT -> position - fontSize * 0.14f;
                case BASELINE -> position;
            };
        }

        DocxFontMetrics.Metrics metrics() {
            return DocxFontMetrics.forFamily(fontFamily);
        }

        @Override
        public boolean equals(Object other) {
            return other instanceof ResolvedRunStyle that
                    && bold == that.bold
                    && italic == that.italic
                    && fontSize == that.fontSize
                    && red == that.red
                    && green == that.green
                    && blue == that.blue
                    && java.util.Objects.equals(fontFamily, that.fontFamily)
                    && underline == that.underline
                    && strike == that.strike
                    && doubleStrike == that.doubleStrike
                    && caps == that.caps
                    && smallCaps == that.smallCaps
                    && hidden == that.hidden
                    && verticalAlign == that.verticalAlign
                    && java.util.Arrays.equals(highlight, that.highlight)
                    && characterSpacing == that.characterSpacing
                    && position == that.position
                    && glyphFallback == that.glyphFallback;
        }

        @Override
        public int hashCode() {
            return java.util.Objects.hash(
                    bold, italic, fontSize, red, green, blue, fontFamily,
                    underline, strike, doubleStrike, caps, smallCaps, hidden,
                    verticalAlign, java.util.Arrays.hashCode(highlight),
                    characterSpacing, position, glyphFallback
            );
        }
    }

    private static final class MutableRunStyle {

        private boolean bold;
        private boolean italic;
        private float fontSize = DEFAULT_FONT_SIZE;
        private int[] color = {0, 0, 0};
        private String fontFamily;
        private Underline underline = Underline.NONE;
        private boolean strike;
        private boolean doubleStrike;
        private boolean caps;
        private boolean smallCaps;
        private boolean hidden;
        private VerticalAlign verticalAlign = VerticalAlign.BASELINE;
        private int[] highlight;
        private float characterSpacing;
        private float position;

        private ResolvedRunStyle toResolved() {
            return new ResolvedRunStyle(
                    bold,
                    italic,
                    fontSize,
                    color[0],
                    color[1],
                    color[2],
                    fontFamily,
                    underline,
                    strike,
                    doubleStrike,
                    caps,
                    smallCaps,
                    hidden,
                    verticalAlign,
                    highlight,
                    characterSpacing,
                    position,
                    0
            );
        }
    }
}
