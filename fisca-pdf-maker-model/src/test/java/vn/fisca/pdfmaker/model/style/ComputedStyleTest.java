package vn.fisca.pdfmaker.model.style;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class ComputedStyleTest {

    @Test
    void shouldComposeCompleteComputedStyle() {
        FontStyle fontStyle = new FontStyle(
                List.of("Arial", "Noto Sans"),
                LayoutUnit.ofRaw(12_000L),
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                Set.of(TextDecoration.UNDERLINE),
                Color.BLACK
        );

        ParagraphStyle paragraphStyle = new ParagraphStyle(
                TextAlignment.JUSTIFY,
                LayoutUnit.ofRaw(6_000L),
                LayoutUnit.ofRaw(8_000L),
                LayoutUnit.ofRaw(10_000L),
                LayoutUnit.ofRaw(10_000L),
                LayoutUnit.ofRaw(5_000L),
                LineSpacing.multiple(1500),
                true,
                true
        );

        BoxStyle boxStyle = BoxStyle.empty();

        TableStyle tableStyle = new TableStyle(
                TableLayoutMode.AUTO,
                BorderCollapse.SEPARATE,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO
        );

        CellStyle cellStyle = new CellStyle(
                VerticalAlignment.TOP,
                true
        );

        ComputedStyle computedStyle = new ComputedStyle(
                fontStyle,
                paragraphStyle,
                boxStyle,
                tableStyle,
                cellStyle
        );

        assertThat(computedStyle.fontStyle()).isEqualTo(fontStyle);
        assertThat(computedStyle.paragraphStyle()).isEqualTo(paragraphStyle);
        assertThat(computedStyle.boxStyle()).isEqualTo(boxStyle);
        assertThat(computedStyle.tableStyle()).isEqualTo(tableStyle);
        assertThat(computedStyle.cellStyle()).isEqualTo(cellStyle);
    }

    @Test
    void shouldPreservePaginationHintsInParagraphStyle() {
        ParagraphStyle paragraphStyle = new ParagraphStyle(
                TextAlignment.START,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LineSpacing.normal(),
                true,
                true
        );

        assertThat(paragraphStyle.keepTogether()).isTrue();
        assertThat(paragraphStyle.keepWithNext()).isTrue();
        assertThat(paragraphStyle.lineSpacing())
                .isInstanceOf(LineSpacing.Normal.class);
    }

    @Test
    void shouldRejectIncompleteComputedStyle() {
        FontStyle fontStyle = new FontStyle(
                List.of("Arial"),
                LayoutUnit.ofRaw(12_000L),
                FontWeight.NORMAL,
                FontSlant.NORMAL,
                Set.of(),
                Color.BLACK
        );

        ParagraphStyle paragraphStyle = new ParagraphStyle(
                TextAlignment.START,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LineSpacing.normal(),
                false,
                false
        );

        TableStyle tableStyle = new TableStyle(
                TableLayoutMode.AUTO,
                BorderCollapse.SEPARATE,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO
        );

        CellStyle cellStyle = new CellStyle(
                VerticalAlignment.TOP,
                true
        );

        assertThatNullPointerException()
                .isThrownBy(() -> new ComputedStyle(
                        fontStyle,
                        paragraphStyle,
                        null,
                        tableStyle,
                        cellStyle
                ))
                .withMessage("boxStyle must not be null");
    }
}