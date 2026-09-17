package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.api.exception.FontException;
import vn.fisca.pdfmaker.font.FontFamily;
import vn.fisca.pdfmaker.font.FontManager;
import vn.fisca.pdfmaker.font.FontRequest;
import vn.fisca.pdfmaker.font.ResolvedFont;
import vn.fisca.pdfmaker.model.style.FontStyle;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Default ICU-backed paragraph text pipeline.
 *
 * <p>The pipeline performs Unicode analysis and grapheme-safe font
 * selection, then delegates actual glyph shaping to the injected
 * {@link TextEngine}.</p>
 */
public final class DefaultTextPipeline
        implements TextPipeline {

    private final TextAnalyzer textAnalyzer;
    private final TextBoundaryAnalyzer boundaryAnalyzer;

    /**
     * Creates a pipeline with ICU Unicode services.
     */
    public DefaultTextPipeline() {
        this(
                new IcuTextAnalyzer(),
                new IcuTextBoundaryAnalyzer()
        );
    }

    /**
     * Creates a pipeline with explicit Unicode services.
     *
     * @param textAnalyzer paragraph analyser
     * @param boundaryAnalyzer Unicode boundary analyser
     */
    public DefaultTextPipeline(
            TextAnalyzer textAnalyzer,
            TextBoundaryAnalyzer boundaryAnalyzer
    ) {
        this.textAnalyzer =
                Objects.requireNonNull(
                        textAnalyzer,
                        "textAnalyzer must not be null"
                );

        this.boundaryAnalyzer =
                Objects.requireNonNull(
                        boundaryAnalyzer,
                        "boundaryAnalyzer must not be null"
                );
    }

    @Override
    public TextPipelineResult process(
            TextPipelineRequest request,
            FontManager fontManager,
            TextEngine textEngine
    ) throws TextProcessingException {
        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        Objects.requireNonNull(
                fontManager,
                "fontManager must not be null"
        );

        Objects.requireNonNull(
                textEngine,
                "textEngine must not be null"
        );

        rejectHardLineSeparators(
                request.sourceText()
        );

        LanguageTag paragraphLanguage =
                request.styleSpans().isEmpty()
                        ? LanguageTag.UNDETERMINED
                        : request.styleSpans()
                        .getFirst()
                        .language();

        TextAnalysisResult analysis =
                textAnalyzer.analyze(
                        request.sourceText(),
                        request.paragraphDirection(),
                        paragraphLanguage
                );

        TextBoundaryAnalysis boundaries =
                boundaryAnalyzer.analyze(
                        request.sourceText(),
                        paragraphLanguage
                );

        if (request.sourceText().isEmpty()) {
            return new TextPipelineResult(
                    request.sourceText(),
                    analysis.baseDirection(),
                    List.of(),
                    boundaries
            );
        }

        Set<Integer> graphemeBoundaries =
                new HashSet<>(
                        boundaries.graphemeBoundaries()
                );

        validateStyleBoundaries(
                request.styleSpans(),
                graphemeBoundaries
        );

        List<ProcessedTextRun> runs =
                new ArrayList<>();

        for (TextSegment segment
                : analysis.logicalSegments()) {
            validateSegmentBoundaries(
                    segment,
                    graphemeBoundaries
            );

            for (TextStyleSpan styleSpan
                    : request.styleSpans()) {
                int intersectionStart =
                        Math.max(
                                segment.sourceStart(),
                                styleSpan.sourceStart()
                        );

                int intersectionEnd =
                        Math.min(
                                segment.sourceEnd(),
                                styleSpan.sourceEnd()
                        );

                if (intersectionStart
                        >= intersectionEnd) {
                    continue;
                }

                processIntersection(
                        request.sourceText(),
                        intersectionStart,
                        intersectionEnd,
                        segment,
                        styleSpan,
                        boundaries.graphemeBoundaries(),
                        fontManager,
                        textEngine,
                        runs
                );
            }
        }

        return new TextPipelineResult(
                request.sourceText(),
                analysis.baseDirection(),
                runs,
                boundaries
        );
    }

    private static void processIntersection(
            String sourceText,
            int start,
            int end,
            TextSegment segment,
            TextStyleSpan styleSpan,
            List<Integer> graphemeBoundaries,
            FontManager fontManager,
            TextEngine textEngine,
            List<ProcessedTextRun> output
    ) throws TextProcessingException {
        FontRequest fontRequest =
                fontRequest(
                        styleSpan.fontStyle()
                );

        int boundaryIndex =
                graphemeBoundaries.indexOf(start);

        if (boundaryIndex < 0) {
            throw new TextProcessingException(
                    "Text segment or style begins inside a grapheme cluster"
            );
        }

        ResolvedFont currentFont = null;
        int currentStart = start;
        int cursor = start;

        while (cursor < end) {
            if (boundaryIndex + 1
                    >= graphemeBoundaries.size()) {
                throw new TextProcessingException(
                        "Missing grapheme boundary at source end"
                );
            }

            int next =
                    graphemeBoundaries.get(
                            boundaryIndex + 1
                    );

            if (next > end) {
                throw new TextProcessingException(
                        "Text segment or style ends inside a grapheme cluster"
                );
            }

            String grapheme =
                    sourceText.substring(
                            cursor,
                            next
                    );

            ResolvedFont resolvedFont =
                    resolveFont(
                            fontManager,
                            fontRequest,
                            grapheme,
                            cursor
                    );

            if (currentFont == null) {
                currentFont = resolvedFont;
                currentStart = cursor;
            } else if (!sameFace(
                    currentFont,
                    resolvedFont
            )) {
                output.add(
                        shape(
                                sourceText,
                                currentStart,
                                cursor,
                                segment,
                                styleSpan,
                                currentFont,
                                textEngine
                        )
                );

                currentFont = resolvedFont;
                currentStart = cursor;
            }

            cursor = next;
            boundaryIndex++;
        }

        if (currentFont == null) {
            throw new TextProcessingException(
                    "Unable to resolve font for non-empty source range"
            );
        }

        output.add(
                shape(
                        sourceText,
                        currentStart,
                        end,
                        segment,
                        styleSpan,
                        currentFont,
                        textEngine
                )
        );
    }

    private static ProcessedTextRun shape(
            String sourceText,
            int start,
            int end,
            TextSegment segment,
            TextStyleSpan styleSpan,
            ResolvedFont font,
            TextEngine textEngine
    ) throws TextProcessingException {
        String runText =
                sourceText.substring(
                        start,
                        end
                );

        ShapingRequest shapingRequest =
                new ShapingRequest(
                        runText,
                        font,
                        styleSpan.fontStyle()
                                .fontSize(),
                        segment.direction(),
                        segment.script(),
                        styleSpan.language()
                );

        TextProcessingResult result =
                textEngine.process(
                        shapingRequest
                );

        validateProcessingResult(
                shapingRequest,
                result
        );

        return new ProcessedTextRun(
                start,
                end,
                segment.embeddingLevel(),
                styleSpan,
                result
        );
    }

    private static void validateProcessingResult(
            ShapingRequest request,
            TextProcessingResult result
    ) throws TextProcessingException {
        if (result == null) {
            throw new TextProcessingException(
                    "TextEngine returned null"
            );
        }

        GlyphRun glyphRun =
                result.glyphRun();

        if (!glyphRun.sourceText()
                .equals(request.text())) {
            throw new TextProcessingException(
                    "TextEngine returned different source text"
            );
        }

        if (!glyphRun.font()
                .equals(request.font())) {
            throw new TextProcessingException(
                    "TextEngine returned a different font"
            );
        }

        if (!glyphRun.fontSize()
                .equals(request.fontSize())) {
            throw new TextProcessingException(
                    "TextEngine returned a different font size"
            );
        }

        if (glyphRun.direction()
                != request.direction()) {
            throw new TextProcessingException(
                    "TextEngine returned a different direction"
            );
        }

        if (!glyphRun.script()
                .equals(request.script())) {
            throw new TextProcessingException(
                    "TextEngine returned a different script"
            );
        }

        if (!glyphRun.language()
                .equals(request.language())) {
            throw new TextProcessingException(
                    "TextEngine returned a different language"
            );
        }

        if (glyphRun.glyphs().isEmpty()) {
            throw new TextProcessingException(
                    "TextEngine returned no glyphs for non-empty text"
            );
        }
    }

    private static ResolvedFont resolveFont(
            FontManager fontManager,
            FontRequest request,
            String grapheme,
            int sourceOffset
    ) throws TextProcessingException {
        try {
            return fontManager.resolve(
                    request,
                    grapheme
            );
        } catch (FontException exception) {
            throw new TextProcessingException(
                    "Unable to resolve font for grapheme at source offset "
                            + sourceOffset,
                    exception
            );
        }
    }

    private static FontRequest fontRequest(
            FontStyle fontStyle
    ) {
        return new FontRequest(
                fontStyle.fontFamilies()
                        .stream()
                        .map(FontFamily::new)
                        .toList(),
                fontStyle.weight(),
                fontStyle.slant()
        );
    }

    private static boolean sameFace(
            ResolvedFont first,
            ResolvedFont second
    ) {
        return first.face()
                .postScriptName()
                .equals(
                        second.face()
                                .postScriptName()
                );
    }

    private static void validateStyleBoundaries(
            List<TextStyleSpan> spans,
            Set<Integer> graphemeBoundaries
    ) throws TextProcessingException {
        for (TextStyleSpan span : spans) {
            if (!graphemeBoundaries.contains(
                    span.sourceStart()
            ) || !graphemeBoundaries.contains(
                    span.sourceEnd()
            )) {
                throw new TextProcessingException(
                        "Style span boundary splits a grapheme cluster"
                );
            }
        }
    }

    private static void validateSegmentBoundaries(
            TextSegment segment,
            Set<Integer> graphemeBoundaries
    ) throws TextProcessingException {
        if (!graphemeBoundaries.contains(
                segment.sourceStart()
        ) || !graphemeBoundaries.contains(
                segment.sourceEnd()
        )) {
            throw new TextProcessingException(
                    "Unicode analysis segment splits a grapheme cluster"
            );
        }
    }

    private static void rejectHardLineSeparators(
            String text
    ) throws TextProcessingException {
        boolean containsSeparator =
                text.codePoints()
                        .anyMatch(
                                DefaultTextPipeline
                                        ::isHardLineSeparator
                        );

        if (containsSeparator) {
            throw new TextProcessingException(
                    "TextPipeline processes one hard-line range; "
                            + "line separators must be split before shaping"
            );
        }
    }

    private static boolean isHardLineSeparator(
            int codePoint
    ) {
        return codePoint == '\n'
                || codePoint == '\r'
                || codePoint == 0x0085
                || codePoint == 0x2028
                || codePoint == 0x2029;
    }
}