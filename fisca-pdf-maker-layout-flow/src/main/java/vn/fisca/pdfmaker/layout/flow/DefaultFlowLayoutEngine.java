package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.layout.core.LayoutResult;
import vn.fisca.pdfmaker.model.document.FlowDocument;

import java.util.Objects;

/**
 * Default entry point for flow-document layout.
 */
public final class DefaultFlowLayoutEngine
        implements FlowLayoutEngine {

    private final PaginationEngine paginationEngine;

    /**
     * Creates the default implementation graph.
     *
     * @param defaults style and shaping defaults
     */
    public DefaultFlowLayoutEngine(
            FlowLayoutDefaults defaults
    ) {
        this(
                new DefaultPaginationEngine(
                        new DefaultBlockLayoutEngine(
                                new DefaultParagraphLayoutEngine(
                                        new DefaultInlineLayoutEngine(
                                                defaults
                                        ),
                                        new DefaultLineLayoutEngine(),
                                        defaults.paragraphStyle()
                                )
                        )
                )
        );
    }

    /**
     * Creates a flow engine with injected pagination.
     *
     * @param paginationEngine pagination engine
     */
    public DefaultFlowLayoutEngine(
            PaginationEngine paginationEngine
    ) {
        this.paginationEngine =
                Objects.requireNonNull(
                        paginationEngine,
                        "paginationEngine must not be null"
                );
    }

    @Override
    public LayoutResult layout(
            FlowDocument document,
            LayoutContext context
    ) throws LayoutException {
        return paginationEngine.paginate(
                document,
                context
        );
    }
}