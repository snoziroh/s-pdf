package vn.fisca.pdfmaker.text;

/**
 * Locates Unicode grapheme and line-break boundaries.
 */
public interface TextBoundaryAnalyzer {

    /**
     * Analyses boundaries in one source text range.
     *
     * @param text source text
     * @param language language hint
     * @return immutable boundary analysis
     * @throws TextProcessingException when analysis fails
     */
    TextBoundaryAnalysis analyze(
            String text,
            LanguageTag language
    ) throws TextProcessingException;
}