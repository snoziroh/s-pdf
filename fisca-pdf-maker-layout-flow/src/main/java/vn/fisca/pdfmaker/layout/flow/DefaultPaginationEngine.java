package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.layout.core.LayoutFragment;
import vn.fisca.pdfmaker.layout.core.LayoutResult;
import vn.fisca.pdfmaker.model.document.FlowDocument;
import vn.fisca.pdfmaker.model.document.SectionNode;
import vn.fisca.pdfmaker.model.document.block.BlockNode;
import vn.fisca.pdfmaker.model.document.block.PageBreakNode;
import vn.fisca.pdfmaker.model.geometry.LayoutRectangle;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.geometry.PageSize;
import vn.fisca.pdfmaker.model.layout.DrawingCommand;
import vn.fisca.pdfmaker.model.layout.FixedPage;
import vn.fisca.pdfmaker.model.layout.PagedDocument;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Places complete or continued block fragments across physical pages.
 */
public final class DefaultPaginationEngine
        implements PaginationEngine {

    private final BlockLayoutEngine blockLayoutEngine;

    /**
     * Creates a pagination engine.
     *
     * @param blockLayoutEngine block layout engine
     */
    public DefaultPaginationEngine(
            BlockLayoutEngine blockLayoutEngine
    ) {
        this.blockLayoutEngine =
                Objects.requireNonNull(
                        blockLayoutEngine,
                        "blockLayoutEngine must not be null"
                );
    }

    @Override
    public LayoutResult paginate(
            FlowDocument document,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                document,
                "document must not be null"
        );

        Objects.requireNonNull(
                context,
                "context must not be null"
        );

        if (document.sections().size() != 1) {
            throw new LayoutException(
                    "Current pagination supports exactly one document section"
            );
        }

        SectionNode section =
                document.sections().getFirst();

        LayoutRectangle contentBounds =
                section.pageSpec().contentBounds();

        PageSize pageSize =
                section.pageSpec().orientedPageSize();

        List<FixedPage> pages =
                new ArrayList<>();

        List<DrawingCommand> pageCommands =
                new ArrayList<>();

        LayoutResourceAccumulator resources =
                new LayoutResourceAccumulator();

        LayoutUnit cursorY =
                contentBounds.y();

        for (BlockNode block : section.blocks()) {
            if (block instanceof PageBreakNode) {
                pages.add(
                        createFixedPage(
                                pageSize,
                                pageCommands
                        )
                );

                pageCommands =
                        new ArrayList<>();

                cursorY =
                        contentBounds.y();

                continue;
            }

            BlockLayoutResult blockResult =
                    blockLayoutEngine.layout(
                            block,
                            remainingArea(
                                    contentBounds,
                                    cursorY
                            ),
                            context
                    );

            while (true) {
                LayoutFragment fragment =
                        blockResult.fragment();

                if (fragment.isEmpty()
                        && blockResult.continuation()
                        .isPresent()) {
                    if (pageCommands.isEmpty()) {
                        throw new LayoutException(
                                "Block does not fit on an empty page"
                        );
                    }

                    pages.add(
                            createFixedPage(
                                    pageSize,
                                    pageCommands
                            )
                    );

                    pageCommands =
                            new ArrayList<>();

                    cursorY =
                            contentBounds.y();

                    blockResult =
                            blockLayoutEngine.continueLayout(
                                    blockResult.continuation()
                                            .orElseThrow(),
                                    remainingArea(
                                            contentBounds,
                                            cursorY
                                    ),
                                    context
                            );

                    continue;
                }

                validateFragment(
                        fragment,
                        remainingArea(
                                contentBounds,
                                cursorY
                        )
                );

                pageCommands.addAll(
                        fragment.commands()
                );

                resources.add(fragment);

                cursorY =
                        cursorY.plus(
                                fragment.height()
                        );

                if (blockResult.complete()) {
                    break;
                }

                pages.add(
                        createFixedPage(
                                pageSize,
                                pageCommands
                        )
                );

                pageCommands =
                        new ArrayList<>();

                cursorY =
                        contentBounds.y();

                blockResult =
                        blockLayoutEngine.continueLayout(
                                blockResult.continuation()
                                        .orElseThrow(),
                                remainingArea(
                                        contentBounds,
                                        cursorY
                                ),
                                context
                        );
            }
        }

        pages.add(
                createFixedPage(
                        pageSize,
                        pageCommands
                )
        );

        return createResult(
                pages,
                resources
        );
    }

    private static LayoutArea remainingArea(
            LayoutRectangle contentBounds,
            LayoutUnit cursorY
    ) {
        return new LayoutArea(
                contentBounds.x(),
                cursorY,
                contentBounds.width(),
                contentBounds.bottom()
                        .minus(cursorY)
        );
    }

    private static void validateFragment(
            LayoutFragment fragment,
            LayoutArea area
    ) throws LayoutException {
        if (fragment.width()
                .compareTo(area.width()) > 0) {
            throw new LayoutException(
                    "Laid-out block exceeds page content width"
            );
        }

        if (fragment.height()
                .compareTo(area.height()) > 0) {
            throw new LayoutException(
                    "Laid-out block exceeds remaining page height"
            );
        }
    }

    private static FixedPage createFixedPage(
            PageSize pageSize,
            List<DrawingCommand> commands
    ) throws LayoutException {
        try {
            return new FixedPage(
                    pageSize.width(),
                    pageSize.height(),
                    commands
            );
        } catch (IllegalArgumentException exception) {
            throw new LayoutException(
                    "Unable to construct fixed page",
                    exception
            );
        }
    }

    private static LayoutResult createResult(
            List<FixedPage> pages,
            LayoutResourceAccumulator resources
    ) throws LayoutException {
        try {
            return new LayoutResult(
                    new PagedDocument(
                            pages,
                            resources.fontResources(),
                            resources.imageResources()
                    )
            );
        } catch (IllegalArgumentException exception) {
            throw new LayoutException(
                    "Unable to construct paged document",
                    exception
            );
        }
    }
}