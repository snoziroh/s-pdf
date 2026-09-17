package vn.fisca.pdfmaker.text;

import com.ibm.icu.lang.UScript;
import com.ibm.icu.text.Bidi;
import com.ibm.icu.text.BidiRun;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;

/**
 * ICU-backed implementation of Unicode BiDi and script analysis.
 *
 * <p>The result remains library-owned and does not expose ICU types.</p>
 */
public final class IcuTextAnalyzer
        implements TextAnalyzer {

    @Override
    public TextAnalysisResult analyze(
            String text,
            ParagraphDirection paragraphDirection,
            LanguageTag language
    ) throws TextProcessingException {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        Objects.requireNonNull(
                paragraphDirection,
                "paragraphDirection must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        try {
            if (text.isEmpty()) {
                return new TextAnalysisResult(
                        text,
                        emptyBaseDirection(
                                paragraphDirection
                        ),
                        List.of(),
                        List.of()
                );
            }

            Bidi bidi = new Bidi(
                    text,
                    bidiFlag(paragraphDirection)
            );

            List<TextSegment> visualSegments =
                    createVisualSegments(
                            text,
                            bidi,
                            language
                    );

            List<TextSegment> logicalSegments =
                    new ArrayList<>(visualSegments);

            logicalSegments.sort(
                    Comparator.comparingInt(
                            TextSegment::sourceStart
                    )
            );

            TextDirection baseDirection =
                    bidi.baseIsLeftToRight()
                            ? TextDirection.LEFT_TO_RIGHT
                            : TextDirection.RIGHT_TO_LEFT;

            return new TextAnalysisResult(
                    text,
                    baseDirection,
                    logicalSegments,
                    visualSegments
            );
        } catch (IllegalArgumentException
                 | IllegalStateException exception) {
            throw new TextProcessingException(
                    "Unable to analyse Unicode paragraph",
                    exception
            );
        }
    }

    private static List<TextSegment> createVisualSegments(
            String text,
            Bidi bidi,
            LanguageTag language
    ) {
        List<TextSegment> result =
                new ArrayList<>();

        int runCount = bidi.countRuns();

        for (int runIndex = 0;
             runIndex < runCount;
             runIndex++) {
            BidiRun run =
                    bidi.getVisualRun(runIndex);

            int level =
                    run.getEmbeddingLevel();

            List<TextSegment> runSegments =
                    createScriptSegments(
                            text,
                            run.getStart(),
                            run.getLimit(),
                            level,
                            language
                    );

            if ((level & 1) != 0) {
                for (int index =
                     runSegments.size() - 1;
                     index >= 0;
                     index--) {
                    result.add(
                            runSegments.get(index)
                    );
                }
            } else {
                result.addAll(runSegments);
            }
        }

        return List.copyOf(result);
    }

    private static List<TextSegment> createScriptSegments(
            String text,
            int start,
            int end,
            int embeddingLevel,
            LanguageTag language
    ) {
        List<CodePointUnit> units =
                collectCodePoints(
                        text,
                        start,
                        end
                );

        resolveWeakScripts(units);

        List<TextSegment> segments =
                new ArrayList<>();

        int segmentStart =
                units.getFirst().start();

        int currentScript =
                units.getFirst().script();

        for (int index = 1;
             index < units.size();
             index++) {
            CodePointUnit unit =
                    units.get(index);

            if (unit.script() == currentScript) {
                continue;
            }

            segments.add(
                    createSegment(
                            segmentStart,
                            unit.start(),
                            embeddingLevel,
                            currentScript,
                            language
                    )
            );

            segmentStart = unit.start();
            currentScript = unit.script();
        }

        segments.add(
                createSegment(
                        segmentStart,
                        end,
                        embeddingLevel,
                        currentScript,
                        language
                )
        );

        return List.copyOf(segments);
    }

    private static List<CodePointUnit> collectCodePoints(
            String text,
            int start,
            int end
    ) {
        List<CodePointUnit> units =
                new ArrayList<>();

        int offset = start;

        while (offset < end) {
            int codePoint =
                    text.codePointAt(offset);

            int next =
                    offset
                            + Character.charCount(
                            codePoint
                    );

            units.add(
                    new CodePointUnit(
                            offset,
                            next,
                            UScript.getScript(codePoint)
                    )
            );

            offset = next;
        }

        return units;
    }

    private static void resolveWeakScripts(
            List<CodePointUnit> units
    ) {
        for (int index = 0;
             index < units.size();
             index++) {
            CodePointUnit unit =
                    units.get(index);

            if (!isWeakScript(unit.script())) {
                continue;
            }

            int resolved =
                    previousStrongScript(
                            units,
                            index
                    );

            if (resolved < 0) {
                resolved =
                        nextStrongScript(
                                units,
                                index
                        );
            }

            if (resolved < 0) {
                resolved = UScript.COMMON;
            }

            units.set(
                    index,
                    new CodePointUnit(
                            unit.start(),
                            unit.end(),
                            resolved
                    )
            );
        }
    }

    private static int previousStrongScript(
            List<CodePointUnit> units,
            int index
    ) {
        for (int candidate = index - 1;
             candidate >= 0;
             candidate--) {
            int script =
                    units.get(candidate)
                            .script();

            if (!isWeakScript(script)) {
                return script;
            }
        }

        return -1;
    }

    private static int nextStrongScript(
            List<CodePointUnit> units,
            int index
    ) {
        for (int candidate = index + 1;
             candidate < units.size();
             candidate++) {
            int script =
                    units.get(candidate)
                            .script();

            if (!isWeakScript(script)) {
                return script;
            }
        }

        return -1;
    }

    private static boolean isWeakScript(
            int script
    ) {
        return script == UScript.COMMON
                || script == UScript.INHERITED
                || script == UScript.UNKNOWN;
    }

    private static TextSegment createSegment(
            int start,
            int end,
            int embeddingLevel,
            int script,
            LanguageTag language
    ) {
        TextDirection direction =
                (embeddingLevel & 1) == 0
                        ? TextDirection.LEFT_TO_RIGHT
                        : TextDirection.RIGHT_TO_LEFT;

        return new TextSegment(
                start,
                end,
                direction,
                new TextScript(
                        UScript.getShortName(script)
                ),
                language,
                embeddingLevel
        );
    }

    private static int bidiFlag(
            ParagraphDirection direction
    ) {
        return switch (direction) {
            case AUTO ->
                    Bidi.DIRECTION_DEFAULT_LEFT_TO_RIGHT;

            case LEFT_TO_RIGHT ->
                    Bidi.DIRECTION_LEFT_TO_RIGHT;

            case RIGHT_TO_LEFT ->
                    Bidi.DIRECTION_RIGHT_TO_LEFT;
        };
    }

    private static TextDirection emptyBaseDirection(
            ParagraphDirection direction
    ) {
        return direction
                == ParagraphDirection.RIGHT_TO_LEFT
                ? TextDirection.RIGHT_TO_LEFT
                : TextDirection.LEFT_TO_RIGHT;
    }

    private record CodePointUnit(
            int start,
            int end,
            int script
    ) {
    }
}