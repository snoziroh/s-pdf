package vn.fisca.pdfmaker.api;

/**
 * Immutable request describing a document rendering operation.
 */
public final class RenderRequest {

    private final InputDocument inputDocument;
    private final DocumentFormat documentFormat;
    private final OutputFormat outputFormat;
    private final RenderOptions options;

    private RenderRequest(Builder builder) {
        this.inputDocument = builder.inputDocument;
        this.documentFormat = builder.documentFormat;
        this.outputFormat = builder.outputFormat;
        this.options = builder.options;
    }

    /**
     * Creates a builder for an input document.
     *
     * <p>The builder defaults to automatic input format detection, PDF output
     * and {@link RenderOptions#defaults()}.</p>
     *
     * @param inputDocument input document
     * @return request builder
     */
    public static Builder builder(InputDocument inputDocument) {
        if (inputDocument == null) {
            throw new IllegalArgumentException(
                    "inputDocument must not be null"
            );
        }

        return new Builder(inputDocument);
    }

    /**
     * Returns the input document.
     *
     * @return input document
     */
    public InputDocument inputDocument() {
        return inputDocument;
    }

    /**
     * Returns the requested input format or {@link DocumentFormat#AUTO}.
     *
     * @return requested input format
     */
    public DocumentFormat documentFormat() {
        return documentFormat;
    }

    /**
     * Returns the requested output format.
     *
     * @return output format
     */
    public OutputFormat outputFormat() {
        return outputFormat;
    }

    /**
     * Returns rendering options.
     *
     * @return rendering options
     */
    public RenderOptions options() {
        return options;
    }

    /**
     * Builder for {@link RenderRequest}.
     */
    public static final class Builder {

        private final InputDocument inputDocument;

        private DocumentFormat documentFormat = DocumentFormat.AUTO;
        private OutputFormat outputFormat = OutputFormat.PDF;
        private RenderOptions options = RenderOptions.defaults();

        private Builder(InputDocument inputDocument) {
            this.inputDocument = inputDocument;
        }

        /**
         * Sets the expected document format.
         *
         * <p>{@link DocumentFormat#AUTO} requests automatic detection.</p>
         *
         * @param documentFormat requested document format
         * @return this builder
         */
        public Builder documentFormat(DocumentFormat documentFormat) {
            if (documentFormat == null) {
                throw new IllegalArgumentException(
                        "documentFormat must not be null"
                );
            }

            this.documentFormat = documentFormat;
            return this;
        }

        /**
         * Sets the desired output format.
         *
         * @param outputFormat desired output format
         * @return this builder
         */
        public Builder outputFormat(OutputFormat outputFormat) {
            if (outputFormat == null) {
                throw new IllegalArgumentException(
                        "outputFormat must not be null"
                );
            }

            this.outputFormat = outputFormat;
            return this;
        }

        /**
         * Sets rendering options.
         *
         * @param options rendering options
         * @return this builder
         */
        public Builder options(RenderOptions options) {
            if (options == null) {
                throw new IllegalArgumentException(
                        "options must not be null"
                );
            }

            this.options = options;
            return this;
        }

        /**
         * Builds an immutable rendering request.
         *
         * @return rendering request
         */
        public RenderRequest build() {
            return new RenderRequest(this);
        }
    }
}