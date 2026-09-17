package vn.fisca.pdfmaker.text;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class IcuUnicodeAnalysisTest {

    private final TextAnalyzer textAnalyzer =
            new IcuTextAnalyzer();

    private final TextBoundaryAnalyzer boundaryAnalyzer =
            new IcuTextBoundaryAnalyzer();

    @Test
    void analyzesMixedDirectionParagraph() throws Exception {
        String text = "abc אבג";

        TextAnalysisResult result =
                textAnalyzer.analyze(
                        text,
                        ParagraphDirection.AUTO,
                        new LanguageTag("en")
                );

        assertThat(result.sourceText())
                .isEqualTo(text);

        assertThat(result.baseDirection())
                .isEqualTo(
                        TextDirection.LEFT_TO_RIGHT
                );

        assertThat(result.logicalSegments())
                .isNotEmpty();

        assertThat(result.logicalSegments())
                .anyMatch(segment ->
                        segment.direction()
                                == TextDirection.LEFT_TO_RIGHT
                );

        assertThat(result.logicalSegments())
                .anyMatch(segment ->
                        segment.direction()
                                == TextDirection.RIGHT_TO_LEFT
                );

        assertThat(result.logicalSegments()
                .getFirst()
                .sourceStart())
                .isZero();

        assertThat(result.logicalSegments()
                .getLast()
                .sourceEnd())
                .isEqualTo(text.length());
    }

    @Test
    void neverSplitsSurrogatePairs() throws Exception {
        String text = "A\u0301😀 العربية";

        TextAnalysisResult result =
                textAnalyzer.analyze(
                        text,
                        ParagraphDirection.AUTO,
                        LanguageTag.UNDETERMINED
                );

        for (TextSegment segment
                : result.logicalSegments()) {
            assertCodePointBoundary(
                    text,
                    segment.sourceStart()
            );

            assertCodePointBoundary(
                    text,
                    segment.sourceEnd()
            );
        }
    }

    @Test
    void keepsEmojiFamilyAsOneGrapheme()
            throws Exception {
        String familyEmoji =
                "👨‍👩‍👧‍👦";

        TextBoundaryAnalysis result =
                boundaryAnalyzer.analyze(
                        familyEmoji,
                        LanguageTag.UNDETERMINED
                );

        assertThat(result.graphemeBoundaries())
                .containsExactly(
                        0,
                        familyEmoji.length()
                );
    }

    @Test
    void findsUnicodeLineBreakOpportunities()
            throws Exception {
        String text = "hello world";

        TextBoundaryAnalysis result =
                boundaryAnalyzer.analyze(
                        text,
                        new LanguageTag("en")
                );

        assertThat(result.lineBreaks())
                .extracting(
                        LineBreakOpportunity::sourceOffset
                )
                .contains(
                        6,
                        text.length()
                );
    }

    @Test
    void classifiesParagraphSeparatorAsMandatory()
            throws Exception {
        String text = "first\nsecond";

        TextBoundaryAnalysis result =
                boundaryAnalyzer.analyze(
                        text,
                        new LanguageTag("en")
                );

        assertThat(result.lineBreaks())
                .contains(
                        new LineBreakOpportunity(
                                6,
                                LineBreakKind.MANDATORY
                        )
                );
    }

    @Test
    void emptyTextHasStableAnalysis()
            throws Exception {
        TextAnalysisResult result =
                textAnalyzer.analyze(
                        "",
                        ParagraphDirection.RIGHT_TO_LEFT,
                        LanguageTag.UNDETERMINED
                );

        TextBoundaryAnalysis boundaries =
                boundaryAnalyzer.analyze(
                        "",
                        LanguageTag.UNDETERMINED
                );

        assertThat(result.baseDirection())
                .isEqualTo(
                        TextDirection.RIGHT_TO_LEFT
                );

        assertThat(result.logicalSegments())
                .isEmpty();

        assertThat(result.visualSegments())
                .isEmpty();

        assertThat(boundaries.graphemeBoundaries())
                .containsExactly(0);

        assertThat(boundaries.lineBreaks())
                .isEmpty();
    }

    private static void assertCodePointBoundary(
            String text,
            int offset
    ) {
        if (offset <= 0 || offset >= text.length()) {
            return;
        }

        assertThat(
                Character.isHighSurrogate(
                        text.charAt(offset - 1)
                )
                        && Character.isLowSurrogate(
                        text.charAt(offset)
                )
        ).isFalse();
    }
}