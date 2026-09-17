package vn.fisca.pdfmaker.text;

import java.util.Objects;

/**
 * One shaped logical source run.
 *
 * <p>The source offsets refer to the complete paragraph text, while glyph
 * cluster offsets inside {@link GlyphRun} refer to the run-local source
 * string.</p>
 *
 * @param sourceStart inclusive paragraph UTF-16 offset
 * @param sourceEnd exclusive paragraph UTF-16 offset
 * @param embeddingLevel resolved Unicode BiDi embedding level
 * @param styleSpan source style span
 * @param processingResult shaped and measured text
 */
public record ProcessedTextRun(
        int sourceStart,
        int sourceEnd,
        int embeddingLevel,
        TextStyleSpan styleSpan,
        TextProcessingResult processingResult
) {

    public ProcessedTextRun {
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

        if (embeddingLevel < 0) {
            throw new IllegalArgumentException(
                    "embeddingLevel must not be negative"
            );
        }

        Objects.requireNonNull(
                styleSpan,
                "styleSpan must not be null"
        );

        Objects.requireNonNull(
                processingResult,
                "processingResult must not be null"
        );

        if (!styleSpan.contains(
                sourceStart,
                sourceEnd
        )) {
            throw new IllegalArgumentException(
                    "Processed run must be contained by styleSpan"
            );
        }

        GlyphRun glyphRun =
                processingResult.glyphRun();

        if (glyphRun.sourceText().length()
                != sourceEnd - sourceStart) {
            throw new IllegalArgumentException(
                    "Glyph-run source length must match source range"
            );
        }

        TextDirection expectedDirection =
                (embeddingLevel & 1) == 0
                        ? TextDirection.LEFT_TO_RIGHT
                        : TextDirection.RIGHT_TO_LEFT;

        if (glyphRun.direction()
                != expectedDirection) {
            throw new IllegalArgumentException(
                    "Glyph-run direction must agree with embeddingLevel"
            );
        }

        if (!glyphRun.fontSize().equals(
                styleSpan.fontStyle()
                        .fontSize()
        )) {
            throw new IllegalArgumentException(
                    "Glyph-run font size must match styleSpan"
            );
        }
    }

    /**
     * Returns the resolved run direction.
     *
     * @return left-to-right or right-to-left
     */
    public TextDirection direction() {
        return processingResult
                .glyphRun()
                .direction();
    }
}