package vn.fisca.pdfmaker.layout.flow;

import vn.fisca.pdfmaker.model.geometry.LayoutUnit;
import vn.fisca.pdfmaker.text.TextDirection;
import vn.fisca.pdfmaker.text.TextMeasurement;

import java.util.List;
import java.util.Objects;

/**
 * One visual line containing one or more reordered shaped run portions.
 *
 * @param runs shaped portions in visual left-to-right placement order
 * @param advance natural horizontal line advance
 * @param baseDirection resolved paragraph base direction
 * @param paragraphFinalLine whether this is the final paragraph line
 */
public record ShapedLine(
        List<ShapedLineRun> runs,
        LayoutUnit advance,
        TextDirection baseDirection,
        boolean paragraphFinalLine
) {

    public ShapedLine {
        Objects.requireNonNull(
                runs,
                "runs must not be null"
        );

        Objects.requireNonNull(
                advance,
                "advance must not be null"
        );

        Objects.requireNonNull(
                baseDirection,
                "baseDirection must not be null"
        );

        if (runs.isEmpty()) {
            throw new IllegalArgumentException(
                    "runs must not be empty"
            );
        }

        if (runs.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException(
                    "runs must not contain null values"
            );
        }

        if (advance.isNegative()) {
            throw new IllegalArgumentException(
                    "advance must not be negative"
            );
        }

        runs = List.copyOf(runs);

        LayoutUnit calculatedAdvance =
                LayoutUnit.ZERO;

        for (ShapedLineRun run : runs) {
            calculatedAdvance =
                    calculatedAdvance.plus(
                            run.advance()
                    );
        }

        if (!advance.equals(calculatedAdvance)) {
            throw new IllegalArgumentException(
                    "advance must equal the sum of run advances"
            );
        }
    }

    /**
     * Compatibility constructor for existing LTR fixtures.
     *
     * @param runs visual line runs
     * @param advance natural line advance
     */
    public ShapedLine(
            List<ShapedLineRun> runs,
            LayoutUnit advance
    ) {
        this(
                runs,
                advance,
                TextDirection.LEFT_TO_RIGHT,
                false
        );
    }

    /**
     * Returns a copy marked as the final paragraph line.
     *
     * @return final-line copy
     */
    public ShapedLine asParagraphFinalLine() {
        if (paragraphFinalLine) {
            return this;
        }

        return new ShapedLine(
                runs,
                advance,
                baseDirection,
                true
        );
    }

    /**
     * Returns the greatest run ascender on this line.
     *
     * @return line ascender
     */
    public LayoutUnit ascender() {
        LayoutUnit maximum =
                LayoutUnit.ZERO;

        for (ShapedLineRun run : runs) {
            LayoutUnit ascender =
                    measurement(run).ascender();

            if (ascender.compareTo(maximum) > 0) {
                maximum = ascender;
            }
        }

        return maximum;
    }

    /**
     * Returns the greatest natural line height of all runs.
     *
     * @return natural line height
     */
    public LayoutUnit naturalLineHeight() {
        LayoutUnit maximum =
                LayoutUnit.ZERO;

        for (ShapedLineRun run : runs) {
            LayoutUnit lineHeight =
                    measurement(run).lineHeight();

            if (lineHeight.compareTo(maximum) > 0) {
                maximum = lineHeight;
            }
        }

        return maximum;
    }

    private static TextMeasurement measurement(
            ShapedLineRun run
    ) {
        return run.sourceRun()
                .textProcessingResult()
                .measurement();
    }
}