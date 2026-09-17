package vn.fisca.pdfmaker.api;

/**
 * Immutable options controlling rendering behaviour.
 *
 * <p>This class deliberately uses a builder rather than exposing a public
 * multi-argument constructor so that additional rendering options can be
 * introduced later without changing existing call sites.</p>
 */
public final class RenderOptions {

    private static final RenderOptions DEFAULTS =
            new RenderOptions(false);

    private final boolean failOnWarnings;

    private RenderOptions(boolean failOnWarnings) {
        this.failOnWarnings = failOnWarnings;
    }

    /**
     * Returns the default rendering options.
     *
     * @return immutable default options
     */
    public static RenderOptions defaults() {
        return DEFAULTS;
    }

    /**
     * Creates a new options builder.
     *
     * @return builder
     */
    public static Builder builder() {
        return new Builder();
    }

    /**
     * Determines whether rendering should fail when a warning is produced.
     *
     * @return {@code true} when warnings should be treated as failures
     */
    public boolean failOnWarnings() {
        return failOnWarnings;
    }

    /**
     * Builder for {@link RenderOptions}.
     */
    public static final class Builder {

        private boolean failOnWarnings;

        private Builder() {
        }

        /**
         * Configures whether warnings should cause rendering to fail.
         *
         * @param failOnWarnings {@code true} to treat warnings as failures
         * @return this builder
         */
        public Builder failOnWarnings(boolean failOnWarnings) {
            this.failOnWarnings = failOnWarnings;
            return this;
        }

        /**
         * Builds immutable render options.
         *
         * @return render options
         */
        public RenderOptions build() {
            return new RenderOptions(failOnWarnings);
        }
    }
}