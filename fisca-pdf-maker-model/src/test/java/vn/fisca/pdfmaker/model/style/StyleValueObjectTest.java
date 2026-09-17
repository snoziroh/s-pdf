package vn.fisca.pdfmaker.model.style;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.geometry.LayoutInsets;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class StyleValueObjectTest {

    @Test
    void shouldCreateOpaqueRgbColor() {
        Color color = Color.rgb(12, 34, 56);

        assertThat(color.red()).isEqualTo(12);
        assertThat(color.green()).isEqualTo(34);
        assertThat(color.blue()).isEqualTo(56);
        assertThat(color.alpha()).isEqualTo(255);
    }

    @Test
    void shouldRejectInvalidColorChannel() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new Color(256, 0, 0, 255))
                .withMessageContaining("red");
    }

    @Test
    void shouldSupportNumericFontWeight() {
        FontWeight weight = new FontWeight(550);

        assertThat(weight.value()).isEqualTo(550);
        assertThat(FontWeight.NORMAL.value()).isEqualTo(400);
        assertThat(FontWeight.BOLD.value()).isEqualTo(700);
    }

    @Test
    void shouldRejectFontWeightOutsideSupportedRange() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FontWeight(0));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FontWeight(1001));
    }

    @Test
    void shouldDefensivelyCopyFontCollections() {
        List<String> families = new ArrayList<>();
        families.add(" Arial ");

        Set<TextDecoration> decorations =
                EnumSet.of(TextDecoration.UNDERLINE);

        FontStyle style = new FontStyle(
                families,
                LayoutUnit.ofRaw(12_000L),
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                decorations,
                Color.BLACK
        );

        families.add("Should Not Appear");
        decorations.add(TextDecoration.LINE_THROUGH);

        assertThat(style.fontFamilies())
                .containsExactly("Arial");

        assertThat(style.decorations())
                .containsExactly(TextDecoration.UNDERLINE);
    }

    @Test
    void shouldRejectBlankFontFamily() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> new FontStyle(
                        List.of("   "),
                        LayoutUnit.ofRaw(12_000L),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        Color.BLACK
                ));
    }

    @Test
    void shouldRepresentMultipleLineSpacingWithoutFloatingPoint() {
        LineSpacing spacing = LineSpacing.multiple(1500);

        assertThat(spacing)
                .isEqualTo(new LineSpacing.Multiple(1500));
    }

    @Test
    void shouldRejectNonPositiveLineSpacingMultiplier() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> LineSpacing.multiple(0));

        assertThatIllegalArgumentException()
                .isThrownBy(() -> LineSpacing.multiple(-1));
    }

    @Test
    void shouldCreateTypedBoxStyle() {
        LayoutUnit zero = LayoutUnit.ZERO;

        LayoutInsets margin = new LayoutInsets(
                zero,
                zero,
                zero,
                zero
        );

        BorderStyle border = new BorderStyle(
                LayoutUnit.ofRaw(1_000L),
                BorderLineStyle.SOLID,
                Color.BLACK
        );

        BoxStyle style = new BoxStyle(
                margin,
                margin,
                BoxBorders.uniform(border),
                new BackgroundStyle(Color.WHITE)
        );

        assertThat(style.borders().top()).isEqualTo(border);
        assertThat(style.borders().right()).isEqualTo(border);
        assertThat(style.borders().bottom()).isEqualTo(border);
        assertThat(style.borders().left()).isEqualTo(border);
        assertThat(style.background().fillColor()).isEqualTo(Color.WHITE);
    }
}