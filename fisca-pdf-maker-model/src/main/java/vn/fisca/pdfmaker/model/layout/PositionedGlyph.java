package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * One shaped and positioned glyph.
 *
 * <p>The text engine is responsible for creating these values. The rendering
 * layer must not perform shaping or calculate advances.</p>
 *
 * @param glyphId glyph identifier in the resolved font
 * @param advance horizontal advance after this glyph
 * @param offsetX horizontal offset relative to the current pen position
 * @param offsetY vertical offset relative to the baseline
 * @param unicodeText Unicode text represented by this glyph or glyph cluster
 */
public record PositionedGlyph(
        int glyphId,
        LayoutUnit advance,
        LayoutUnit offsetX,
        LayoutUnit offsetY,
        String unicodeText
) {

    public PositionedGlyph {
        if (glyphId < 0) {
            throw new IllegalArgumentException(
                    "glyphId must not be negative: " + glyphId
            );
        }

        Objects.requireNonNull(advance, "advance must not be null");
        Objects.requireNonNull(offsetX, "offsetX must not be null");
        Objects.requireNonNull(offsetY, "offsetY must not be null");
        Objects.requireNonNull(
                unicodeText,
                "unicodeText must not be null"
        );
    }
}