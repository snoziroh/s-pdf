package vn.fisca.pdfmaker.api;

/**
 * Metadata describing the completed rendering operation.
 *
 * @param inputFormat resolved input document format
 * @param outputFormat generated output format
 * @param pageCount number of generated pages
 */
public record RenderMetadata(
        DocumentFormat inputFormat,
        OutputFormat outputFormat,
        int pageCount
) {

    /**
     * Creates render metadata.
     */
    public RenderMetadata {
        if (inputFormat == null) {
            throw new IllegalArgumentException(
                    "inputFormat must not be null"
            );
        }

        if (inputFormat == DocumentFormat.AUTO) {
            throw new IllegalArgumentException(
                    "inputFormat must be resolved and cannot be AUTO"
            );
        }

        if (outputFormat == null) {
            throw new IllegalArgumentException(
                    "outputFormat must not be null"
            );
        }

        if (pageCount < 0) {
            throw new IllegalArgumentException(
                    "pageCount must not be negative"
            );
        }
    }
}