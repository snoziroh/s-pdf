package vn.fisca.pdfmaker.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * Immutable Unicode analysis of one paragraph.
 *
 * @param sourceText original paragraph text
 * @param baseDirection resolved paragraph base direction
 * @param logicalSegments segments ordered by source position
 * @param visualSegments segments ordered for visual processing
 */
public record TextAnalysisResult(
        String sourceText,
        TextDirection baseDirection,
        List<TextSegment> logicalSegments,
        List<TextSegment> visualSegments
) {

    public TextAnalysisResult {
        Objects.requireNonNull(
                sourceText,
                "sourceText must not be null"
        );

        Objects.requireNonNull(
                baseDirection,
                "baseDirection must not be null"
        );

        logicalSegments = immutableSegments(
                logicalSegments,
                "logicalSegments"
        );

        visualSegments = immutableSegments(
                visualSegments,
                "visualSegments"
        );

        if (sourceText.isEmpty()) {
            if (!logicalSegments.isEmpty()
                    || !visualSegments.isEmpty()) {
                throw new IllegalArgumentException(
                        "Empty source text must not contain segments"
                );
            }
        } else {
            validateLogicalCoverage(
                    sourceText,
                    logicalSegments
            );

            List<TextSegment> sortedVisual =
                    new ArrayList<>(visualSegments);

            sortedVisual.sort(
                    Comparator.comparingInt(
                            TextSegment::sourceStart
                    )
            );

            if (!sortedVisual.equals(logicalSegments)) {
                throw new IllegalArgumentException(
                        "Visual and logical segments must represent "
                                + "the same source ranges"
                );
            }
        }
    }

    private static List<TextSegment> immutableSegments(
            List<TextSegment> segments,
            String name
    ) {
        Objects.requireNonNull(
                segments,
                name + " must not be null"
        );

        if (segments.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    name + " must not contain null values"
            );
        }

        return List.copyOf(segments);
    }

    private static void validateLogicalCoverage(
            String sourceText,
            List<TextSegment> segments
    ) {
        if (segments.isEmpty()) {
            throw new IllegalArgumentException(
                    "Non-empty source text must contain logical segments"
            );
        }

        int expectedStart = 0;

        for (TextSegment segment : segments) {
            if (segment.sourceStart() != expectedStart) {
                throw new IllegalArgumentException(
                        "Logical segments must be contiguous"
                );
            }

            validateCodePointBoundary(
                    sourceText,
                    segment.sourceStart()
            );

            validateCodePointBoundary(
                    sourceText,
                    segment.sourceEnd()
            );

            expectedStart = segment.sourceEnd();
        }

        if (expectedStart != sourceText.length()) {
            throw new IllegalArgumentException(
                    "Logical segments must cover the complete source text"
            );
        }
    }

    private static void validateCodePointBoundary(
            String text,
            int offset
    ) {
        if (offset <= 0 || offset >= text.length()) {
            return;
        }

        if (Character.isHighSurrogate(
                text.charAt(offset - 1)
        ) && Character.isLowSurrogate(
                text.charAt(offset)
        )) {
            throw new IllegalArgumentException(
                    "Segment boundary splits a surrogate pair"
            );
        }
    }
}