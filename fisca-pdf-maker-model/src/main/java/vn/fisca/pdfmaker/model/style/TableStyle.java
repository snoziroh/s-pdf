package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Computed table-specific layout properties.
 *
 * <p>Generic margin, padding, border and background properties are kept in
 * {@link BoxStyle}. This type contains only table-specific behaviour.</p>
 *
 * @param layoutMode table column sizing strategy
 * @param borderCollapse border collapsing strategy
 * @param horizontalBorderSpacing horizontal spacing between separated cells
 * @param verticalBorderSpacing vertical spacing between separated cells
 */
public record TableStyle(
        TableLayoutMode layoutMode,
        BorderCollapse borderCollapse,
        LayoutUnit horizontalBorderSpacing,
        LayoutUnit verticalBorderSpacing
) {

    public TableStyle {
        Objects.requireNonNull(layoutMode, "layoutMode must not be null");
        Objects.requireNonNull(
                borderCollapse,
                "borderCollapse must not be null"
        );
        Objects.requireNonNull(
                horizontalBorderSpacing,
                "horizontalBorderSpacing must not be null"
        );
        Objects.requireNonNull(
                verticalBorderSpacing,
                "verticalBorderSpacing must not be null"
        );
    }
}