package vn.fisca.pdfmaker.model.layout;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.Color;

import java.util.List;
import java.util.Objects;

/**
 * Draws an already-shaped and positioned glyph run.
 *
 * <p>The renderer must use the supplied glyph identifiers, advances and
 * offsets directly. It must not perform text shaping, line breaking or
 * text measurement.</p>
 *
 * @param fontResourceId resolved font resource
 * @param fontSize font size
 * @param baselineX x coordinate of the baseline origin
 * @param baselineY y coordinate of the baseline origin
 * @param glyphs positioned glyph sequence
 * @param color glyph colour
 */
public record DrawGlyphRun(
        FontResourceId fontResourceId,
        LayoutUnit fontSize,
        LayoutUnit baselineX,
        LayoutUnit baselineY,
        List<PositionedGlyph> glyphs,
        Color color
) implements DrawingCommand {

    public DrawGlyphRun {
        Objects.requireNonNull(
                fontResourceId,
                "fontResourceId must not be null"
        );
        Objects.requireNonNull(fontSize, "fontSize must not be null");
        Objects.requireNonNull(
                baselineX,
                "baselineX must not be null"
        );
        Objects.requireNonNull(
                baselineY,
                "baselineY must not be null"
        );
        Objects.requireNonNull(glyphs, "glyphs must not be null");
        Objects.requireNonNull(color, "color must not be null");

        if (!fontSize.isPositive()) {
            throw new IllegalArgumentException(
                    "fontSize must be greater than zero"
            );
        }

        if (glyphs.isEmpty()) {
            throw new IllegalArgumentException(
                    "glyphs must not be empty"
            );
        }

        glyphs = List.copyOf(glyphs);
    }
}