package vn.fisca.pdfmaker.model.style;

import java.util.Objects;

/**
 * Computed table-cell-specific properties.
 *
 * <p>Cell margin, padding, border and background are represented by the
 * common {@link BoxStyle} component of {@link ComputedStyle} rather than
 * duplicated here.</p>
 *
 * @param verticalAlignment vertical alignment of cell content
 * @param wrapText whether text may wrap inside the cell
 */
public record CellStyle(
        VerticalAlignment verticalAlignment,
        boolean wrapText
) {

    public CellStyle {
        Objects.requireNonNull(
                verticalAlignment,
                "verticalAlignment must not be null"
        );
    }
}