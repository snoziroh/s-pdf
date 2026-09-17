package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.model.style.FontStyle;

import java.util.Objects;

/**
 * One font-style and language span in paragraph source text.
 *
 * <p>Offsets use Java UTF-16 indices. Spans supplied to one pipeline
 * request must be contiguous, non-overlapping and cover the complete
 * source text.</p>
 *
 * @param sourceStart inclusive UTF-16 source offset
 * @param sourceEnd exclusive UTF-16 source offset
 * @param fontStyle resolved font style
 * @param language shaping language hint
 */
public record TextStyleSpan(
        int sourceStart,
        int sourceEnd,
        FontStyle fontStyle,
        LanguageTag language
) {

    public TextStyleSpan {
        if (sourceStart < 0) {
            throw new IllegalArgumentException(
                    "sourceStart must not be negative"
            );
        }

        if (sourceEnd <= sourceStart) {
            throw new IllegalArgumentException(
                    "sourceEnd must be greater than sourceStart"
            );
        }

        Objects.requireNonNull(
                fontStyle,
                "fontStyle must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        if (!fontStyle.fontSize().isPositive()) {
            throw new IllegalArgumentException(
                    "fontStyle font size must be greater than zero"
            );
        }
    }

    /**
     * Determines whether this span contains a source range.
     *
     * @param start inclusive range start
     * @param end exclusive range end
     * @return {@code true} when the range is inside this span
     */
    public boolean contains(
            int start,
            int end
    ) {
        return start >= sourceStart
                && end <= sourceEnd
                && start < end;
    }
}