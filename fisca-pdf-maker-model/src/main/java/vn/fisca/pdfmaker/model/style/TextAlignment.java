package vn.fisca.pdfmaker.model.style;

/**
 * Horizontal alignment of paragraph content.
 *
 * <p>{@link #START} and {@link #END} are retained separately from
 * {@link #LEFT} and {@link #RIGHT} so future bidirectional text support
 * does not require changing the style model.</p>
 */
public enum TextAlignment {

    START,
    END,
    LEFT,
    RIGHT,
    CENTER,
    JUSTIFY
}