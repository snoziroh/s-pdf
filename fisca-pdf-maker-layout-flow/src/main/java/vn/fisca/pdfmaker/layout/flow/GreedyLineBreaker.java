package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.api.exception.LayoutException;
import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.IcuTextBoundaryAnalyzer;
import vn.fisca.pdfmaker.text.LanguageTag;
import vn.fisca.pdfmaker.text.LineBreakOpportunity;
import vn.fisca.pdfmaker.text.ShapedGlyph;
import vn.fisca.pdfmaker.text.TextBoundaryAnalysis;
import vn.fisca.pdfmaker.text.TextBoundaryAnalyzer;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextProcessingException;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Greedy Unicode line breaker.
 *
 * <p>Wrapping is performed in logical source order using ICU line-break
 * opportunities. Clusters selected for each line are then reordered by
 * their Unicode BiDi embedding levels for visual placement.</p>
 */
public final class GreedyLineBreaker
        implements LineBreaker {

    private final TextBoundaryAnalyzer boundaryAnalyzer;

    /**
     * Creates a breaker using ICU Unicode boundaries.
     */
    public GreedyLineBreaker() {
        this(new IcuTextBoundaryAnalyzer());
    }

    /**
     * Creates a breaker with an explicit boundary analyser.
     *
     * @param boundaryAnalyzer Unicode boundary analyser
     */
    public GreedyLineBreaker(
            TextBoundaryAnalyzer boundaryAnalyzer
    ) {
        this.boundaryAnalyzer =
                Objects.requireNonNull(
                        boundaryAnalyzer,
                        "boundaryAnalyzer must not be null"
                );
    }

    @Override
    public List<ShapedLine> breakLines(
            InlineLayoutResult inlineContent,
            LayoutUnit firstLineWidth,
            LayoutUnit followingLineWidth
    ) throws LayoutException {
        Objects.requireNonNull(
                inlineContent,
                "inlineContent must not be null"
        );

        requirePositive(
                firstLineWidth,
                "firstLineWidth"
        );

        requirePositive(
                followingLineWidth,
                "followingLineWidth"
        );

        try {
            List<LogicalGroup> groups =
                    createExplicitLineGroups(
                            inlineContent
                    );

            List<ShapedLine> lines =
                    new ArrayList<>();

            for (LogicalGroup group : groups) {
                LayoutUnit groupFirstWidth =
                        lines.isEmpty()
                                ? firstLineWidth
                                : followingLineWidth;

                lines.addAll(
                        breakClusters(
                                group.clusters(),
                                groupFirstWidth,
                                followingLineWidth,
                                inlineContent.baseDirection()
                        )
                );
            }

            if (lines.isEmpty()) {
                throw new LayoutException(
                        "Line breaker produced no visible lines"
                );
            }

            int finalIndex =
                    lines.size() - 1;

            lines.set(
                    finalIndex,
                    lines.get(finalIndex)
                            .asParagraphFinalLine()
            );

            return List.copyOf(lines);
        } catch (TextProcessingException exception) {
            throw new LayoutException(
                    "Unable to analyse Unicode line boundaries",
                    exception
            );
        } catch (ArithmeticException exception) {
            throw new LayoutException(
                    "Line width calculation overflowed",
                    exception
            );
        }
    }

    private List<LogicalGroup> createExplicitLineGroups(
            InlineLayoutResult inlineContent
    ) throws LayoutException, TextProcessingException {
        List<LogicalGroup> groups =
                new ArrayList<>();

        GroupBuilder current =
                new GroupBuilder();

        for (InlineLayoutItem item
                : inlineContent.items()) {
            switch (item) {
                case InlineTextRun textRun ->
                        current.add(textRun);

                case InlineLineBreak ignored -> {
                    if (current.isEmpty()) {
                        throw new LayoutException(
                                groups.isEmpty()
                                        ? "Leading line breaks are not implemented yet"
                                        : "Consecutive line breaks are not implemented yet"
                        );
                    }

                    groups.add(
                            completeGroup(current)
                    );

                    current =
                            new GroupBuilder();
                }
            }
        }

        if (current.isEmpty()) {
            if (groups.isEmpty()) {
                throw new LayoutException(
                        "Paragraph contains no visible inline text"
                );
            }

            throw new LayoutException(
                    "Trailing line breaks are not implemented yet"
            );
        }

        groups.add(
                completeGroup(current)
        );

        return List.copyOf(groups);
    }

    private LogicalGroup completeGroup(
            GroupBuilder builder
    ) throws TextProcessingException {
        TextBoundaryAnalysis analysis =
                boundaryAnalyzer.analyze(
                        builder.sourceText(),
                        builder.language()
                );

        Set<Integer> allowedBreaks =
                new HashSet<>();

        for (LineBreakOpportunity opportunity
                : analysis.lineBreaks()) {
            allowedBreaks.add(
                    opportunity.sourceOffset()
            );
        }

        List<GlyphCluster> annotated =
                builder.clusters()
                        .stream()
                        .map(cluster ->
                                cluster.withBreakAfter(
                                        allowedBreaks.contains(
                                                cluster.sourceEnd()
                                        )
                                )
                        )
                        .toList();

        return new LogicalGroup(annotated);
    }

    private static List<GlyphCluster> createClusters(
            InlineTextRun textRun
    ) throws LayoutException {
        GlyphRun glyphRun =
                textRun.textProcessingResult()
                        .glyphRun();

        if (glyphRun.glyphs().isEmpty()) {
            throw new LayoutException(
                    "Processed text run contains no glyphs"
            );
        }

        List<GlyphCluster> clusters =
                new ArrayList<>();

        List<ShapedGlyph> currentGlyphs =
                new ArrayList<>();

        int currentStart = -1;
        int currentEnd = -1;

        for (ShapedGlyph glyph : glyphRun.glyphs()) {
            if (glyph.advanceX().isNegative()) {
                throw new LayoutException(
                        "Horizontal glyph advance must not be negative"
                );
            }

            if (glyph.clusterEnd()
                    <= glyph.clusterStart()) {
                throw new LayoutException(
                        "Shaped cluster must cover source text"
                );
            }

            if (currentGlyphs.isEmpty()) {
                currentStart = glyph.clusterStart();
                currentEnd = glyph.clusterEnd();
                currentGlyphs.add(glyph);
                continue;
            }

            boolean sameCluster =
                    glyph.clusterStart() == currentStart
                            && glyph.clusterEnd() == currentEnd;

            if (sameCluster) {
                currentGlyphs.add(glyph);
                continue;
            }

            clusters.add(
                    createCluster(
                            textRun,
                            currentStart,
                            currentEnd,
                            currentGlyphs
                    )
            );

            currentGlyphs =
                    new ArrayList<>();

            currentStart = glyph.clusterStart();
            currentEnd = glyph.clusterEnd();
            currentGlyphs.add(glyph);
        }

        clusters.add(
                createCluster(
                        textRun,
                        currentStart,
                        currentEnd,
                        currentGlyphs
                )
        );

        clusters.sort(
                Comparator.comparingInt(
                        GlyphCluster::sourceStart
                )
        );

        int previousEnd =
                textRun.sourceStart();

        for (GlyphCluster cluster : clusters) {
            if (cluster.sourceStart()
                    < previousEnd) {
                throw new LayoutException(
                        "Logical shaped clusters overlap"
                );
            }

            previousEnd =
                    cluster.sourceEnd();
        }

        return List.copyOf(clusters);
    }

    private static GlyphCluster createCluster(
            InlineTextRun sourceRun,
            int localStart,
            int localEnd,
            List<ShapedGlyph> glyphs
    ) {
        LayoutUnit advance =
                LayoutUnit.ZERO;

        for (ShapedGlyph glyph : glyphs) {
            advance =
                    advance.plus(
                            glyph.advanceX()
                    );
        }

        return new GlyphCluster(
                sourceRun,
                sourceRun.sourceStart()
                        + localStart,
                sourceRun.sourceStart()
                        + localEnd,
                List.copyOf(glyphs),
                advance,
                false
        );
    }

    private static List<ShapedLine> breakClusters(
            List<GlyphCluster> clusters,
            LayoutUnit firstLineWidth,
            LayoutUnit followingLineWidth,
            TextDirection baseDirection
    ) throws LayoutException {
        List<ShapedLine> lines =
                new ArrayList<>();

        int lineStart = 0;

        while (lineStart < clusters.size()) {
            LayoutUnit maximumWidth =
                    lines.isEmpty()
                            ? firstLineWidth
                            : followingLineWidth;

            int index = lineStart;
            int preferredBreak = -1;

            LayoutUnit currentWidth =
                    LayoutUnit.ZERO;

            LayoutUnit widthAtPreferredBreak =
                    LayoutUnit.ZERO;

            while (index < clusters.size()) {
                GlyphCluster cluster =
                        clusters.get(index);

                LayoutUnit candidateWidth =
                        currentWidth.plus(
                                cluster.advance()
                        );

                if (candidateWidth.compareTo(
                        maximumWidth
                ) > 0) {
                    break;
                }

                currentWidth = candidateWidth;
                index++;

                if (cluster.breakAfter()) {
                    preferredBreak = index;
                    widthAtPreferredBreak =
                            currentWidth;
                }
            }

            if (index == clusters.size()) {
                lines.add(
                        createLine(
                                clusters.subList(
                                        lineStart,
                                        index
                                ),
                                currentWidth,
                                baseDirection
                        )
                );

                break;
            }

            if (index == lineStart) {
                throw new LayoutException(
                        "Single shaped cluster exceeds available line width"
                );
            }

            int lineEnd;
            LayoutUnit lineWidth;

            if (preferredBreak > lineStart) {
                lineEnd = preferredBreak;
                lineWidth =
                        widthAtPreferredBreak;
            } else {
                lineEnd = index;
                lineWidth =
                        currentWidth;
            }

            lines.add(
                    createLine(
                            clusters.subList(
                                    lineStart,
                                    lineEnd
                            ),
                            lineWidth,
                            baseDirection
                    )
            );

            lineStart = lineEnd;
        }

        return List.copyOf(lines);
    }

    private static ShapedLine createLine(
            List<GlyphCluster> logicalClusters,
            LayoutUnit advance,
            TextDirection baseDirection
    ) {
        List<GlyphCluster> visualClusters =
                reorderVisually(
                        logicalClusters
                );

        List<ShapedLineRun> runs =
                new ArrayList<>();

        InlineTextRun currentSource = null;

        List<ShapedGlyph> currentGlyphs =
                new ArrayList<>();

        LayoutUnit currentAdvance =
                LayoutUnit.ZERO;

        for (GlyphCluster cluster
                : visualClusters) {
            if (currentSource != null
                    && cluster.sourceRun()
                    != currentSource) {
                runs.add(
                        new ShapedLineRun(
                                currentSource,
                                currentGlyphs,
                                currentAdvance
                        )
                );

                currentGlyphs =
                        new ArrayList<>();

                currentAdvance =
                        LayoutUnit.ZERO;
            }

            currentSource =
                    cluster.sourceRun();

            currentGlyphs.addAll(
                    cluster.glyphs()
            );

            currentAdvance =
                    currentAdvance.plus(
                            cluster.advance()
                    );
        }

        runs.add(
                new ShapedLineRun(
                        currentSource,
                        currentGlyphs,
                        currentAdvance
                )
        );

        return new ShapedLine(
                runs,
                advance,
                baseDirection,
                false
        );
    }

    /**
     * Applies Unicode L2 run reordering to complete shaped clusters.
     */
    private static List<GlyphCluster> reorderVisually(
            List<GlyphCluster> logicalClusters
    ) {
        List<GlyphCluster> visual =
                new ArrayList<>(
                        logicalClusters
                );

        int maximumLevel = 0;
        int lowestOddLevel =
                Integer.MAX_VALUE;

        for (GlyphCluster cluster : visual) {
            int level =
                    cluster.sourceRun()
                            .embeddingLevel();

            maximumLevel =
                    Math.max(
                            maximumLevel,
                            level
                    );

            if ((level & 1) != 0) {
                lowestOddLevel =
                        Math.min(
                                lowestOddLevel,
                                level
                        );
            }
        }

        if (lowestOddLevel
                == Integer.MAX_VALUE) {
            return List.copyOf(visual);
        }

        for (int level = maximumLevel;
             level >= lowestOddLevel;
             level--) {
            int start = 0;

            while (start < visual.size()) {
                while (start < visual.size()
                        && embeddingLevel(
                        visual.get(start)
                ) < level) {
                    start++;
                }

                int end = start;

                while (end < visual.size()
                        && embeddingLevel(
                        visual.get(end)
                ) >= level) {
                    end++;
                }

                if (end - start > 1) {
                    Collections.reverse(
                            visual.subList(
                                    start,
                                    end
                            )
                    );
                }

                start = end;
            }
        }

        return List.copyOf(visual);
    }

    private static int embeddingLevel(
            GlyphCluster cluster
    ) {
        return cluster.sourceRun()
                .embeddingLevel();
    }

    private static void requirePositive(
            LayoutUnit value,
            String name
    ) {
        Objects.requireNonNull(
                value,
                name + " must not be null"
        );

        if (!value.isPositive()) {
            throw new IllegalArgumentException(
                    name + " must be greater than zero"
            );
        }
    }

    private record LogicalGroup(
            List<GlyphCluster> clusters
    ) {

        private LogicalGroup {
            clusters = List.copyOf(clusters);
        }
    }

    private record GlyphCluster(
            InlineTextRun sourceRun,
            int sourceStart,
            int sourceEnd,
            List<ShapedGlyph> glyphs,
            LayoutUnit advance,
            boolean breakAfter
    ) {

        private GlyphCluster withBreakAfter(
                boolean value
        ) {
            return new GlyphCluster(
                    sourceRun,
                    sourceStart,
                    sourceEnd,
                    glyphs,
                    advance,
                    value
            );
        }
    }

    private static final class GroupBuilder {

        private final List<GlyphCluster> clusters =
                new ArrayList<>();

        private final StringBuilder sourceText =
                new StringBuilder();

        private LanguageTag language;

        void add(
                InlineTextRun textRun
        ) throws LayoutException {
            if (textRun.sourceStart()
                    != sourceText.length()) {
                throw new LayoutException(
                        "Inline text source ranges must be contiguous "
                                + "inside a hard-line"
                );
            }

            GlyphRun glyphRun =
                    textRun.textProcessingResult()
                            .glyphRun();

            sourceText.append(
                    glyphRun.sourceText()
            );

            clusters.addAll(
                    createClusters(textRun)
            );

            if (language == null) {
                language =
                        glyphRun.language();
            }
        }

        boolean isEmpty() {
            return clusters.isEmpty();
        }

        String sourceText() {
            return sourceText.toString();
        }

        List<GlyphCluster> clusters() {
            return List.copyOf(clusters);
        }

        LanguageTag language() {
            return language == null
                    ? LanguageTag.UNDETERMINED
                    : language;
        }
    }
}