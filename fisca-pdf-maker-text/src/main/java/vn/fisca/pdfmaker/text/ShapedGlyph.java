package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * One glyph produced by text shaping.
 *
 * <p>Cluster indices use Java UTF-16 string offsets into the source text.
 * Multiple glyphs may reference the same source cluster and one glyph may
 * represent multiple UTF-16 code units.</p>
 *
 * @param glyphId glyph identifier in the resolved font
 * @param advanceX horizontal pen advance
 * @param advanceY vertical pen advance
 * @param offsetX horizontal glyph offset from the current pen position
 * @param offsetY vertical glyph offset from the current pen position
 * @param clusterStart inclusive UTF-16 source offset
 * @param clusterEnd exclusive UTF-16 source offset
 */
public record ShapedGlyph(
        int glyphId,
        LayoutUnit advanceX,
        LayoutUnit advanceY,
        LayoutUnit offsetX,
        LayoutUnit offsetY,
        int clusterStart,
        int clusterEnd
) {

    public ShapedGlyph {
        if (glyphId < 0) {
            throw new IllegalArgumentException(
                    "glyphId must not be negative: "
                            + glyphId
            );
        }

        Objects.requireNonNull(
                advanceX,
                "advanceX must not be null"
        );

        Objects.requireNonNull(
                advanceY,
                "advanceY must not be null"
        );

        Objects.requireNonNull(
                offsetX,
                "offsetX must not be null"
        );

        Objects.requireNonNull(
                offsetY,
                "offsetY must not be null"
        );

        if (clusterStart < 0) {
            throw new IllegalArgumentException(
                    "clusterStart must not be negative"
            );
        }

        if (clusterEnd < clusterStart) {
            throw new IllegalArgumentException(
                    "clusterEnd must be greater than or equal to clusterStart"
            );
        }
    }
}