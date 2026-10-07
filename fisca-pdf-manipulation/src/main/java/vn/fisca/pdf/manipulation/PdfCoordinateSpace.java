package vn.fisca.pdf.manipulation;

/**
 * The coordinate system an overlay is drawn in.
 *
 * <ul>
 *   <li>{@link #RAW}: the page's own default user space, exactly as page content uses it (MediaBox origin, /Rotate
 *       ignored). For callers who know the page.</li>
 *   <li>{@link #VISUAL}: the page as a viewer shows it. Origin at the bottom-left of the visible area (the CropBox
 *       clipped to the MediaBox, after /Rotate); x grows right, y grows up, in user-space units (multiply by
 *       /UserUnit/72 for inches). All high-level helpers (watermark, page number, header/footer, stamp) use this.</li>
 * </ul>
 */
public enum PdfCoordinateSpace {
    RAW,
    VISUAL
}
