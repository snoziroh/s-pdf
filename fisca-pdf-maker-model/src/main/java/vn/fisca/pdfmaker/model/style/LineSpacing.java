package vn.fisca.pdfmaker.model.style;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.Objects;

/**
 * Source-independent paragraph line-spacing model.
 *
 * <p>The variants are sufficient to represent the major line-spacing
 * semantics needed by OOXML paragraphs, CSS line-height and XSL-FO without
 * retaining source-specific property strings.</p>
 */
public sealed interface LineSpacing
        permits LineSpacing.Normal,
        LineSpacing.Exact,
        LineSpacing.AtLeast,
        LineSpacing.Multiple {

    /**
     * Uses the normal line height determined by font metrics.
     *
     * @return normal line spacing
     */
    static LineSpacing normal() {
        return new Normal();
    }

    /**
     * Uses an exact line height.
     *
     * @param height exact line height
     * @return exact line spacing
     */
    static LineSpacing exact(LayoutUnit height) {
        return new Exact(height);
    }

    /**
     * Uses at least the specified line height.
     *
     * @param minimumHeight minimum line height
     * @return at-least line spacing
     */
    static LineSpacing atLeast(LayoutUnit minimumHeight) {
        return new AtLeast(minimumHeight);
    }

    /**
     * Uses a multiplier represented in thousandths.
     *
     * <p>For example, {@code 1000} means single spacing and {@code 1500}
     * means 1.5 line spacing.</p>
     *
     * @param permille spacing multiplier in thousandths
     * @return multiplier-based line spacing
     */
    static LineSpacing multiple(int permille) {
        return new Multiple(permille);
    }

    /**
     * Normal font-metric-derived line spacing.
     */
    record Normal() implements LineSpacing {
    }

    /**
     * Exact line height.
     *
     * @param height exact line height
     */
    record Exact(LayoutUnit height) implements LineSpacing {

        public Exact {
            Objects.requireNonNull(height, "height must not be null");
        }
    }

    /**
     * Minimum line height.
     *
     * @param minimumHeight minimum line height
     */
    record AtLeast(LayoutUnit minimumHeight) implements LineSpacing {

        public AtLeast {
            Objects.requireNonNull(
                    minimumHeight,
                    "minimumHeight must not be null"
            );
        }
    }

    /**
     * Relative line spacing expressed in thousandths.
     *
     * @param permille multiplier where 1000 means 1.0
     */
    record Multiple(int permille) implements LineSpacing {

        public Multiple {
            if (permille <= 0) {
                throw new IllegalArgumentException(
                        "Line spacing multiplier must be greater than zero: "
                                + permille
                );
            }
        }
    }
}