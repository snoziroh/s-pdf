package vn.fisca.pdfmaker.model.geometry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GeometryTest {

    @Test
    void pointShouldSupportNegativeCoordinates() {
        LayoutPoint point =
                new LayoutPoint(
                        LayoutUnit.fromPoints(-10.0d),
                        LayoutUnit.fromPoints(20.0d)
                );

        assertThat(point.x())
                .isEqualTo(LayoutUnit.fromPoints(-10.0d));

        assertThat(point.y())
                .isEqualTo(LayoutUnit.fromPoints(20.0d));
    }

    @Test
    void pointShouldTranslateWithoutMutation() {
        LayoutPoint original =
                new LayoutPoint(
                        LayoutUnit.fromPoints(10.0d),
                        LayoutUnit.fromPoints(20.0d)
                );

        LayoutPoint translated =
                original.translate(
                        LayoutUnit.fromPoints(5.0d),
                        LayoutUnit.fromPoints(7.0d)
                );

        assertThat(original)
                .isEqualTo(
                        new LayoutPoint(
                                LayoutUnit.fromPoints(10.0d),
                                LayoutUnit.fromPoints(20.0d)
                        )
                );

        assertThat(translated)
                .isEqualTo(
                        new LayoutPoint(
                                LayoutUnit.fromPoints(15.0d),
                                LayoutUnit.fromPoints(27.0d)
                        )
                );
    }

    @Test
    void sizeShouldRejectNegativeDimensions() {
        assertThatThrownBy(
                () -> new LayoutSize(
                        LayoutUnit.fromPoints(-1.0d),
                        LayoutUnit.fromPoints(10.0d)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("width must not be negative");

        assertThatThrownBy(
                () -> new LayoutSize(
                        LayoutUnit.fromPoints(10.0d),
                        LayoutUnit.fromPoints(-1.0d)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("height must not be negative");
    }

    @Test
    void rectangleShouldCalculateEdges() {
        LayoutRectangle rectangle =
                new LayoutRectangle(
                        LayoutUnit.fromPoints(10.0d),
                        LayoutUnit.fromPoints(20.0d),
                        LayoutUnit.fromPoints(100.0d),
                        LayoutUnit.fromPoints(50.0d)
                );

        assertThat(rectangle.right())
                .isEqualTo(LayoutUnit.fromPoints(110.0d));

        assertThat(rectangle.bottom())
                .isEqualTo(LayoutUnit.fromPoints(70.0d));
    }

    @Test
    void rectangleShouldRejectNegativeDimensions() {
        assertThatThrownBy(
                () -> new LayoutRectangle(
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(-1.0d),
                        LayoutUnit.fromPoints(10.0d)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("width must not be negative");
    }

    @Test
    void insetsShouldCalculateHorizontalAndVerticalTotals() {
        LayoutInsets insets =
                new LayoutInsets(
                        LayoutUnit.fromPoints(10.0d),
                        LayoutUnit.fromPoints(20.0d),
                        LayoutUnit.fromPoints(30.0d),
                        LayoutUnit.fromPoints(40.0d)
                );

        assertThat(insets.horizontal())
                .isEqualTo(LayoutUnit.fromPoints(60.0d));

        assertThat(insets.vertical())
                .isEqualTo(LayoutUnit.fromPoints(40.0d));
    }

    @Test
    void insetsShouldRejectNegativeValues() {
        assertThatThrownBy(
                () -> new LayoutInsets(
                        LayoutUnit.fromPoints(-1.0d),
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO,
                        LayoutUnit.ZERO
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("top must not be negative");
    }
}