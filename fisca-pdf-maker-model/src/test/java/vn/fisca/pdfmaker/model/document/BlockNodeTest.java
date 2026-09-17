package vn.fisca.pdfmaker.model.document;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.document.block.ImageBlockNode;
import vn.fisca.pdfmaker.model.document.block.ListNode;
import vn.fisca.pdfmaker.model.document.block.PageBreakNode;
import vn.fisca.pdfmaker.model.document.block.ParagraphNode;
import vn.fisca.pdfmaker.model.document.block.TableNode;
import vn.fisca.pdfmaker.model.document.inline.FieldNode;
import vn.fisca.pdfmaker.model.document.inline.LineBreakNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.model.geometry.LayoutSize;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BlockNodeTest {

    @Test
    void paragraphShouldPreserveOrderedInlineContent() {
        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode("Hello"),
                                LineBreakNode.INSTANCE,
                                new TextNode("Fisca"),
                                new FieldNode(
                                        "PAGE",
                                        "1"
                                )
                        )
                );

        assertThat(paragraph.inlines())
                .hasSize(4);

        assertThat(paragraph.inlines().get(0))
                .isInstanceOf(TextNode.class);

        assertThat(paragraph.inlines().get(1))
                .isSameAs(LineBreakNode.INSTANCE);
    }

    @Test
    void tableShouldDefensivelyCopyRowsCellsAndBlocks() {
        List<BlockNode> cellBlocks =
                new ArrayList<>();

        cellBlocks.add(
                new ParagraphNode(
                        List.of(
                                new TextNode("Cell")
                        )
                )
        );

        TableNode.TableCell cell =
                new TableNode.TableCell(
                        cellBlocks
                );

        List<TableNode.TableCell> cells =
                new ArrayList<>();

        cells.add(cell);

        TableNode.TableRow row =
                new TableNode.TableRow(cells);

        List<TableNode.TableRow> rows =
                new ArrayList<>();

        rows.add(row);

        TableNode table =
                new TableNode(rows);

        cellBlocks.clear();
        cells.clear();
        rows.clear();

        assertThat(table.rows())
                .hasSize(1);

        assertThat(table.rows().get(0).cells())
                .hasSize(1);

        assertThat(
                table.rows()
                        .get(0)
                        .cells()
                        .get(0)
                        .blocks()
        ).hasSize(1);
    }

    @Test
    void tableShouldRejectEmptyRowsCollection() {
        assertThatThrownBy(
                () -> new TableNode(List.of())
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("rows must not be empty");
    }

    @Test
    void listShouldPreserveKindAndItems() {
        ParagraphNode paragraph =
                new ParagraphNode(
                        List.of(
                                new TextNode("Item")
                        )
                );

        ListNode list =
                new ListNode(
                        ListNode.ListKind.ORDERED,
                        List.of(
                                ListNode.ListItem.of(
                                        paragraph
                                )
                        )
                );

        assertThat(list.kind())
                .isEqualTo(
                        ListNode.ListKind.ORDERED
                );

        assertThat(list.items())
                .hasSize(1);

        assertThat(list.items().get(0).blocks())
                .containsExactly(paragraph);
    }

    @Test
    void imageBlockShouldRejectZeroSize() {
        ImageData image =
                new ImageData(
                        new byte[]{1, 2, 3},
                        "image/png",
                        null
                );

        assertThatThrownBy(
                () -> new ImageBlockNode(
                        image,
                        LayoutSize.ZERO
                )
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(
                        "image width must be greater than zero"
                );
    }

    @Test
    void explicitBreakNodesShouldImplementExpectedHierarchy() {
        assertThat(PageBreakNode.INSTANCE)
                .isInstanceOf(BlockNode.class);

        assertThat(LineBreakNode.INSTANCE)
                .isNotNull();
    }

    @Test
    void textNodeShouldAllowWhitespaceButRejectEmptyText() {
        TextNode whitespace =
                new TextNode(" ");

        assertThat(whitespace.text())
                .isEqualTo(" ");

        assertThatThrownBy(
                () -> new TextNode("")
        )
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("text must not be empty");
    }

    @Test
    void fieldNodeShouldNormalizeFieldCode() {
        FieldNode field =
                new FieldNode(
                        "  PAGE  ",
                        "1"
                );

        assertThat(field.fieldCode())
                .isEqualTo("PAGE");

        assertThat(field.displayText())
                .isEqualTo("1");
    }
}