package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.model.style.Color;
import vn.fisca.pdfmaker.text.GlyphRun;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextProcessingResult;

import java.util.Objects;

/**
 * Shaped logical inline text together with paragraph source position,
 * BiDi embedding level and drawing colour.
 *
 * <p>Source offsets refer to the complete hard-line source string. Glyph
 * cluster offsets remain local to the contained {@link GlyphRun}.</p>
 *
 * @param sourceStart inclusive hard-line UTF-16 source offset
 * @param sourceEnd exclusive hard-line UTF-16 source offset
 * @param embeddingLevel resolved Unicode BiDi embedding level
 * @param textProcessingResult output produced by the text pipeline
 * @param color resolved text colour
 */
public record InlineTextRun(
        int sourceStart,
        int sourceEnd,
        int embeddingLevel,
        TextProcessingResult textProcessingResult,
        Color color
) implements InlineLayoutItem {

    public InlineTextRun {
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
                textProcessingResult,
                "textProcessingResult must not be null"
        );

        Objects.requireNonNull(
                color,
                "color must not be null"
        );

        GlyphRun glyphRun =
                textProcessingResult.glyphRun();

        if (glyphRun.sourceText().length()
                != sourceEnd - sourceStart) {
            throw new IllegalArgumentException(
                    "Source range must match glyph-run source length"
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
    }

    /**
     * Compatibility constructor for existing LTR/RTL test fixtures.
     *
     * @param textProcessingResult processed text
     * @param color text colour
     */
    public InlineTextRun(
            TextProcessingResult textProcessingResult,
            Color color
    ) {
        this(
                0,
                sourceLength(textProcessingResult),
                inferredEmbeddingLevel(
                        textProcessingResult
                ),
                textProcessingResult,
                color
        );
    }

    private static int sourceLength(
            TextProcessingResult result
    ) {
        Objects.requireNonNull(
                result,
                "textProcessingResult must not be null"
        );

        return result.glyphRun()
                .sourceText()
                .length();
    }

    private static int inferredEmbeddingLevel(
            TextProcessingResult result
    ) {
        Objects.requireNonNull(
                result,
                "textProcessingResult must not be null"
        );

        return result.glyphRun()
                .direction()
                == TextDirection.LEFT_TO_RIGHT
                ? 0
                : 1;
    }
}