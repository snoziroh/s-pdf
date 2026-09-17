package vn.fisca.pdfmaker.text;

import vn.fisca.pdfmaker.font.FontManager;

/**
 * Paragraph-level Unicode, font fallback and shaping pipeline.
 */
public interface TextPipeline {

    /**
     * Analyses, resolves and shapes one hard-line paragraph range.
     *
     * @param request styled source request
     * @param fontManager coverage-aware font manager
     * @param textEngine injected shaping and measurement engine
     * @return processed logical text runs
     * @throws TextProcessingException when processing fails
     */
    TextPipelineResult process(
            TextPipelineRequest request,
            FontManager fontManager,
            TextEngine textEngine
    ) throws TextProcessingException;
}