package vn.fisca.pdf.reader;

/**
 * Resource limits for reading untrusted PDFs. Every value is a hard cap: exceeding it raises
 * {@link PdfReadLimitExceededException} (or {@link MalformedPdfException} for structural caps such as nesting).
 * The defaults are generous for ordinary documents; use {@link #toBuilder()} to tighten them.
 *
 * @param maxFileBytes           largest accepted file (also bounds the spool of an InputStream)
 * @param maxHeaderSearch        how many leading bytes are searched for {@code %PDF-} (junk before it is legal)
 * @param maxObjects             largest accepted object number / cross-reference entry count
 * @param maxXrefSections        cross-reference sections followed through /Prev and /XRefStm
 * @param maxObjectStreamObjects /N of one object stream
 * @param maxNestingDepth        nesting of arrays, dictionaries and literal-string parentheses
 * @param maxArrayEntries        elements of one array (also /Kids)
 * @param maxDictionaryEntries   entries of one dictionary
 * @param maxStringBytes         length of one string or name
 * @param maxStreamBytes         stored (encoded) length of one stream
 * @param maxDecodedStreamBytes  decoded length of one stream
 * @param maxDecompressionRatio  decoded/encoded ratio tolerated once the output exceeds 16 MiB
 * @param maxPageTreeDepth       nesting of /Pages nodes
 * @param maxPages               leaf pages
 */
public record PdfReadLimits(
        long maxFileBytes,
        int maxHeaderSearch,
        int maxObjects,
        int maxXrefSections,
        int maxObjectStreamObjects,
        int maxNestingDepth,
        int maxArrayEntries,
        int maxDictionaryEntries,
        int maxStringBytes,
        long maxStreamBytes,
        long maxDecodedStreamBytes,
        int maxDecompressionRatio,
        int maxPageTreeDepth,
        int maxPages) {

    private static final PdfReadLimits DEFAULTS = new PdfReadLimits(
            512L << 20, 1024, 5_000_000, 1_000, 200_000, 100, 1_000_000, 1_000_000, 16 << 20,
            512L << 20, 512L << 20, 1_100, 100, 1_000_000);

    public PdfReadLimits {
        if (maxFileBytes < 1 || maxHeaderSearch < 8 || maxObjects < 1 || maxXrefSections < 1
                || maxObjectStreamObjects < 1 || maxNestingDepth < 1 || maxArrayEntries < 1
                || maxDictionaryEntries < 1 || maxStringBytes < 1 || maxStreamBytes < 1
                || maxDecodedStreamBytes < 1 || maxDecompressionRatio < 1 || maxPageTreeDepth < 1 || maxPages < 1) {
            throw new IllegalArgumentException("Every PDF read limit must be positive (header search at least 8)");
        }
    }

    public static PdfReadLimits defaults() {
        return DEFAULTS;
    }

    public Builder toBuilder() {
        return new Builder(this);
    }

    public static final class Builder {

        private long maxFileBytes;
        private int maxHeaderSearch;
        private int maxObjects;
        private int maxXrefSections;
        private int maxObjectStreamObjects;
        private int maxNestingDepth;
        private int maxArrayEntries;
        private int maxDictionaryEntries;
        private int maxStringBytes;
        private long maxStreamBytes;
        private long maxDecodedStreamBytes;
        private int maxDecompressionRatio;
        private int maxPageTreeDepth;
        private int maxPages;

        private Builder(PdfReadLimits base) {
            maxFileBytes = base.maxFileBytes;
            maxHeaderSearch = base.maxHeaderSearch;
            maxObjects = base.maxObjects;
            maxXrefSections = base.maxXrefSections;
            maxObjectStreamObjects = base.maxObjectStreamObjects;
            maxNestingDepth = base.maxNestingDepth;
            maxArrayEntries = base.maxArrayEntries;
            maxDictionaryEntries = base.maxDictionaryEntries;
            maxStringBytes = base.maxStringBytes;
            maxStreamBytes = base.maxStreamBytes;
            maxDecodedStreamBytes = base.maxDecodedStreamBytes;
            maxDecompressionRatio = base.maxDecompressionRatio;
            maxPageTreeDepth = base.maxPageTreeDepth;
            maxPages = base.maxPages;
        }

        public Builder maxFileBytes(long value) {
            maxFileBytes = value;
            return this;
        }

        public Builder maxHeaderSearch(int value) {
            maxHeaderSearch = value;
            return this;
        }

        public Builder maxObjects(int value) {
            maxObjects = value;
            return this;
        }

        public Builder maxXrefSections(int value) {
            maxXrefSections = value;
            return this;
        }

        public Builder maxObjectStreamObjects(int value) {
            maxObjectStreamObjects = value;
            return this;
        }

        public Builder maxNestingDepth(int value) {
            maxNestingDepth = value;
            return this;
        }

        public Builder maxArrayEntries(int value) {
            maxArrayEntries = value;
            return this;
        }

        public Builder maxDictionaryEntries(int value) {
            maxDictionaryEntries = value;
            return this;
        }

        public Builder maxStringBytes(int value) {
            maxStringBytes = value;
            return this;
        }

        public Builder maxStreamBytes(long value) {
            maxStreamBytes = value;
            return this;
        }

        public Builder maxDecodedStreamBytes(long value) {
            maxDecodedStreamBytes = value;
            return this;
        }

        public Builder maxDecompressionRatio(int value) {
            maxDecompressionRatio = value;
            return this;
        }

        public Builder maxPageTreeDepth(int value) {
            maxPageTreeDepth = value;
            return this;
        }

        public Builder maxPages(int value) {
            maxPages = value;
            return this;
        }

        public PdfReadLimits build() {
            return new PdfReadLimits(maxFileBytes, maxHeaderSearch, maxObjects, maxXrefSections,
                    maxObjectStreamObjects, maxNestingDepth, maxArrayEntries, maxDictionaryEntries, maxStringBytes,
                    maxStreamBytes, maxDecodedStreamBytes, maxDecompressionRatio, maxPageTreeDepth, maxPages);
        }
    }
}
