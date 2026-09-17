package vn.fisca.pdfmaker.model.document;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.style.BorderCollapse;
import vn.fisca.pdfmaker.model.style.BoxStyle;
import vn.fisca.pdfmaker.model.style.CellStyle;
import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.model.style.ComputedStyle;
import vn.fisca.pdfmaker.model.style.FontSlant;
import vn.fisca.pdfmaker.model.style.FontStyle;
import vn.fisca.pdfmaker.model.style.FontWeight;
import vn.fisca.pdfmaker.model.style.LineSpacing;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;
import vn.fisca.pdfmaker.model.style.TableLayoutMode;
import vn.fisca.pdfmaker.model.style.TableStyle;
import vn.fisca.pdfmaker.model.style.TextAlignment;
import vn.fisca.pdfmaker.model.style.VerticalAlignment;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

class ResolvedDocumentTest {

    @Test
    void shouldResolveRootStyleForDescendant() {
        ComputedStyle rootStyle =
                style(Color.BLACK);

        ResolvedDocument document =
                new ResolvedDocument(
                        new CanvasDocument(),
                        Map.of(
                                DocumentNodePath.root(),
                                rootStyle
                        )
                );

        assertThat(
                document.styleAt(
                        DocumentNodePath.of(0, 2, 1)
                )
        ).isSameAs(rootStyle);
    }

    @Test
    void shouldUseNearestExplicitAncestorStyle() {
        ComputedStyle rootStyle =
                style(Color.BLACK);

        ComputedStyle sectionStyle =
                style(Color.rgb(10, 20, 30));

        DocumentNodePath sectionPath =
                DocumentNodePath.of(0);

        ResolvedDocument document =
                new ResolvedDocument(
                        new CanvasDocument(),
                        Map.of(
                                DocumentNodePath.root(),
                                rootStyle,
                                sectionPath,
                                sectionStyle
                        )
                );

        assertThat(
                document.styleAt(
                        sectionPath.child(3)
                                .child(2)
                )
        ).isSameAs(sectionStyle);
    }

    @Test
    void shouldPreferExactNodeStyle() {
        ComputedStyle rootStyle =
                style(Color.BLACK);

        ComputedStyle nodeStyle =
                style(Color.rgb(100, 110, 120));

        DocumentNodePath nodePath =
                DocumentNodePath.of(0, 1);

        ResolvedDocument document =
                new ResolvedDocument(
                        new CanvasDocument(),
                        Map.of(
                                DocumentNodePath.root(),
                                rootStyle,
                                nodePath,
                                nodeStyle
                        )
                );

        assertThat(
                document.explicitStyleAt(nodePath)
        ).contains(nodeStyle);

        assertThat(
                document.styleAt(nodePath)
        ).isSameAs(nodeStyle);
    }

    @Test
    void shouldDefensivelyCopyStyleMap() {
        Map<DocumentNodePath, ComputedStyle> styles =
                new LinkedHashMap<>();

        ComputedStyle rootStyle =
                style(Color.BLACK);

        styles.put(
                DocumentNodePath.root(),
                rootStyle
        );

        ResolvedDocument document =
                new ResolvedDocument(
                        new CanvasDocument(),
                        styles
                );

        styles.clear();

        assertThat(document.computedStyles())
                .containsOnlyKeys(
                        DocumentNodePath.root()
                );

        assertThat(document.styleAt(
                DocumentNodePath.root()
        )).isSameAs(rootStyle);
    }

    @Test
    void shouldRejectMissingRootStyle() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new ResolvedDocument(
                                new CanvasDocument(),
                                Map.of(
                                        DocumentNodePath.of(0),
                                        style(Color.BLACK)
                                )
                        )
                )
                .withMessageContaining(
                        "document-root style"
                );
    }

    @Test
    void shouldBuildImmutableHierarchicalPaths() {
        List<Integer> source =
                new ArrayList<>(
                        List.of(0, 1)
                );

        DocumentNodePath path =
                new DocumentNodePath(source);

        source.add(2);

        assertThat(path.segments())
                .containsExactly(0, 1);

        assertThat(path.child(4).segments())
                .containsExactly(0, 1, 4);

        assertThat(path.parent())
                .contains(
                        DocumentNodePath.of(0)
                );

        assertThat(path.toString())
                .isEqualTo("/0/1");
    }

    @Test
    void shouldRejectNegativePathSegment() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        DocumentNodePath.of(
                                0,
                                -1
                        )
                )
                .withMessageContaining(
                        "must not be negative"
                );
    }

    private static ComputedStyle style(
            Color color
    ) {
        LayoutUnit zero =
                LayoutUnit.ZERO;

        FontStyle fontStyle =
                new FontStyle(
                        List.of("Fisca Test"),
                        LayoutUnit.fromPoints(12),
                        FontWeight.NORMAL,
                        FontSlant.NORMAL,
                        Set.of(),
                        color
                );

        ParagraphStyle paragraphStyle =
                new ParagraphStyle(
                        TextAlignment.START,
                        zero,
                        zero,
                        zero,
                        zero,
                        zero,
                        LineSpacing.normal(),
                        false,
                        false
                );

        TableStyle tableStyle =
                new TableStyle(
                        TableLayoutMode.AUTO,
                        BorderCollapse.SEPARATE,
                        zero,
                        zero
                );

        CellStyle cellStyle =
                new CellStyle(
                        VerticalAlignment.TOP,
                        true
                );

        return new ComputedStyle(
                fontStyle,
                paragraphStyle,
                BoxStyle.empty(),
                tableStyle,
                cellStyle
        );
    }
}