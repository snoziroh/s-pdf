package vn.fisca.pdf.extract;

import java.util.List;

/**
 * Everything extracted from one page, in display space (see {@link TextGlyph}).
 *
 * @param pageIndex       zero-based page number
 * @param width           displayed width in points (crop box, after rotation)
 * @param height          displayed height in points
 * @param displayMatrix   maps default user space to display space
 * @param glyphs          shown glyphs in drawing order
 * @param images          image drawings in drawing order
 * @param unmappedGlyphs  glyphs whose Unicode text could not be determined
 * @param recoveredErrors syntax errors and unreadable streams that were skipped
 */
public record PageContent(int pageIndex, double width, double height, Matrix displayMatrix, List<TextGlyph> glyphs,
                          List<ImagePlacement> images, int unmappedGlyphs, int recoveredErrors) {
}
