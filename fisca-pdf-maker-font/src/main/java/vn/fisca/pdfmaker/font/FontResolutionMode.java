package vn.fisca.pdfmaker.font;

/**
 * Policy used when an explicitly requested font cannot be resolved.
 */
public enum FontResolutionMode {

    /**
     * Only explicitly requested font families may be used.
     *
     * <p>A higher-level font manager must report a font resolution
     * failure when none can be resolved.</p>
     */
    STRICT,

    /**
     * Configured fallback families may be considered after all explicitly
     * requested families have failed.
     *
     * <p>Any fallback result must remain explicitly marked as a
     * substitution.</p>
     */
    SUBSTITUTE
}