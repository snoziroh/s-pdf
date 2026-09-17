package vn.fisca.pdfmaker.layout.flow;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.layout.core.LayoutEngine;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class FlowLayoutContractsTest {

    @Test
    void shouldSpecializeGenericLayoutEngine() {
        assertThat(
                LayoutEngine.class.isAssignableFrom(
                        FlowLayoutEngine.class
                )
        ).isTrue();
    }

    @Test
    void shouldExposeBlockLayoutAsInterface() {
        assertThat(
                BlockLayoutEngine.class.isInterface()
        ).isTrue();
    }

    @Test
    void shouldExposeParagraphInlineAndLineContracts() {
        assertThat(
                ParagraphLayoutEngine.class.isInterface()
        ).isTrue();

        assertThat(
                InlineLayoutEngine.class.isInterface()
        ).isTrue();

        assertThat(
                LineLayoutEngine.class.isInterface()
        ).isTrue();
    }

    @Test
    void shouldExposePaginationContract() {
        assertThat(
                PaginationEngine.class.isInterface()
        ).isTrue();
    }

    @Test
    void shouldDefensivelyCopyInlineItems() {
        List<InlineLayoutItem> source =
                new ArrayList<>();

        InlineLayoutResult result =
                new InlineLayoutResult(source);

        source.add(
                InlineLineBreak.INSTANCE
        );

        assertThat(result.items())
                .isEmpty();

        assertThat(result.isEmpty())
                .isTrue();
    }

    @Test
    void shouldRejectNullInlineItems() {
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new InlineLayoutResult(null)
                );
    }
}