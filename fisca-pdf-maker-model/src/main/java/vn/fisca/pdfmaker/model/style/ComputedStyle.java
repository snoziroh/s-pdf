package vn.fisca.pdfmaker.model.style;

import java.util.Objects;

/**
 * Source-independent resolved style consumed by later text and layout
 * processing stages.
 *
 * <p>This type intentionally contains no CSS declarations, OOXML style
 * identifiers, XSL-FO property names or third-party library objects.
 * Importers and style resolvers are responsible for converting those
 * source-specific representations into this model.</p>
 *
 * <p>Not every component is semantically relevant to every document node.
 * Keeping a complete typed style snapshot avoids loosely typed property maps
 * and gives later layout stages a stable contract.</p>
 *
 * @param fontStyle computed font properties
 * @param paragraphStyle computed paragraph properties
 * @param boxStyle computed box properties
 * @param tableStyle computed table-specific properties
 * @param cellStyle computed table-cell-specific properties
 */
public record ComputedStyle(
        FontStyle fontStyle,
        ParagraphStyle paragraphStyle,
        BoxStyle boxStyle,
        TableStyle tableStyle,
        CellStyle cellStyle
) {

    public ComputedStyle {
        Objects.requireNonNull(fontStyle, "fontStyle must not be null");
        Objects.requireNonNull(
                paragraphStyle,
                "paragraphStyle must not be null"
        );
        Objects.requireNonNull(boxStyle, "boxStyle must not be null");
        Objects.requireNonNull(tableStyle, "tableStyle must not be null");
        Objects.requireNonNull(cellStyle, "cellStyle must not be null");
    }
}