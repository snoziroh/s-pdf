package vn.fisca.pdfmaker.api;

import java.util.Arrays;
import java.util.List;

/**
 * Immutable result of a completed rendering operation.
 *
 * <p>Output bytes are defensively copied on construction and access.</p>
 */
public final class RenderResult {

    private final byte[] output;
    private final OutputFormat outputFormat;
    private final RenderMetadata metadata;
    private final List<RenderWarning> warnings;

    /**
     * Creates a rendering result.
     *
     * @param output generated output bytes
     * @param outputFormat generated output format
     * @param metadata rendering metadata
     * @param warnings non-fatal rendering warnings
     */
    public RenderResult(
            byte[] output,
            OutputFormat outputFormat,
            RenderMetadata metadata,
            List<RenderWarning> warnings
    ) {
        if (output == null) {
            throw new IllegalArgumentException("output must not be null");
        }

        if (output.length == 0) {
            throw new IllegalArgumentException("output must not be empty");
        }

        if (outputFormat == null) {
            throw new IllegalArgumentException(
                    "outputFormat must not be null"
            );
        }

        if (metadata == null) {
            throw new IllegalArgumentException(
                    "metadata must not be null"
            );
        }

        if (metadata.outputFormat() != outputFormat) {
            throw new IllegalArgumentException(
                    "metadata output format must match result output format"
            );
        }

        if (warnings == null) {
            throw new IllegalArgumentException(
                    "warnings must not be null"
            );
        }

        if (warnings.stream().anyMatch(warning -> warning == null)) {
            throw new IllegalArgumentException(
                    "warnings must not contain null values"
            );
        }

        this.output = Arrays.copyOf(output, output.length);
        this.outputFormat = outputFormat;
        this.metadata = metadata;
        this.warnings = List.copyOf(warnings);
    }

    /**
     * Returns a defensive copy of generated output bytes.
     *
     * @return output bytes
     */
    public byte[] output() {
        return Arrays.copyOf(output, output.length);
    }

    /**
     * Returns the output format.
     *
     * @return output format
     */
    public OutputFormat outputFormat() {
        return outputFormat;
    }

    /**
     * Returns rendering metadata.
     *
     * @return rendering metadata
     */
    public RenderMetadata metadata() {
        return metadata;
    }

    /**
     * Returns an immutable list of rendering warnings.
     *
     * @return rendering warnings
     */
    public List<RenderWarning> warnings() {
        return warnings;
    }

    /**
     * Indicates whether the rendering operation produced warnings.
     *
     * @return {@code true} when at least one warning exists
     */
    public boolean hasWarnings() {
        return !warnings.isEmpty();
    }

    /**
     * Returns output size in bytes.
     *
     * @return output byte count
     */
    public int outputSize() {
        return output.length;
    }
}