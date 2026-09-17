package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutInsets;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Computed rectangular box properties.
 *
 * <p>This model is suitable for generic block boxes, table cells and other
 * layout containers without depending on CSS or OOXML box representations.</p>
 *
 * @param margin outer spacing
 * @param padding inner spacing
 * @param borders four border edges
 * @param background background fill
 */
public record BoxStyle(
        LayoutInsets margin,
        LayoutInsets padding,
        BoxBorders borders,
        BackgroundStyle background
) {

    public BoxStyle {
        Objects.requireNonNull(margin, "margin must not be null");
        Objects.requireNonNull(padding, "padding must not be null");
        Objects.requireNonNull(borders, "borders must not be null");
        Objects.requireNonNull(background, "background must not be null");
    }

    /**
     * Creates a box with zero margin, zero padding, no border and a
     * transparent background.
     *
     * @return empty box style
     */
    public static BoxStyle empty() {
        LayoutUnit zero = LayoutUnit.ZERO;
        LayoutInsets zeroInsets = new LayoutInsets(
                zero,
                zero,
                zero,
                zero
        );

        return new BoxStyle(
                zeroInsets,
                zeroInsets,
                BoxBorders.none(),
                BackgroundStyle.none()
        );
    }
}