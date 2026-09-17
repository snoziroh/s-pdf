package vn.fisca.pdfmaker.text;

/**
 * Analyses Unicode paragraph text before font fallback and shaping.
 */
public interface TextAnalyzer {

    /**
     * Resolves paragraph direction, BiDi runs and script runs.
     *
     * @param text paragraph source text
     * @param paragraphDirection base-direction policy
     * @param language paragraph language hint
     * @return immutable Unicode analysis
     * @throws TextProcessingException when analysis fails
     */
    TextAnalysisResult analyze(
            String text,
            ParagraphDirection paragraphDirection,
            LanguageTag language
    ) throws TextProcessingException;
}