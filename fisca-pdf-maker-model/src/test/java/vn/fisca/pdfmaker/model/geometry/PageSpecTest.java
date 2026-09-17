package vn.fisca.pdfmaker.model.geometry;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PageSpecTest {

    @Test
    void a4ShouldUseExpectedQuantizedDimensions() {
        assertThat(PageSize.A4.width().rawValue())
                .isEqualTo(595_276L);

        assertThat(PageSize.A4.height().rawValue())
                .isEqualTo(841_890L);
    }

    @Test
    void letterShouldHaveExactPointDimensions() {
        assertThat(PageSize.LETTER.width())
                .isEqualTo(LayoutUnit.fromPoints(612.0d));

        assertThat(PageSize.LETTER.height())
                .isEqualTo(LayoutUnit.fromPoints(792.0d));
    }

    @Test
    void landscapeOrientationShouldSwapPortraitDimensions() {
        PageSize landscape =
                PageSize.A4.oriented(
                        PageOrientation.LANDSCAPE
                );

        assertThat(landscape.width())
                .isEqualTo(PageSize.A4.height());

        assertThat(landscape.height())
                .isEqualTo(PageSize.A4.width());
    }

    @Test
    void portraitOrientationShouldNormalizeLandscapeCustomSize() {
        PageSize source =
                new PageSize(
                        LayoutUnit.fromPoints(800.0d),
                        LayoutUnit.fromPoints(600.0d)
                );

        PageSize portrait =
                source.oriented(PageOrientation.PORTRAIT);

        assertThat(portrait.width())
                .isEqualTo(LayoutUnit.fromPoints(600.0d));

        assertThat(portrait.height())
                .isEqualTo(LayoutUnit.fromPoints(800.0d));
    }

    @Test
    void pageSpecShouldCalculateContentBounds() {
        LayoutUnit margin =
                LayoutUnit.fromInches(1.0d);

        PageSpec page =
                new PageSpec(
                        PageSize.LETTER,
                        PageOrientation.PORTRAIT,
                        LayoutInsets.all(margin)
                );

        LayoutRectangle content =
                page.contentBounds();

        assertThat(content.x())
                .isEqualTo(LayoutUnit.fromPoints(72.0d));

        assertThat(content.y())
                .isEqualTo(LayoutUnit.fromPoints(72.0d));

        assertThat(content.width())
                .isEqualTo(LayoutUnit.fromPoints(468.0d));

        assertThat(content.height())
                .isEqualTo(LayoutUnit.fromPoints(648.0d));
    }

    @Test
    void pageSpecShouldApplyMarginsAfterOrientation() {
        PageSpec page =
                new PageSpec(
                        PageSize.LETTER,
                        PageOrientation.LANDSCAPE,
                        LayoutInsets.all(
                                LayoutUnit.fromPoints(36.0d)
                        )
                );

        assertThat(page.orientedPageSize().width())
                .isEqualTo(LayoutUnit.fromPoints(792.0d));

        assertThat(page.orientedPageSize().height())
                .isEqualTo(LayoutUnit.fromPoints(612.0d));

        assertThat(page.contentSize().width())
                .isEqualTo(LayoutUnit.fromPoints(720.0d));

        assertThat(page.contentSize().height())
                .isEqualTo(LayoutUnit.fromPoints(540.0d));
    }

    @Test
    void pageSpecShouldRejectMarginsThatConsumePageWidth() {
        LayoutInsets invalidMargins =
                new LayoutInsets(
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(306.0d),
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(306.0d)
                );

        assertThatThrownBy(
                () -> new PageSpec(
                        PageSize.LETTER,
                        PageOrientation.PORTRAIT,
                        invalidMargins
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "horizontal margins must leave positive page content width"
                );
    }

    @Test
    void pageSizeShouldRejectZeroDimensions() {
        assertThatThrownBy(
                () -> new PageSize(
                        LayoutUnit.ZERO,
                        LayoutUnit.fromPoints(100.0d)
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("width must be greater than zero");
    }
}