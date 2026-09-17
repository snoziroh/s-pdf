package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.layout.core.LayoutArea;
import vn.fisca.pdfmaker.layout.core.LayoutContext;
import vn.fisca.pdfmaker.layout.core.LayoutFragment;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.model.layout.DrawGlyphRun;
import vn.fisca.pdfmaker.model.layout.FontResource;
import vn.fisca.pdfmaker.model.layout.FontResourceId;
import vn.fisca.pdfmaker.model.layout.PositionedGlyph;
import vn.fisca.pdfmaker.model.style.ParagraphStyle;
import vn.fisca.pdfmaker.model.style.TextAlignment;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextMeasurement;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Breaks multiple shaped runs and incrementally places styled lines.
 */
public final class DefaultLineLayoutEngine
        implements LineLayoutEngine {

    private final FontResourceFactory fontResourceFactory;
    private final LineBreaker lineBreaker;
    private final LineHeightResolver lineHeightResolver;

    /**
     * Creates a line engine using greedy cluster-safe wrapping.
     */
    public DefaultLineLayoutEngine() {
        this(new GreedyLineBreaker());
    }

    /**
     * Creates a line layout engine.
     *
     * @param lineBreaker line-breaking strategy
     */
    public DefaultLineLayoutEngine(
            LineBreaker lineBreaker
    ) {
        this.lineBreaker =
                Objects.requireNonNull(
                        lineBreaker,
                        "lineBreaker must not be null"
                );

        this.fontResourceFactory =
                new FontResourceFactory();

        this.lineHeightResolver =
                new LineHeightResolver();
    }

    @Override
    public LineLayoutResult layout(
            InlineLayoutResult inlineContent,
            ParagraphStyle paragraphStyle,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(inlineContent, "inlineContent must not be null");
        Objects.requireNonNull(paragraphStyle, "paragraphStyle must not be null");
        Objects.requireNonNull(area, "area must not be null");
        Objects.requireNonNull(context, "context must not be null");

        if (inlineContent.isEmpty()
                || inlineContent.textRuns().isEmpty()) {
            throw new LayoutException(
                    "Paragraph contains no visible inline text"
            );
        }

        try {
            for (InlineTextRun textRun
                    : inlineContent.textRuns()) {
                validateHorizontalRun(
                        textRun.textProcessingResult()
                                .glyphRun(),
                        textRun.textProcessingResult()
                                .measurement()
                );
            }

            LineWidths widths =
                    resolveLineWidths(
                            paragraphStyle,
                            area.width()
                    );

            List<ShapedLine> lines =
                    lineBreaker.breakLines(
                            inlineContent,
                            widths.first(),
                            widths.following()
                    );

            validateLines(lines);

            return place(
                    new LineLayoutContinuation(
                            paragraphStyle,
                            true,
                            true,
                            lines
                    ),
                    area
            );
        } catch (ArithmeticException
                 | IllegalArgumentException exception) {
            throw new LayoutException(
                    "Unable to construct inline text lines",
                    exception
            );
        }
    }

    @Override
    public LineLayoutResult continueLayout(
            LineLayoutContinuation continuation,
            LayoutArea area,
            LayoutContext context
    ) throws LayoutException {
        Objects.requireNonNull(continuation, "continuation must not be null");
        Objects.requireNonNull(area, "area must not be null");
        Objects.requireNonNull(context, "context must not be null");

        try {
            return place(
                    continuation,
                    area
            );
        } catch (ArithmeticException
                 | IllegalArgumentException exception) {
            throw new LayoutException(
                    "Unable to continue inline text lines",
                    exception
            );
        }
    }

    private LineLayoutResult place(
            LineLayoutContinuation state,
            LayoutArea area
    ) throws LayoutException {
        LayoutUnit spaceBefore =
                state.spaceBeforePending()
                        ? state.paragraphStyle().spaceBefore()
                        : LayoutUnit.ZERO;

        LayoutUnit usedHeight =
                spaceBefore;

        int fittingLineCount = 0;

        for (ShapedLine line
                : state.remainingLines()) {
            validateLineWidth(
                    line,
                    state,
                    area,
                    fittingLineCount
            );

            LayoutUnit lineHeight =
                    resolvedLineHeight(
                            state.paragraphStyle(),
                            line
                    );

            LayoutUnit nextHeight =
                    usedHeight.plus(lineHeight);

            if (nextHeight.compareTo(
                    area.height()
            ) > 0) {
                break;
            }

            usedHeight = nextHeight;
            fittingLineCount++;
        }

        if (fittingLineCount == 0) {
            return new LineLayoutResult(
                    LayoutFragment.empty(),
                    Optional.of(state)
            );
        }

        List<ShapedLine> placedLines =
                List.copyOf(
                        state.remainingLines()
                                .subList(
                                        0,
                                        fittingLineCount
                                )
                );

        List<ShapedLine> remainingLines =
                List.copyOf(
                        state.remainingLines()
                                .subList(
                                        fittingLineCount,
                                        state.remainingLines()
                                                .size()
                                )
                );

        boolean complete =
                remainingLines.isEmpty();

        if (complete) {
            LayoutUnit remainingHeight =
                    area.height()
                            .minus(usedHeight);

            usedHeight =
                    usedHeight.plus(
                            minimum(
                                    state.paragraphStyle()
                                            .spaceAfter(),
                                    remainingHeight
                            )
                    );
        }

        LayoutFragment fragment =
                createFragment(
                        state,
                        placedLines,
                        area,
                        spaceBefore,
                        usedHeight
                );

        Optional<LineLayoutContinuation> continuation =
                complete
                        ? Optional.empty()
                        : Optional.of(
                        new LineLayoutContinuation(
                                state.paragraphStyle(),
                                false,
                                false,
                                remainingLines
                        )
                );

        return new LineLayoutResult(
                fragment,
                continuation
        );
    }

    private LayoutFragment createFragment(
            LineLayoutContinuation state,
            List<ShapedLine> lines,
            LayoutArea area,
            LayoutUnit spaceBefore,
            LayoutUnit consumedHeight
    ) throws LayoutException {
        List<DrawGlyphRun> commands =
                new ArrayList<>();

        Map<FontResourceId, FontResource> resources =
                new LinkedHashMap<>();

        LayoutUnit consumedWidth =
                LayoutUnit.ZERO;

        LayoutUnit verticalOffset =
                spaceBefore;

        for (int lineIndex = 0;
             lineIndex < lines.size();
             lineIndex++) {
            ShapedLine line =
                    lines.get(lineIndex);

            boolean firstLine =
                    state.firstLinePending()
                            && lineIndex == 0;

            LineBox lineBox =
                    lineBox(
                            state.paragraphStyle(),
                            area,
                            firstLine
                    );

            LayoutUnit lineStartX =
                    alignedX(
                            state.paragraphStyle()
                                    .alignment(),
                            lineBox,
                            line.advance(),
                            line.baseDirection()
                    );

            LayoutUnit baselineY =
                    area.y()
                            .plus(verticalOffset)
                            .plus(line.ascender());

            LayoutUnit runX =
                    lineStartX;

            for (ShapedLineRun lineRun
                    : line.runs()) {
                GlyphRun glyphRun =
                        lineRun.sourceRun()
                                .textProcessingResult()
                                .glyphRun();

                FontResource fontResource =
                        fontResourceFactory.create(
                                glyphRun.font()
                        );

                resources.putIfAbsent(
                        fontResource.id(),
                        fontResource
                );

                commands.add(
                        new DrawGlyphRun(
                                fontResource.id(),
                                glyphRun.fontSize(),
                                runX,
                                baselineY,
                                positionGlyphs(
                                        glyphRun.sourceText(),
                                        lineRun.glyphs()
                                ),
                                lineRun.sourceRun()
                                        .color()
                        )
                );

                runX =
                        runX.plus(
                                lineRun.advance()
                        );
            }

            LayoutUnit rightExtent =
                    lineStartX
                            .minus(area.x())
                            .plus(line.advance());

            consumedWidth =
                    maximum(
                            consumedWidth,
                            rightExtent
                    );

            verticalOffset =
                    verticalOffset.plus(
                            resolvedLineHeight(
                                    state.paragraphStyle(),
                                    line
                            )
                    );
        }

        return new LayoutFragment(
                consumedWidth,
                consumedHeight,
                List.copyOf(commands),
                List.copyOf(resources.values()),
                List.of()
        );
    }

    private LayoutUnit resolvedLineHeight(
            ParagraphStyle style,
            ShapedLine line
    ) throws LayoutException {
        return lineHeightResolver.resolve(
                style.lineSpacing(),
                line.naturalLineHeight()
        );
    }

    private static LineWidths resolveLineWidths(
            ParagraphStyle style,
            LayoutUnit areaWidth
    ) throws LayoutException {
        requireNonNegative(style.spaceBefore(), "spaceBefore");
        requireNonNegative(style.spaceAfter(), "spaceAfter");
        requireNonNegative(style.leftIndent(), "leftIndent");
        requireNonNegative(style.rightIndent(), "rightIndent");

        if (style.alignment() == TextAlignment.JUSTIFY) {
            throw new LayoutException(
                    "Justified alignment is not implemented yet"
            );
        }

        LayoutUnit followingWidth =
                areaWidth
                        .minus(style.leftIndent())
                        .minus(style.rightIndent());

        if (!followingWidth.isPositive()) {
            throw new LayoutException(
                    "Paragraph indents leave no following-line width"
            );
        }

        LayoutUnit firstLineLeft =
                style.leftIndent()
                        .plus(style.firstLineIndent());

        if (firstLineLeft.isNegative()) {
            throw new LayoutException(
                    "First-line indent extends beyond the content left edge"
            );
        }

        LayoutUnit firstWidth =
                followingWidth.minus(
                        style.firstLineIndent()
                );

        if (!firstWidth.isPositive()) {
            throw new LayoutException(
                    "Paragraph indents leave no first-line width"
            );
        }

        return new LineWidths(
                firstWidth,
                followingWidth
        );
    }

    private static void validateLineWidth(
            ShapedLine line,
            LineLayoutContinuation state,
            LayoutArea area,
            int fragmentLineIndex
    ) throws LayoutException {
        boolean firstLine =
                state.firstLinePending()
                        && fragmentLineIndex == 0;

        LineBox box =
                lineBox(
                        state.paragraphStyle(),
                        area,
                        firstLine
                );

        if (line.advance()
                .compareTo(box.width()) > 0) {
            throw new LayoutException(
                    "Continued line exceeds its paragraph line box"
            );
        }
    }

    private static LineBox lineBox(
            ParagraphStyle style,
            LayoutArea area,
            boolean firstLine
    ) {
        LayoutUnit indentation =
                firstLine
                        ? style.leftIndent()
                        .plus(style.firstLineIndent())
                        : style.leftIndent();

        LayoutUnit width =
                area.width()
                        .minus(style.leftIndent())
                        .minus(style.rightIndent());

        if (firstLine) {
            width =
                    width.minus(
                            style.firstLineIndent()
                    );
        }

        return new LineBox(
                area.x().plus(indentation),
                width
        );
    }

    private static LayoutUnit alignedX(
            TextAlignment alignment,
            LineBox lineBox,
            LayoutUnit lineAdvance,
            TextDirection baseDirection
    ) throws LayoutException {
        LayoutUnit remaining =
                lineBox.width()
                        .minus(lineAdvance);

        LayoutUnit offset =
                switch (alignment) {
                    case START ->
                            baseDirection
                                    == TextDirection.LEFT_TO_RIGHT
                                    ? LayoutUnit.ZERO
                                    : remaining;

                    case END ->
                            baseDirection
                                    == TextDirection.LEFT_TO_RIGHT
                                    ? remaining
                                    : LayoutUnit.ZERO;

                    case LEFT ->
                            LayoutUnit.ZERO;

                    case RIGHT ->
                            remaining;

                    case CENTER ->
                            LayoutUnit.ofRaw(
                                    remaining.rawValue() / 2
                            );

                    case JUSTIFY ->
                            throw new LayoutException(
                                    "Justified alignment is not implemented yet"
                            );
                };

        return lineBox.x().plus(offset);
    }

    private static void validateHorizontalRun(
            GlyphRun glyphRun,
            TextMeasurement measurement
    ) throws LayoutException {
        if (!measurement.advanceY().isZero()
                || !glyphRun.totalAdvanceY().isZero()) {
            throw new LayoutException(
                    "Only horizontal advances are supported"
            );
        }

        if (!measurement.advanceX().equals(
                glyphRun.totalAdvanceX()
        )) {
            throw new LayoutException(
                    "Measurement does not match shaped advances"
            );
        }

        if (measurement.ascender().isNegative()) {
            throw new LayoutException(
                    "Text ascender must not be negative"
            );
        }
    }

    private static void validateLines(
            List<ShapedLine> lines
    ) throws LayoutException {
        if (lines == null || lines.isEmpty()) {
            throw new LayoutException(
                    "Line breaker returned no lines"
            );
        }

        if (lines.stream().anyMatch(Objects::isNull)) {
            throw new LayoutException(
                    "Line breaker returned a null line"
            );
        }
    }

    private static List<PositionedGlyph> positionGlyphs(
            String sourceText,
            List<ShapedGlyph> shapedGlyphs
    ) {
        List<PositionedGlyph> positioned =
                new ArrayList<>(shapedGlyphs.size());

        int previousStart = -1;
        int previousEnd = -1;

        for (ShapedGlyph glyph : shapedGlyphs) {
            boolean sameCluster =
                    glyph.clusterStart() == previousStart
                            && glyph.clusterEnd() == previousEnd;

            positioned.add(
                    new PositionedGlyph(
                            glyph.glyphId(),
                            glyph.advanceX(),
                            glyph.offsetX(),
                            glyph.offsetY(),
                            sameCluster
                                    ? ""
                                    : sourceText.substring(
                                    glyph.clusterStart(),
                                    glyph.clusterEnd()
                            )
                    )
            );

            previousStart = glyph.clusterStart();
            previousEnd = glyph.clusterEnd();
        }

        return List.copyOf(positioned);
    }

    private static void requireNonNegative(
            LayoutUnit value,
            String name
    ) throws LayoutException {
        if (value.isNegative()) {
            throw new LayoutException(
                    name + " must not be negative"
            );
        }
    }

    private static LayoutUnit minimum(
            LayoutUnit first,
            LayoutUnit second
    ) {
        return first.compareTo(second) <= 0
                ? first
                : second;
    }

    private static LayoutUnit maximum(
            LayoutUnit first,
            LayoutUnit second
    ) {
        return first.compareTo(second) >= 0
                ? first
                : second;
    }

    private record LineWidths(
            LayoutUnit first,
            LayoutUnit following
    ) {
    }

    private record LineBox(
            LayoutUnit x,
            LayoutUnit width
    ) {
    }
}