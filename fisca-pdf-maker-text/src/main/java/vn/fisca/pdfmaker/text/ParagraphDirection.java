package vn.fisca.pdfmaker.text;

/**
 * Base-direction policy used while analysing a Unicode paragraph.
 */
public enum ParagraphDirection {

    /**
     * Resolves direction from the first strong directional character,
     * defaulting to left-to-right when none exists.
     */
    AUTO,

    /**
     * Forces a left-to-right paragraph base direction.
     */
    LEFT_TO_RIGHT,

    /**
     * Forces a right-to-left paragraph base direction.
     */
    RIGHT_TO_LEFT
}