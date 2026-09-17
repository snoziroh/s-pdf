package vn.fisca.pdfmaker.model.document;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.PageSpec;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LogicalDocumentModelTest {

    @Test
    void logicalDocumentShouldPermitThreeDocumentCategories() {
        assertThat(LogicalDocument.class.getPermittedSubclasses())
                .containsExactlyInAnyOrder(
                        FlowDocument.class,
                        SheetDocument.class,
                        CanvasDocument.class
                );
    }

    @Test
    void flowDocumentShouldRequireAtLeastOneSection() {
        assertThatThrownBy(
                () -> new FlowDocument(List.of())
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sections must not be empty");
    }

    @Test
    void flowDocumentShouldDefensivelyCopySections() {
        List<SectionNode> sections =
                new ArrayList<>();

        sections.add(
                SectionNode.empty(PageSpec.a4())
        );

        FlowDocument document =
                new FlowDocument(sections);

        sections.clear();

        assertThat(document.sections())
                .hasSize(1);

        assertThatThrownBy(
                () -> document.sections().clear()
        ).isInstanceOf(
                UnsupportedOperationException.class
        );
    }

    @Test
    void sectionShouldDefensivelyCopyBlocks() {
        List<BlockNode> blocks =
                new ArrayList<>();

        blocks.add(
                new ParagraphNode(
                        List.of(
                                new TextNode("Fisca")
                        )
                )
        );

        SectionNode section =
                new SectionNode(
                        PageSpec.a4(),
                        blocks
                );

        blocks.clear();

        assertThat(section.blocks())
                .hasSize(1);

        assertThatThrownBy(
                () -> section.blocks().clear()
        ).isInstanceOf(
                UnsupportedOperationException.class
        );
    }

    @Test
    void emptySectionShouldRemainValid() {
        SectionNode section =
                SectionNode.empty(PageSpec.a4());

        FlowDocument document =
                FlowDocument.of(section);

        assertThat(document.sections())
                .containsExactly(section);

        assertThat(section.blocks())
                .isEmpty();
    }
}