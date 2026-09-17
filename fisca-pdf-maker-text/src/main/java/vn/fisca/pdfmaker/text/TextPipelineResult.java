package vn.fisca.pdfmaker.text;

import java.util.List;
import java.util.Objects;

/**
 * Immutable processed paragraph text.
 *
 * <p>Runs remain in logical source order. Line layout must split logical
 * lines first and perform visual reordering per line using their embedding
 * levels.</p>
 *
 * @param sourceText original paragraph text
 * @param baseDirection resolved paragraph base direction
 * @param logicalRuns shaped runs in source order
 * @param boundaryAnalysis grapheme and line-break boundaries
 */
public record TextPipelineResult(
        String sourceText,
        TextDirection baseDirection,
        List<ProcessedTextRun> logicalRuns,
        TextBoundaryAnalysis boundaryAnalysis
) {

    public TextPipelineResult {
        Objects.requireNonNull(
                sourceText,
                "sourceText must not be null"
        );

        Objects.requireNonNull(
                baseDirection,
                "baseDirection must not be null"
        );

        Objects.requireNonNull(
                logicalRuns,
                "logicalRuns must not be null"
        );

        Objects.requireNonNull(
                boundaryAnalysis,
                "boundaryAnalysis must not be null"
        );

        if (logicalRuns.stream()
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "logicalRuns must not contain null"
            );
        }

        logicalRuns = List.copyOf(logicalRuns);

        validateCoverage(
                sourceText,
                logicalRuns
        );
    }

    private static void validateCoverage(
            String sourceText,
            List<ProcessedTextRun> runs
    ) {
        if (sourceText.isEmpty()) {
            if (!runs.isEmpty()) {
                throw new IllegalArgumentException(
                        "Empty sourceText must not contain runs"
                );
            }

            return;
        }

        if (runs.isEmpty()) {
            throw new IllegalArgumentException(
                    "Non-empty sourceText must contain runs"
            );
        }

        int expectedStart = 0;

        for (ProcessedTextRun run : runs) {
            if (run.sourceStart()
                    != expectedStart) {
                throw new IllegalArgumentException(
                        "logicalRuns must be contiguous and ordered"
                );
            }

            if (run.sourceEnd()
                    > sourceText.length()) {
                throw new IllegalArgumentException(
                        "Processed run exceeds sourceText length"
                );
            }

            String expectedText =
                    sourceText.substring(
                            run.sourceStart(),
                            run.sourceEnd()
                    );

            if (!run.processingResult()
                    .glyphRun()
                    .sourceText()
                    .equals(expectedText)) {
                throw new IllegalArgumentException(
                        "Processed run contains different source text"
                );
            }

            expectedStart = run.sourceEnd();
        }

        if (expectedStart != sourceText.length()) {
            throw new IllegalArgumentException(
                    "logicalRuns must cover complete sourceText"
            );
        }
    }
}