package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable physical page dimensions.
 *
 * <p>Standard constants are stored in portrait orientation. Custom page
 * sizes are also supported.</p>
 *
 * @param width physical page width
 * @param height physical page height
 */
public record PageSize(
        LayoutUnit width,
        LayoutUnit height
) {

    /**
     * ISO A3 page size: 297 mm x 420 mm.
     */
    public static final PageSize A3 =
            fromMillimeters(297.0d, 420.0d);

    /**
     * ISO A4 page size: 210 mm x 297 mm.
     */
    public static final PageSize A4 =
            fromMillimeters(210.0d, 297.0d);

    /**
     * ISO A5 page size: 148 mm x 210 mm.
     */
    public static final PageSize A5 =
            fromMillimeters(148.0d, 210.0d);

    /**
     * North American Letter page size: 8.5 in x 11 in.
     */
    public static final PageSize LETTER =
            fromInches(8.5d, 11.0d);

    /**
     * North American Legal page size: 8.5 in x 14 in.
     */
    public static final PageSize LEGAL =
            fromInches(8.5d, 14.0d);

    /**
     * Creates a page size.
     */
    public PageSize {
        Objects.requireNonNull(width, "width must not be null");
        Objects.requireNonNull(height, "height must not be null");

        if (!width.isPositive()) {
            throw new IllegalArgumentException(
                    "width must be greater than zero"
            );
        }

        if (!height.isPositive()) {
            throw new IllegalArgumentException(
                    "height must be greater than zero"
            );
        }
    }

    /**
     * Creates a page size from millimetres.
     *
     * @param width width in millimetres
     * @param height height in millimetres
     * @return page size
     */
    public static PageSize fromMillimeters(
            double width,
            double height
    ) {
        return new PageSize(
                LayoutUnit.fromMillimeters(width),
                LayoutUnit.fromMillimeters(height)
        );
    }

    /**
     * Creates a page size from inches.
     *
     * @param width width in inches
     * @param height height in inches
     * @return page size
     */
    public static PageSize fromInches(
            double width,
            double height
    ) {
        return new PageSize(
                LayoutUnit.fromInches(width),
                LayoutUnit.fromInches(height)
        );
    }

    /**
     * Returns this physical size arranged according to the requested
     * orientation.
     *
     * @param orientation desired orientation
     * @return oriented size
     */
    public PageSize oriented(PageOrientation orientation) {
        Objects.requireNonNull(
                orientation,
                "orientation must not be null"
        );

        int comparison = width.compareTo(height);

        if (comparison == 0) {
            return this;
        }

        boolean currentlyLandscape = comparison > 0;

        if (orientation == PageOrientation.LANDSCAPE
                && !currentlyLandscape) {
            return new PageSize(height, width);
        }

        if (orientation == PageOrientation.PORTRAIT
                && currentlyLandscape) {
            return new PageSize(height, width);
        }

        return this;
    }

    /**
     * Returns the page dimensions as a layout size.
     *
     * @return layout size
     */
    public LayoutSize asLayoutSize() {
        return new LayoutSize(width, height);
    }
}