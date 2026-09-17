package vn.fisca.pdfmaker.text;

import java.util.List;
import java.util.Objects;

/**
 * Immutable request for paragraph-level Unicode and shaping processing.
 *
 * @param sourceText complete hard-line source text
 * @param paragraphDirection paragraph base-direction policy
 * @param styleSpans contiguous resolved text styles
 */
public record TextPipelineRequest(
        String sourceText,
        ParagraphDirection paragraphDirection,
        List<TextStyleSpan> styleSpans
) {

    public TextPipelineRequest {
        Objects.requireNonNull(
                sourceText,
                "sourceText must not be null"
        );

        Objects.requireNonNull(
                paragraphDirection,
                "paragraphDirection must not be null"
        );

        Objects.requireNonNull(
                styleSpans,
                "styleSpans must not be null"
        );

        if (styleSpans.stream()
                .anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "styleSpans must not contain null"
            );
        }

        styleSpans = List.copyOf(styleSpans);

        validateCoverage(
                sourceText,
                styleSpans
        );
    }

    private static void validateCoverage(
            String sourceText,
            List<TextStyleSpan> spans
    ) {
        if (sourceText.isEmpty()) {
            if (!spans.isEmpty()) {
                throw new IllegalArgumentException(
                        "Empty sourceText must not have style spans"
                );
            }

            return;
        }

        if (spans.isEmpty()) {
            throw new IllegalArgumentException(
                    "Non-empty sourceText requires style spans"
            );
        }

        int expectedStart = 0;

        for (TextStyleSpan span : spans) {
            if (span.sourceStart() != expectedStart) {
                throw new IllegalArgumentException(
                        "styleSpans must be contiguous and ordered"
                );
            }

            if (span.sourceEnd()
                    > sourceText.length()) {
                throw new IllegalArgumentException(
                        "Style span exceeds sourceText length"
                );
            }

            validateCodePointBoundary(
                    sourceText,
                    span.sourceStart()
            );

            validateCodePointBoundary(
                    sourceText,
                    span.sourceEnd()
            );

            expectedStart = span.sourceEnd();
        }

        if (expectedStart != sourceText.length()) {
            throw new IllegalArgumentException(
                    "styleSpans must cover complete sourceText"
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
                    "Style boundary splits a surrogate pair"
            );
        }
    }
}