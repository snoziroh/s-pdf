package vn.fisca.pdfmaker.layout.core;

import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.FontResolutionMode;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.layout.DrawingCommand;
import vn.fisca.pdfmaker.model.layout.FixedPage;
import vn.fisca.pdfmaker.model.layout.PagedDocument;
import vn.fisca.pdfmaker.text.TextEngine;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

class LayoutCoreFoundationTest {

    @Test
    void shouldCreateLayoutArea() {
        LayoutArea area = new LayoutArea(
                LayoutUnit.fromPoints(10),
                LayoutUnit.fromPoints(20),
                LayoutUnit.fromPoints(100),
                LayoutUnit.fromPoints(200)
        );

        assertThat(area.right())
                .isEqualTo(
                        LayoutUnit.fromPoints(110)
                );

        assertThat(area.bottom())
                .isEqualTo(
                        LayoutUnit.fromPoints(220)
                );
    }

    @Test
    void shouldAllowZeroSizedLayoutArea() {
        LayoutArea area = new LayoutArea(
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.ZERO,
                LayoutUnit.fromPoints(10)
        );

        assertThat(area.isEmpty())
                .isTrue();
    }

    @Test
    void shouldRejectNegativeLayoutAreaWidth() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new LayoutArea(
                                LayoutUnit.ZERO,
                                LayoutUnit.ZERO,
                                LayoutUnit.fromPoints(-1),
                                LayoutUnit.fromPoints(10)
                        )
                );
    }

    @Test
    void shouldDefensivelyCopyFragmentCommands() {
        List<DrawingCommand> commands =
                new ArrayList<>();

        LayoutFragment fragment =
                new LayoutFragment(
                        LayoutUnit.fromPoints(100),
                        LayoutUnit.fromPoints(20),
                        commands
                );

        commands.add(null);

        assertThat(fragment.commands())
                .isEmpty();
    }

    @Test
    void shouldCreateEmptyFragment() {
        LayoutFragment fragment =
                LayoutFragment.empty();

        assertThat(fragment.isEmpty())
                .isTrue();
    }

    @Test
    void shouldRejectNegativeFragmentHeight() {
        assertThatIllegalArgumentException()
                .isThrownBy(() ->
                        new LayoutFragment(
                                LayoutUnit.ZERO,
                                LayoutUnit.fromPoints(-1),
                                List.of()
                        )
                );
    }

    @Test
    void shouldCreateLayoutContext() {
        FontManager fontManager =
                fontManager();

        TextEngine textEngine =
                request -> {
                    throw new AssertionError(
                            "Not used by this test"
                    );
                };

        LayoutContext context =
                new LayoutContext(
                        fontManager,
                        textEngine
                );

        assertThat(context.fontManager())
                .isSameAs(fontManager);

        assertThat(context.textEngine())
                .isSameAs(textEngine);
    }

    @Test
    void shouldRejectIncompleteLayoutContext() {
        assertThatNullPointerException()
                .isThrownBy(() ->
                        new LayoutContext(
                                null,
                                request -> {
                                    throw new AssertionError();
                                }
                        )
                );
    }

    @Test
    void shouldWrapPagedDocumentInLayoutResult() {
        PagedDocument pagedDocument =
                new PagedDocument(
                        List.of(
                                new FixedPage(
                                        LayoutUnit.fromPoints(100),
                                        LayoutUnit.fromPoints(200),
                                        List.of()
                                )
                        ),
                        List.of(),
                        List.of()
                );

        LayoutResult result =
                new LayoutResult(pagedDocument);

        assertThat(result.pagedDocument())
                .isSameAs(pagedDocument);
    }

    private static FontManager fontManager() {
        return new FontManager() {

            @Override
            public ResolvedFont resolve(
                    FontRequest request
            ) throws FontException {
                throw new AssertionError(
                        "Not used by this test"
                );
            }

            @Override
            public FontResolutionMode resolutionMode() {
                return FontResolutionMode.STRICT;
            }
        };
    }
}