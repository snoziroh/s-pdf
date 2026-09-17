package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.model.document.inline.FieldNode;
import vn.fisca.pdfmaker.model.document.inline.ImageInlineNode;
import vn.fisca.pdfmaker.model.document.inline.InlineNode;
import vn.fisca.pdfmaker.model.document.inline.LineBreakNode;
import vn.fisca.pdfmaker.model.document.inline.TextNode;
import vn.fisca.pdfmaker.text.DefaultTextPipeline;
import vn.fisca.pdfmaker.text.ParagraphDirection;
import vn.fisca.pdfmaker.text.ProcessedTextRun;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextPipeline;
import vn.fisca.pdfmaker.text.TextPipelineRequest;
import vn.fisca.pdfmaker.text.TextPipelineResult;
import vn.fisca.pdfmaker.text.TextProcessingException;
import vn.fisca.pdfmaker.text.TextStyleSpan;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Builds paragraph-wide hard-line text and delegates Unicode processing,
 * font fallback and shaping to {@link TextPipeline}.
 */
public final class DefaultInlineLayoutEngine
        implements InlineLayoutEngine {

    private final FlowLayoutDefaults defaults;
    private final TextPipeline textPipeline;

    /**
     * Creates an inline engine using the default ICU text pipeline.
     *
     * @param defaults typed style and shaping defaults
     */
    public DefaultInlineLayoutEngine(
            FlowLayoutDefaults defaults
    ) {
        this(
                defaults,
                new DefaultTextPipeline()
        );
    }

    /**
     * Creates an inline engine with an explicit text pipeline.
     *
     * @param defaults typed style and shaping defaults
     * @param textPipeline paragraph text pipeline
     */
    public DefaultInlineLayoutEngine(
            FlowLayoutDefaults defaults,
            TextPipeline textPipeline
    ) {
        this.defaults = Objects.requireNonNull(
                defaults,
                "defaults must not be null"
        );

        this.textPipeline =
                Objects.requireNonNull(
                        textPipeline,
                        "textPipeline must not be null"
                );
    }

    @Override
    public InlineLayoutResult layout(
            List<? extends InlineNode> inlines,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(
                inlines,
                "inlines must not be null"
        );

        Objects.requireNonNull(
                context,
                "context must not be null"
        );

        List<InlineLayoutItem> items =
                new ArrayList<>();

        StringBuilder hardLine =
                new StringBuilder();

        List<TextStyleSpan> hardLineSpans =
                new ArrayList<>();

        for (InlineNode inline : inlines) {
            Objects.requireNonNull(
                    inline,
                    "inlines must not contain null values"
            );

            switch (inline) {
                case TextNode textNode ->
                        appendText(
                                textNode.text(),
                                hardLine,
                                hardLineSpans
                        );

                case FieldNode fieldNode ->
                        appendText(
                                fieldNode.displayText(),
                                hardLine,
                                hardLineSpans
                        );

                case LineBreakNode ignored -> {
                    if (hardLine.isEmpty()) {
                        throw new LayoutException(
                                items.isEmpty()
                                        ? "Leading line breaks are not implemented yet"
                                        : "Consecutive line breaks are not implemented yet"
                        );
                    }

                    processHardLine(
                            hardLine.toString(),
                            hardLineSpans,
                            context,
                            items
                    );

                    items.add(
                            InlineLineBreak.INSTANCE
                    );

                    hardLine =
                            new StringBuilder();

                    hardLineSpans =
                            new ArrayList<>();
                }

                case ImageInlineNode ignored ->
                        throw new LayoutException(
                                "Inline images are not implemented yet"
                        );
            }
        }

        if (hardLine.isEmpty()) {
            if (!items.isEmpty()) {
                throw new LayoutException(
                        "Trailing line breaks are not implemented yet"
                );
            }

            return new InlineLayoutResult(
                    List.of(),
                    resolvedBaseDirection()
            );
        }

        processHardLine(
                hardLine.toString(),
                hardLineSpans,
                context,
                items
        );

        return new InlineLayoutResult(
                items,
                resolvedBaseDirection()
        );
    }

    private void appendText(
            String text,
            StringBuilder hardLine,
            List<TextStyleSpan> styleSpans
    ) {
        if (text.isEmpty()) {
            return;
        }

        int start =
                hardLine.length();

        hardLine.append(text);

        styleSpans.add(
                new TextStyleSpan(
                        start,
                        hardLine.length(),
                        defaults.fontStyle(),
                        defaults.language()
                )
        );
    }

    private void processHardLine(
            String sourceText,
            List<TextStyleSpan> styleSpans,
            LayoutContext context,
            List<InlineLayoutItem> output
    ) throws LayoutException {
        TextPipelineRequest request =
                new TextPipelineRequest(
                        sourceText,
                        paragraphDirection(),
                        List.copyOf(styleSpans)
                );

        TextPipelineResult result;

        try {
            result =
                    textPipeline.process(
                            request,
                            context.fontManager(),
                            context.textEngine()
                    );
        } catch (TextProcessingException exception) {
            if (exception.getCause()
                    instanceof FontException fontException) {
                throw new LayoutException(
                        "Unable to resolve font for paragraph hard-line text",
                        fontException
                );
            }

            throw new LayoutException(
                    "Unable to process text in paragraph hard-line",
                    exception
            );
        }

        for (ProcessedTextRun run
                : result.logicalRuns()) {
            output.add(
                    new InlineTextRun(
                            run.sourceStart(),
                            run.sourceEnd(),
                            run.embeddingLevel(),
                            run.processingResult(),
                            run.styleSpan()
                                    .fontStyle()
                                    .color()
                    )
            );
        }
    }

    private ParagraphDirection paragraphDirection() {
        return defaults.direction()
                == TextDirection.LEFT_TO_RIGHT
                ? ParagraphDirection.LEFT_TO_RIGHT
                : ParagraphDirection.RIGHT_TO_LEFT;
    }

    private TextDirection resolvedBaseDirection() {
        return defaults.direction();
    }
}