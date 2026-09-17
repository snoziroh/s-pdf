package vn.fisca.pdfmaker.font;

/**
 * Describes how a font face was resolved.
 */
public enum FontResolutionKind {

    /**
     * The resolved face belongs to one of the family candidates explicitly
     * supplied by the source style.
     */
    EXACT,

    /**
     * The requested families could not be resolved and a configured fallback
     * family was used.
     */
    SUBSTITUTED
}