package vn.fisca.pdfmaker.api;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.OptionalLong;

/**
 * Immutable options controlling rendering behaviour.
 *
 * <p>This class deliberately uses a builder rather than exposing a public
 * multi-argument constructor so that additional rendering options can be
 * introduced later without changing existing call sites.</p>
 *
 * <p>Limits protect a host application that renders untrusted documents in
 * its own JVM. Input limits are checked before the document is parsed;
 * page and output limits abort rendering as soon as they are exceeded rather
 * than after the whole PDF has been built.</p>
 */
public final class RenderOptions {

    /** Default maximum number of ZIP entries in an OOXML package. */
    public static final int DEFAULT_MAX_PACKAGE_ENTRIES = 10_000;

    /** Default maximum inflated size of all entries in an OOXML package. */
    public static final long DEFAULT_MAX_UNCOMPRESSED_BYTES = 512L * 1024 * 1024;

    private static final RenderOptions DEFAULTS = builder().build();

    private final boolean failOnWarnings;
    private final Duration timeout;
    private final Long maxInputBytes;
    private final int maxPackageEntries;
    private final long maxUncompressedBytes;
    private final Long maxXmlBytes;
    private final Integer maxPages;
    private final Long maxOutputBytes;
    private final FormulaRecalculation formulaRecalculation;

    private RenderOptions(Builder builder) {
        this.failOnWarnings = builder.failOnWarnings;
        this.timeout = builder.timeout;
        this.maxInputBytes = builder.maxInputBytes;
        this.maxPackageEntries = builder.maxPackageEntries;
        this.maxUncompressedBytes = builder.maxUncompressedBytes;
        this.maxXmlBytes = builder.maxXmlBytes;
        this.maxPages = builder.maxPages;
        this.maxOutputBytes = builder.maxOutputBytes;
        this.formulaRecalculation = builder.formulaRecalculation;
    }

    /**
     * Returns the default rendering options: no timeout, no page or output
     * limit, and the default package limits.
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
     * Maximum wall-clock time for one render, measured from the start of
     * {@link DocumentRenderer#render(RenderRequest)}.
     *
     * @return timeout, or empty for no limit
     */
    public Optional<Duration> timeout() {
        return Optional.ofNullable(timeout);
    }

    /**
     * Maximum size of the input document.
     *
     * @return byte limit, or empty for no limit
     */
    public OptionalLong maxInputBytes() {
        return maxInputBytes == null ? OptionalLong.empty() : OptionalLong.of(maxInputBytes);
    }

    /**
     * Maximum number of entries in an OOXML package.
     *
     * @return entry limit
     */
    public int maxPackageEntries() {
        return maxPackageEntries;
    }

    /**
     * Maximum inflated size of all entries in an OOXML package.
     *
     * @return byte limit
     */
    public long maxUncompressedBytes() {
        return maxUncompressedBytes;
    }

    /**
     * Maximum inflated size of all XML parts of an OOXML package together.
     * Parsed XML costs many times its size in memory, while pictures are
     * copied into the PDF as they are, so this bounds the heap one render
     * needs far better than {@link #maxUncompressedBytes()}.
     *
     * @return byte limit, or empty for no limit
     */
    public OptionalLong maxXmlBytes() {
        return maxXmlBytes == null ? OptionalLong.empty() : OptionalLong.of(maxXmlBytes);
    }

    /**
     * Maximum number of pages in the produced PDF.
     *
     * @return page limit, or empty for no limit
     */
    public OptionalInt maxPages() {
        return maxPages == null ? OptionalInt.empty() : OptionalInt.of(maxPages);
    }

    /**
     * Maximum size of the produced PDF.
     *
     * @return byte limit, or empty for no limit
     */
    public OptionalLong maxOutputBytes() {
        return maxOutputBytes == null ? OptionalLong.empty() : OptionalLong.of(maxOutputBytes);
    }

    /**
     * When spreadsheet formulas are recalculated before layout.
     *
     * @return recalculation mode, never {@code null}
     */
    public FormulaRecalculation formulaRecalculation() {
        return formulaRecalculation;
    }

    /**
     * Builder for {@link RenderOptions}.
     */
    public static final class Builder {

        private boolean failOnWarnings;
        private Duration timeout;
        private Long maxInputBytes;
        private int maxPackageEntries = DEFAULT_MAX_PACKAGE_ENTRIES;
        private long maxUncompressedBytes = DEFAULT_MAX_UNCOMPRESSED_BYTES;
        private Long maxXmlBytes;
        private Integer maxPages;
        private Long maxOutputBytes;
        private FormulaRecalculation formulaRecalculation =
                FormulaRecalculation.AUTO;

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
         * Chooses when spreadsheet formulas are recalculated before layout.
         *
         * @param formulaRecalculation mode, not {@code null}
         * @return this builder
         */
        public Builder formulaRecalculation(
                FormulaRecalculation formulaRecalculation
        ) {
            this.formulaRecalculation = Objects.requireNonNull(
                    formulaRecalculation, "formulaRecalculation"
            );
            return this;
        }

        /**
         * Limits how long one render may run. Exceeding it throws
         * {@link vn.fisca.pdfmaker.api.exception.RenderTimeoutException}.
         *
         * @param timeout positive duration, or {@code null} for no limit
         * @return this builder
         */
        public Builder timeout(Duration timeout) {
            if (timeout != null && (timeout.isZero() || timeout.isNegative())) {
                throw new IllegalArgumentException("timeout must be positive");
            }

            this.timeout = timeout;
            return this;
        }

        /**
         * Limits the size of the input document.
         *
         * @param maxInputBytes positive byte count
         * @return this builder
         */
        public Builder maxInputBytes(long maxInputBytes) {
            this.maxInputBytes = requirePositive(maxInputBytes, "maxInputBytes");
            return this;
        }

        /**
         * Limits the number of entries in an OOXML package.
         *
         * @param maxPackageEntries positive entry count
         * @return this builder
         */
        public Builder maxPackageEntries(int maxPackageEntries) {
            this.maxPackageEntries = requirePositive(maxPackageEntries, "maxPackageEntries").intValue();
            return this;
        }

        /**
         * Limits the inflated size of all entries in an OOXML package.
         *
         * @param maxUncompressedBytes positive byte count
         * @return this builder
         */
        public Builder maxUncompressedBytes(long maxUncompressedBytes) {
            this.maxUncompressedBytes = requirePositive(maxUncompressedBytes, "maxUncompressedBytes");
            return this;
        }

        /**
         * Limits the inflated size of all XML parts of an OOXML package
         * together, checked before the document is parsed.
         *
         * @param maxXmlBytes positive byte count
         * @return this builder
         */
        public Builder maxXmlBytes(long maxXmlBytes) {
            this.maxXmlBytes = requirePositive(maxXmlBytes, "maxXmlBytes");
            return this;
        }

        /**
         * Limits the number of pages in the produced PDF.
         *
         * @param maxPages positive page count
         * @return this builder
         */
        public Builder maxPages(int maxPages) {
            this.maxPages = requirePositive(maxPages, "maxPages").intValue();
            return this;
        }

        /**
         * Limits the size of the produced PDF.
         *
         * @param maxOutputBytes positive byte count
         * @return this builder
         */
        public Builder maxOutputBytes(long maxOutputBytes) {
            this.maxOutputBytes = requirePositive(maxOutputBytes, "maxOutputBytes");
            return this;
        }

        /**
         * Builds immutable render options.
         *
         * @return render options
         */
        public RenderOptions build() {
            return new RenderOptions(this);
        }

        private static Long requirePositive(long value, String name) {
            if (value <= 0) {
                throw new IllegalArgumentException(Objects.requireNonNull(name) + " must be positive");
            }

            return value;
        }
    }
}
