package vn.fisca.pdfmaker.text;

import java.util.Objects;

/**
 * Default composition of a text shaper and text measurer.
 */
public final class DefaultTextEngine
        implements TextEngine {

    private final TextShaper shaper;
    private final TextMeasurer measurer;

    /**
     * Creates a text engine.
     *
     * @param shaper text shaper
     * @param measurer text measurer
     */
    public DefaultTextEngine(
            TextShaper shaper,
            TextMeasurer measurer
    ) {
        this.shaper = Objects.requireNonNull(
                shaper,
                "shaper must not be null"
        );

        this.measurer =
                Objects.requireNonNull(
                        measurer,
                        "measurer must not be null"
                );
    }

    @Override
    public TextProcessingResult process(
            ShapingRequest request
    ) throws TextProcessingException {

        Objects.requireNonNull(
                request,
                "request must not be null"
        );

        GlyphRun glyphRun =
                shaper.shape(request);

        if (glyphRun == null) {
            throw new TextProcessingException(
                    "TextShaper returned null"
            );
        }

        TextMeasurement measurement =
                measurer.measure(glyphRun);

        if (measurement == null) {
            throw new TextProcessingException(
                    "TextMeasurer returned null"
            );
        }

        return new TextProcessingResult(
                glyphRun,
                measurement
        );
    }
}