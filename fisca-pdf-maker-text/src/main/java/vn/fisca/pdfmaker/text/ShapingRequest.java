package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Immutable request for shaping one directional text run.
 *
 * <p>The font must already have been resolved by the font subsystem before
 * this request is created.</p>
 *
 * @param text source text
 * @param font resolved font
 * @param fontSize requested font size
 * @param direction resolved run direction
 * @param script shaping script
 * @param language shaping language hint
 */
public record ShapingRequest(
        String text,
        ResolvedFont font,
        LayoutUnit fontSize,
        TextDirection direction,
        TextScript script,
        LanguageTag language
) {

    public ShapingRequest {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        Objects.requireNonNull(
                font,
                "font must not be null"
        );

        Objects.requireNonNull(
                fontSize,
                "fontSize must not be null"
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

        if (!fontSize.isPositive()) {
            throw new IllegalArgumentException(
                    "fontSize must be greater than zero"
            );
        }
    }
}