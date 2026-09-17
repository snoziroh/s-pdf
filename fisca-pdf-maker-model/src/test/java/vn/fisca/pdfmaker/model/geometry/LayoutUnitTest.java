package vn.fisca.pdfmaker.model.geometry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.data.Offset.offset;

class LayoutUnitTest {

    @Test
    void onePointShouldEqualOneThousandLayoutUnits() {
        LayoutUnit value = LayoutUnit.fromPoints(1.0d);

        assertThat(value.rawValue()).isEqualTo(1_000L);
        assertThat(value.toPoints()).isEqualTo(1.0d);
    }

    @Test
    void oneInchShouldEqualSeventyTwoThousandLayoutUnits() {
        LayoutUnit value = LayoutUnit.fromInches(1.0d);

        assertThat(value.rawValue()).isEqualTo(72_000L);
        assertThat(value.toPoints()).isEqualTo(72.0d);
    }

    @Test
    void equivalentPhysicalUnitsShouldProduceSameLayoutValue() {
        LayoutUnit inch = LayoutUnit.fromInches(1.0d);
        LayoutUnit millimetres =
                LayoutUnit.fromMillimeters(25.4d);
        LayoutUnit centimetres =
                LayoutUnit.fromCentimeters(2.54d);
        LayoutUnit cssPixels =
                LayoutUnit.fromCssPixels(96.0d);
        LayoutUnit twips =
                LayoutUnit.fromTwips(1_440L);
        LayoutUnit emus =
                LayoutUnit.fromEmus(914_400L);

        assertThat(millimetres).isEqualTo(inch);
        assertThat(centimetres).isEqualTo(inch);
        assertThat(cssPixels).isEqualTo(inch);
        assertThat(twips).isEqualTo(inch);
        assertThat(emus).isEqualTo(inch);
    }

    @Test
    void oneCssPixelShouldEqualSevenHundredFiftyLayoutUnits() {
        LayoutUnit value =
                LayoutUnit.fromCssPixels(1.0d);

        assertThat(value.rawValue())
                .isEqualTo(750L);

        assertThat(value.toPoints())
                .isEqualTo(0.75d);
    }

    @Test
    void oneTwipShouldEqualFiftyLayoutUnits() {
        LayoutUnit value =
                LayoutUnit.fromTwips(1L);

        assertThat(value.rawValue())
                .isEqualTo(50L);

        assertThat(value.toPoints())
                .isEqualTo(0.05d);
    }

    @Test
    void twelveThousandSevenHundredEmusShouldEqualOnePoint() {
        LayoutUnit value =
                LayoutUnit.fromEmus(12_700L);

        assertThat(value.rawValue())
                .isEqualTo(1_000L);

        assertThat(value.toPoints())
                .isEqualTo(1.0d);
    }

    @Test
    void outputConversionsShouldRepresentOneInch() {
        LayoutUnit value =
                LayoutUnit.fromInches(1.0d);

        assertThat(value.toMillimeters())
                .isCloseTo(25.4d, offset(0.000_000_1d));

        assertThat(value.toCentimeters())
                .isCloseTo(2.54d, offset(0.000_000_1d));

        assertThat(value.toCssPixels())
                .isCloseTo(96.0d, offset(0.000_000_1d));

        assertThat(value.toTwips())
                .isCloseTo(1_440.0d, offset(0.000_000_1d));

        assertThat(value.toEmus())
                .isCloseTo(914_400.0d, offset(0.000_000_1d));
    }

    @Test
    void arithmeticShouldRemainInFixedPointUnits() {
        LayoutUnit first =
                LayoutUnit.fromPoints(10.0d);

        LayoutUnit second =
                LayoutUnit.fromPoints(2.5d);

        assertThat(first.plus(second))
                .isEqualTo(LayoutUnit.fromPoints(12.5d));

        assertThat(first.minus(second))
                .isEqualTo(LayoutUnit.fromPoints(7.5d));

        assertThat(second.multiply(2L))
                .isEqualTo(LayoutUnit.fromPoints(5.0d));

        assertThat(second.negate())
                .isEqualTo(LayoutUnit.fromPoints(-2.5d));
    }

    @Test
    void arithmeticOverflowShouldFailExplicitly() {
        LayoutUnit maximum =
                LayoutUnit.ofRaw(Long.MAX_VALUE);

        assertThatThrownBy(
                () -> maximum.plus(LayoutUnit.ofRaw(1L))
        ).isInstanceOf(ArithmeticException.class);
    }

    @Test
    void nonFiniteFloatingPointInputShouldBeRejected() {
        assertThatThrownBy(
                () -> LayoutUnit.fromPoints(Double.NaN)
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("points must be finite");

        assertThatThrownBy(
                () -> LayoutUnit.fromInches(
                        Double.POSITIVE_INFINITY
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("inches must be finite");
    }
}