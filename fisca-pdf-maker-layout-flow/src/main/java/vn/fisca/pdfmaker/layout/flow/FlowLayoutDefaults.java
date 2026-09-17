package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.LineSpacing;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;
import vn.fisca.pdfmaker.model.style.TextAlignment;
import vn.fisca.pdfmaker.text.LanguageTag;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextScript;

import java.util.Objects;

/**
 * Typed style and shaping defaults used until logical document nodes expose
 * resolved computed styles.
 *
 * @param fontStyle default computed font style
 * @param paragraphStyle default computed paragraph style
 * @param direction resolved text direction
 * @param script shaping script
 * @param language shaping language hint
 */
public record FlowLayoutDefaults(
        FontStyle fontStyle,
        ParagraphStyle paragraphStyle,
        TextDirection direction,
        TextScript script,
        LanguageTag language
) {

    public FlowLayoutDefaults {
        Objects.requireNonNull(
                fontStyle,
                "fontStyle must not be null"
        );

        Objects.requireNonNull(
                paragraphStyle,
                "paragraphStyle must not be null"
        );

        Objects.requireNonNull(
                direction,
                "direction must not be null"
        );

        Objects.requireNonNull(
                script,
                "script must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        if (!fontStyle.fontSize().isPositive()) {
            throw new IllegalArgumentException(
                    "fontStyle font size must be greater than zero"
            );
        }
    }

    /**
     * Creates LTR Latin defaults with normal unindented paragraphs.
     *
     * @param fontStyle default font style
     * @return flow-layout defaults
     */
    public static FlowLayoutDefaults latin(
            FontStyle fontStyle
    ) {
        return latin(
                fontStyle,
                defaultParagraphStyle()
        );
    }

    /**
     * Creates LTR Latin defaults with a paragraph style.
     *
     * @param fontStyle default font style
     * @param paragraphStyle default paragraph style
     * @return flow-layout defaults
     */
    public static FlowLayoutDefaults latin(
            FontStyle fontStyle,
            ParagraphStyle paragraphStyle
    ) {
        return new FlowLayoutDefaults(
                fontStyle,
                paragraphStyle,
                TextDirection.LEFT_TO_RIGHT,
                TextScript.LATIN,
                LanguageTag.UNDETERMINED
        );
    }

    /**
     * Returns the neutral paragraph defaults used by earlier stages.
     *
     * @return neutral paragraph style
     */
    public static ParagraphStyle defaultParagraphStyle() {
        return new ParagraphStyle(
                TextAlignment.START,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LineSpacing.normal(),
                false,
                false
        );
    }
}