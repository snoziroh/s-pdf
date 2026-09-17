package vn.fisca.pdfmaker.text;

import com.ibm.icu.text.BreakIterator;
import com.ibm.icu.util.ULocale;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * ICU-backed grapheme and line-boundary analyser.
 */
public final class IcuTextBoundaryAnalyzer
        implements TextBoundaryAnalyzer {

    @Override
    public TextBoundaryAnalysis analyze(
            String text,
            LanguageTag language
    ) throws TextProcessingException {
        Objects.requireNonNull(
                text,
                "text must not be null"
        );

        Objects.requireNonNull(
                language,
                "language must not be null"
        );

        try {
            ULocale locale =
                    ULocale.forLanguageTag(
                            language.value()
                    );

            return new TextBoundaryAnalysis(
                    graphemeBoundaries(
                            text,
                            locale
                    ),
                    lineBreaks(
                            text,
                            locale
                    )
            );
        } catch (IllegalArgumentException
                 | IllegalStateException exception) {
            throw new TextProcessingException(
                    "Unable to analyse Unicode boundaries",
                    exception
            );
        }
    }

    private static List<Integer> graphemeBoundaries(
            String text,
            ULocale locale
    ) {
        BreakIterator iterator =
                BreakIterator.getCharacterInstance(
                        locale
                );

        iterator.setText(text);

        List<Integer> boundaries =
                new ArrayList<>();

        for (int boundary = iterator.first();
             boundary != BreakIterator.DONE;
             boundary = iterator.next()) {
            boundaries.add(boundary);
        }

        return List.copyOf(boundaries);
    }

    private static List<LineBreakOpportunity> lineBreaks(
            String text,
            ULocale locale
    ) {
        if (text.isEmpty()) {
            return List.of();
        }

        BreakIterator iterator =
                BreakIterator.getLineInstance(
                        locale
                );

        iterator.setText(text);

        List<LineBreakOpportunity> opportunities =
                new ArrayList<>();

        iterator.first();

        for (int boundary = iterator.next();
             boundary != BreakIterator.DONE;
             boundary = iterator.next()) {
            opportunities.add(
                    new LineBreakOpportunity(
                            boundary,
                            isMandatoryBoundary(
                                    text,
                                    boundary
                            )
                                    ? LineBreakKind.MANDATORY
                                    : LineBreakKind.ALLOWED
                    )
            );
        }

        return List.copyOf(opportunities);
    }

    private static boolean isMandatoryBoundary(
            String text,
            int boundary
    ) {
        if (boundary <= 0) {
            return false;
        }

        int codePoint =
                text.codePointBefore(boundary);

        return codePoint == '\n'
                || codePoint == '\r'
                || codePoint == 0x0085
                || codePoint == 0x2028
                || codePoint == 0x2029;
    }
}