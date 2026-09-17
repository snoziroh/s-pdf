package vn.fisca.pdfmaker.text;

/**
 * Converts Unicode text into positioned font glyphs.
 *
 * <p>A production implementation will eventually be responsible for
 * shaping behaviour such as ligatures, combining marks, script-specific
 * substitutions and contextual positioning.</p>
 */
public interface TextShaper {

    /**
     * Shapes one directional text run.
     *
     * @param request shaping request
     * @return shaped glyph run
     * @throws TextShapingException when shaping fails
     */
    GlyphRun shape(
            ShapingRequest request
    ) throws TextShapingException;
}