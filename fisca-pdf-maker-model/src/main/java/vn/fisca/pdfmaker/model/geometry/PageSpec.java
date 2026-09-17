package vn.fisca.pdfmaker.model.geometry;

import java.util.Objects;

/**
 * Immutable page specification containing page size, orientation and margins.
 *
 * @param pageSize physical page size
 * @param orientation page orientation
 * @param margins page margins
 */
public record PageSpec(
        PageSize pageSize,
        PageOrientation orientation,
        LayoutInsets margins
) {

    /**
     * Creates a page specification.
     */
    public PageSpec {
        Objects.requireNonNull(
                pageSize,
                "pageSize must not be null"
        );

        Objects.requireNonNull(
                orientation,
                "orientation must not be null"
        );

        Objects.requireNonNull(
                margins,
                "margins must not be null"
        );

        PageSize oriented = pageSize.oriented(orientation);

        LayoutUnit horizontalMargins = margins.horizontal();
        LayoutUnit verticalMargins = margins.vertical();

        if (horizontalMargins.compareTo(oriented.width()) >= 0) {
            throw new IllegalArgumentException(
                    "horizontal margins must leave positive page content width"
            );
        }

        if (verticalMargins.compareTo(oriented.height()) >= 0) {
            throw new IllegalArgumentException(
                    "vertical margins must leave positive page content height"
            );
        }
    }

    /**
     * Creates a page specification.
     *
     * @param pageSize physical page size
     * @param orientation orientation
     * @param margins margins
     * @return page specification
     */
    public static PageSpec of(
            PageSize pageSize,
            PageOrientation orientation,
            LayoutInsets margins
    ) {
        return new PageSpec(
                pageSize,
                orientation,
                margins
        );
    }

    /**
     * Creates an A4 portrait page with zero margins.
     *
     * @return A4 page specification
     */
    public static PageSpec a4() {
        return new PageSpec(
                PageSize.A4,
                PageOrientation.PORTRAIT,
                LayoutInsets.ZERO
        );
    }

    /**
     * Returns the physical page dimensions after applying orientation.
     *
     * @return oriented page size
     */
    public PageSize orientedPageSize() {
        return pageSize.oriented(orientation);
    }

    /**
     * Returns the usable content rectangle inside page margins.
     *
     * <p>The returned rectangle uses the logical top-left coordinate system.</p>
     *
     * @return content rectangle
     */
    public LayoutRectangle contentBounds() {
        PageSize oriented = orientedPageSize();

        LayoutUnit width = oriented.width()
                .minus(margins.horizontal());

        LayoutUnit height = oriented.height()
                .minus(margins.vertical());

        return new LayoutRectangle(
                margins.left(),
                margins.top(),
                width,
                height
        );
    }

    /**
     * Returns the usable content size inside page margins.
     *
     * @return content size
     */
    public LayoutSize contentSize() {
        return contentBounds().size();
    }
}