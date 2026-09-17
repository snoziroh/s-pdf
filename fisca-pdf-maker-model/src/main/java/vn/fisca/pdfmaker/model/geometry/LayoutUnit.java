package vn.fisca.pdfmaker.model.geometry;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * Immutable fixed-point measurement used by the Fisca PDF Maker layout model.
 *
 * <p>One {@code LayoutUnit} raw unit represents exactly {@code 1/1000} of
 * one typographic point.</p>
 *
 * <p>The internal representation uses a {@code long}. No floating-point value
 * is stored, which keeps layout calculations deterministic.</p>
 */
public final class LayoutUnit implements Comparable<LayoutUnit> {

    /**
     * Number of layout units in one typographic point.
     */
    public static final long UNITS_PER_POINT = 1_000L;

    /**
     * Number of layout units in one inch.
     */
    public static final long UNITS_PER_INCH = 72_000L;

    /**
     * Number of EMUs in one inch.
     */
    public static final long EMUS_PER_INCH = 914_400L;

    /**
     * Number of CSS pixels in one inch.
     */
    public static final long CSS_PIXELS_PER_INCH = 96L;

    /**
     * Number of twips in one point.
     */
    public static final long TWIPS_PER_POINT = 20L;

    /**
     * Number of layout units in one twip.
     */
    public static final long UNITS_PER_TWIP =
            UNITS_PER_POINT / TWIPS_PER_POINT;

    /**
     * Zero measurement.
     */
    public static final LayoutUnit ZERO = new LayoutUnit(0L);

    private static final BigDecimal MILLIMETERS_PER_INCH =
            new BigDecimal("25.4");

    private static final BigDecimal CENTIMETERS_PER_INCH =
            new BigDecimal("2.54");

    private final long value;

    private LayoutUnit(long value) {
        this.value = value;
    }

    /**
     * Creates a measurement directly from raw layout units.
     *
     * @param value raw layout units
     * @return measurement
     */
    public static LayoutUnit ofRaw(long value) {
        return value == 0L ? ZERO : new LayoutUnit(value);
    }

    /**
     * Creates a measurement from typographic points.
     *
     * @param points points
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromPoints(double points) {
        return fromPoints(finiteDecimal(points, "points"));
    }

    /**
     * Creates a measurement from typographic points.
     *
     * @param points points
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromPoints(BigDecimal points) {
        Objects.requireNonNull(points, "points must not be null");

        return quantize(
                points.multiply(BigDecimal.valueOf(UNITS_PER_POINT))
        );
    }

    /**
     * Creates a measurement from inches.
     *
     * @param inches inches
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromInches(double inches) {
        return fromInches(finiteDecimal(inches, "inches"));
    }

    /**
     * Creates a measurement from inches.
     *
     * @param inches inches
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromInches(BigDecimal inches) {
        Objects.requireNonNull(inches, "inches must not be null");

        return quantize(
                inches.multiply(BigDecimal.valueOf(UNITS_PER_INCH))
        );
    }

    /**
     * Creates a measurement from millimetres.
     *
     * @param millimetres millimetres
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromMillimeters(double millimetres) {
        return fromMillimeters(
                finiteDecimal(millimetres, "millimetres")
        );
    }

    /**
     * Creates a measurement from millimetres.
     *
     * @param millimetres millimetres
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromMillimeters(BigDecimal millimetres) {
        Objects.requireNonNull(
                millimetres,
                "millimetres must not be null"
        );

        BigDecimal rawUnits = millimetres
                .multiply(BigDecimal.valueOf(UNITS_PER_INCH))
                .divide(
                        MILLIMETERS_PER_INCH,
                        0,
                        RoundingMode.HALF_UP
                );

        return ofRaw(rawUnits.longValueExact());
    }

    /**
     * Creates a measurement from centimetres.
     *
     * @param centimetres centimetres
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromCentimeters(double centimetres) {
        return fromCentimeters(
                finiteDecimal(centimetres, "centimetres")
        );
    }

    /**
     * Creates a measurement from centimetres.
     *
     * @param centimetres centimetres
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromCentimeters(BigDecimal centimetres) {
        Objects.requireNonNull(
                centimetres,
                "centimetres must not be null"
        );

        BigDecimal rawUnits = centimetres
                .multiply(BigDecimal.valueOf(UNITS_PER_INCH))
                .divide(
                        CENTIMETERS_PER_INCH,
                        0,
                        RoundingMode.HALF_UP
                );

        return ofRaw(rawUnits.longValueExact());
    }

    /**
     * Creates a measurement from CSS reference pixels using 96 CSS pixels
     * per inch.
     *
     * @param pixels CSS pixels
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromCssPixels(double pixels) {
        BigDecimal decimalPixels =
                finiteDecimal(pixels, "pixels");

        BigDecimal rawUnits = decimalPixels
                .multiply(BigDecimal.valueOf(UNITS_PER_INCH))
                .divide(
                        BigDecimal.valueOf(CSS_PIXELS_PER_INCH),
                        0,
                        RoundingMode.HALF_UP
                );

        return ofRaw(rawUnits.longValueExact());
    }

    /**
     * Creates a measurement from OOXML/Word twips.
     *
     * @param twips twips
     * @return measurement
     * @throws ArithmeticException when the result exceeds {@code long}
     */
    public static LayoutUnit fromTwips(long twips) {
        return ofRaw(
                Math.multiplyExact(twips, UNITS_PER_TWIP)
        );
    }

    /**
     * Creates a measurement from English Metric Units (EMU).
     *
     * @param emus EMUs
     * @return measurement rounded to the nearest layout unit
     */
    public static LayoutUnit fromEmus(long emus) {
        BigDecimal rawUnits = BigDecimal.valueOf(emus)
                .multiply(BigDecimal.valueOf(UNITS_PER_INCH))
                .divide(
                        BigDecimal.valueOf(EMUS_PER_INCH),
                        0,
                        RoundingMode.HALF_UP
                );

        return ofRaw(rawUnits.longValueExact());
    }

    /**
     * Returns the raw number of layout units.
     *
     * @return raw layout units
     */
    public long rawValue() {
        return value;
    }

    /**
     * Converts this measurement to typographic points.
     *
     * @return points
     */
    public double toPoints() {
        return (double) value / UNITS_PER_POINT;
    }

    /**
     * Converts this measurement to inches.
     *
     * @return inches
     */
    public double toInches() {
        return (double) value / UNITS_PER_INCH;
    }

    /**
     * Converts this measurement to millimetres.
     *
     * @return millimetres
     */
    public double toMillimeters() {
        return toInches() * 25.4d;
    }

    /**
     * Converts this measurement to centimetres.
     *
     * @return centimetres
     */
    public double toCentimeters() {
        return toInches() * 2.54d;
    }

    /**
     * Converts this measurement to CSS reference pixels.
     *
     * @return CSS pixels
     */
    public double toCssPixels() {
        return toInches() * CSS_PIXELS_PER_INCH;
    }

    /**
     * Converts this measurement to twips.
     *
     * @return twips
     */
    public double toTwips() {
        return (double) value / UNITS_PER_TWIP;
    }

    /**
     * Converts this measurement to EMUs.
     *
     * @return EMUs
     */
    public double toEmus() {
        return toInches() * EMUS_PER_INCH;
    }

    /**
     * Adds another measurement.
     *
     * @param other measurement to add
     * @return sum
     * @throws ArithmeticException when the result overflows
     */
    public LayoutUnit plus(LayoutUnit other) {
        Objects.requireNonNull(other, "other must not be null");

        return ofRaw(
                Math.addExact(value, other.value)
        );
    }

    /**
     * Subtracts another measurement.
     *
     * @param other measurement to subtract
     * @return difference
     * @throws ArithmeticException when the result overflows
     */
    public LayoutUnit minus(LayoutUnit other) {
        Objects.requireNonNull(other, "other must not be null");

        return ofRaw(
                Math.subtractExact(value, other.value)
        );
    }

    /**
     * Multiplies this measurement by an integer factor.
     *
     * @param factor multiplier
     * @return multiplied measurement
     * @throws ArithmeticException when the result overflows
     */
    public LayoutUnit multiply(long factor) {
        return ofRaw(
                Math.multiplyExact(value, factor)
        );
    }

    /**
     * Returns the negated measurement.
     *
     * @return negated measurement
     * @throws ArithmeticException if this value is {@link Long#MIN_VALUE}
     */
    public LayoutUnit negate() {
        return ofRaw(Math.negateExact(value));
    }

    /**
     * Determines whether the value is zero.
     *
     * @return {@code true} when this measurement is zero
     */
    public boolean isZero() {
        return value == 0L;
    }

    /**
     * Determines whether this value is negative.
     *
     * @return {@code true} when negative
     */
    public boolean isNegative() {
        return value < 0L;
    }

    /**
     * Determines whether this value is positive.
     *
     * @return {@code true} when positive
     */
    public boolean isPositive() {
        return value > 0L;
    }

    @Override
    public int compareTo(LayoutUnit other) {
        Objects.requireNonNull(other, "other must not be null");

        return Long.compare(value, other.value);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }

        if (!(other instanceof LayoutUnit that)) {
            return false;
        }

        return value == that.value;
    }

    @Override
    public int hashCode() {
        return Long.hashCode(value);
    }

    @Override
    public String toString() {
        return value + "lu";
    }

    private static LayoutUnit quantize(BigDecimal rawUnits) {
        BigDecimal rounded = rawUnits.setScale(
                0,
                RoundingMode.HALF_UP
        );

        return ofRaw(rounded.longValueExact());
    }

    private static BigDecimal finiteDecimal(
            double value,
            String parameterName
    ) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(
                    parameterName + " must be finite"
            );
        }

        return BigDecimal.valueOf(value);
    }
}