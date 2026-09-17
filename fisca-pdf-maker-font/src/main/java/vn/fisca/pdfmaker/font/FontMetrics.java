package vn.fisca.pdfmaker.font;

/**
 * Intrinsic metrics of a font face expressed in the font's own design-unit
 * coordinate system.
 *
 * <p>These values are intentionally not {@code LayoutUnit} values because
 * they are scalable font-program metrics. The text engine will scale them
 * using the selected font size.</p>
 *
 * @param unitsPerEm number of design units per em square
 * @param ascender typographic ascender
 * @param descender typographic descender, normally zero or negative
 * @param lineGap recommended additional line gap
 */
public record FontMetrics(
        int unitsPerEm,
        int ascender,
        int descender,
        int lineGap
) {

    public FontMetrics {
        if (unitsPerEm <= 0) {
            throw new IllegalArgumentException(
                    "unitsPerEm must be greater than zero"
            );
        }
    }
}