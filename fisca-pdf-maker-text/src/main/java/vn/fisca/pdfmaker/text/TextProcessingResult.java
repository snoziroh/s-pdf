package vn.fisca.pdfmaker.text;

import java.util.Objects;

/**
 * Result of shaping and measuring one text run.
 *
 * @param glyphRun shaped glyph run
 * @param measurement measured run geometry
 */
public record TextProcessingResult(
        GlyphRun glyphRun,
        TextMeasurement measurement
) {

    public TextProcessingResult {
        Objects.requireNonNull(
                glyphRun,
                "glyphRun must not be null"
        );

        Objects.requireNonNull(
                measurement,
                "measurement must not be null"
        );
    }
}