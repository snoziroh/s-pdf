package vn.fisca.pdfmaker.text;

import java.util.Objects;

/**
 * One directional and script-homogeneous Unicode source segment.
 *
 * <p>Offsets use Java UTF-16 indices into the original paragraph. Segment
 * ranges never split a Unicode code point.</p>
 *
 * @param sourceStart inclusive UTF-16 source offset
 * @param sourceEnd exclusive UTF-16 source offset
 * @param direction resolved segment direction
 * @param script resolved ISO 15924 script
 * @param language language hint
 * @param embeddingLevel resolved Unicode BiDi embedding level
 */
public record TextSegment(
        int sourceStart,
        int sourceEnd,
        TextDirection direction,
        TextScript script,
        LanguageTag language,
        int embeddingLevel
) {

    public TextSegment {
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
                direction,
                "direction must not be null"
        );

        Objects.requireNonNull(
                script,
                "script must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        if (embeddingLevel < 0) {
            throw new IllegalArgumentException(
                    "embeddingLevel must not be negative"
            );
        }

        TextDirection levelDirection =
                (embeddingLevel & 1) == 0
                        ? TextDirection.LEFT_TO_RIGHT
                        : TextDirection.RIGHT_TO_LEFT;

        if (direction != levelDirection) {
            throw new IllegalArgumentException(
                    "direction must agree with embeddingLevel"
            );
        }
    }

    /**
     * Extracts this segment from its original source paragraph.
     *
     * @param sourceText original paragraph text
     * @return source substring represented by this segment
     */
    public String extractFrom(
            String sourceText
    ) {
        Objects.requireNonNull(
                sourceText,
                "sourceText must not be null"
        );

        if (sourceEnd > sourceText.length()) {
            throw new IllegalArgumentException(
                    "Segment exceeds source text length"
            );
        }

        return sourceText.substring(
                sourceStart,
                sourceEnd
        );
    }
}