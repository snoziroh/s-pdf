package vn.fisca.pdfmaker.text;

/**
 * Resolved visual direction of a shaped text run.
 *
 * <p>Automatic direction detection is deliberately not represented here.
 * A shaping request must already belong to one resolved directional run.</p>
 */
public enum TextDirection {

    /**
     * Left-to-right visual direction.
     */
    LEFT_TO_RIGHT,

    /**
     * Right-to-left visual direction.
     */
    RIGHT_TO_LEFT
}