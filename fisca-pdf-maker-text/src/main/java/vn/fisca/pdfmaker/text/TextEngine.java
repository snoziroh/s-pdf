package vn.fisca.pdfmaker.text;

/**
 * High-level text-processing service for one already-resolved directional
 * text run.
 */
public interface TextEngine {

    /**
     * Shapes and measures one text run.
     *
     * @param request shaping request
     * @return shaped and measured result
     * @throws TextProcessingException when text processing fails
     */
    TextProcessingResult process(
            ShapingRequest request
    ) throws TextProcessingException;
}