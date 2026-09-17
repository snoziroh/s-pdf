package vn.fisca.pdfmaker.text;

/**
 * Classification of a Unicode line-break opportunity.
 */
public enum LineBreakKind {

    /**
     * A line may end at this boundary when required by available width.
     */
    ALLOWED,

    /**
     * A line must end at this boundary.
     */
    MANDATORY
}