package vn.fisca.pdfmaker.font;

import java.util.BitSet;
import java.util.Collection;
import java.util.Objects;

/**
 * Immutable Unicode coverage of one font face.
 *
 * <p>Coverage describes code points having mappings in the font's Unicode
 * cmap. Formatting controls, variation selectors and join controls do not
 * independently require a visible glyph.</p>
 */
public final class FontCoverage {

    private final BitSet supportedCodePoints;
    private final boolean unrestricted;

    private FontCoverage(
            BitSet supportedCodePoints,
            boolean unrestricted
    ) {
        this.supportedCodePoints =
                (BitSet) supportedCodePoints.clone();

        this.unrestricted = unrestricted;
    }

    /**
     * Creates coverage from explicitly supported Unicode code points.
     *
     * @param codePoints supported Unicode scalar values
     * @return immutable font coverage
     */
    public static FontCoverage of(
            Collection<Integer> codePoints
    ) {
        Objects.requireNonNull(
                codePoints,
                "codePoints must not be null"
        );

        BitSet values =
                new BitSet(
                        Character.MAX_CODE_POINT + 1
                );

        for (Integer codePoint : codePoints) {
            Objects.requireNonNull(
                    codePoint,
                    "codePoints must not contain null"
            );

            validateCodePoint(codePoint);
            values.set(codePoint);
        }

        return new FontCoverage(
                values,
                false
        );
    }

    /**
     * Creates coverage from a prepared bit set.
     *
     * <p>The supplied bit set is defensively copied.</p>
     *
     * @param codePoints bit indices corresponding to Unicode code points
     * @return immutable font coverage
     */
    public static FontCoverage fromBitSet(
            BitSet codePoints
    ) {
        Objects.requireNonNull(
                codePoints,
                "codePoints must not be null"
        );

        if (codePoints.length()
                > Character.MAX_CODE_POINT + 1) {
            throw new IllegalArgumentException(
                    "Coverage contains values outside Unicode range"
            );
        }

        return new FontCoverage(
                codePoints,
                false
        );
    }

    /**
     * Creates unrestricted synthetic coverage.
     *
     * <p>This factory exists for test doubles and externally supplied font
     * implementations whose coverage is already guaranteed. Production
     * font loaders should provide cmap-derived coverage instead.</p>
     *
     * @return unrestricted coverage
     */
    public static FontCoverage unrestricted() {
        return new FontCoverage(
                new BitSet(),
                true
        );
    }

    /**
     * Determines whether a code point can be processed by this font.
     *
     * @param codePoint Unicode code point
     * @return {@code true} when supported
     */
    public boolean supports(
            int codePoint
    ) {
        validateCodePoint(codePoint);

        return unrestricted
                || doesNotRequireVisibleGlyph(codePoint)
                || supportedCodePoints.get(codePoint);
    }

    /**
     * Determines whether every required code point in text is supported.
     *
     * @param text Unicode text
     * @return {@code true} when the complete text is supported
     */
    public boolean supportsAll(
            String text
    ) {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        return text.codePoints()
                .allMatch(this::supports);
    }

    /**
     * Returns whether this is synthetic unrestricted coverage.
     *
     * @return {@code true} for unrestricted coverage
     */
    public boolean isUnrestricted() {
        return unrestricted;
    }

    /**
     * Returns the number of explicit cmap code points.
     *
     * @return explicit code-point count
     */
    public int explicitCodePointCount() {
        return supportedCodePoints.cardinality();
    }

    private static void validateCodePoint(
            int codePoint
    ) {
        if (!Character.isValidCodePoint(codePoint)
                || codePoint >= Character.MIN_SURROGATE
                && codePoint <= Character.MAX_SURROGATE) {
            throw new IllegalArgumentException(
                    "Invalid Unicode scalar value: "
                            + codePoint
            );
        }
    }

    private static boolean doesNotRequireVisibleGlyph(
            int codePoint
    ) {
        int type =
                Character.getType(codePoint);

        return type == Character.CONTROL
                || type == Character.FORMAT
                || isVariationSelector(codePoint);
    }

    private static boolean isVariationSelector(
            int codePoint
    ) {
        return codePoint >= 0xFE00
                && codePoint <= 0xFE0F
                || codePoint >= 0xE0100
                && codePoint <= 0xE01EF;
    }
}