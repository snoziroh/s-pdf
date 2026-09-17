package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.List;

/**
 * Breaks processed inline content into cluster-safe visual lines.
 */
public interface LineBreaker {

    /**
     * Breaks inline content using separate first and following widths.
     *
     * @param inlineContent processed inline content
     * @param firstLineWidth available first-line width
     * @param followingLineWidth available subsequent-line width
     * @return ordered non-empty visual lines
     * @throws LayoutException when no valid break is possible
     */
    List<ShapedLine> breakLines(
            InlineLayoutResult inlineContent,
            LayoutUnit firstLineWidth,
            LayoutUnit followingLineWidth
    ) throws LayoutException;
}