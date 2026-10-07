package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.core.PdfRectangle;

/**
 * What decides where a point lands on the displayed page: MediaBox, CropBox (already clipped to the MediaBox),
 * /Rotate and /UserUnit.
 */
public record PdfPageGeometry(PdfRectangle mediaBox, PdfRectangle cropBox, int rotation, double userUnit) {

    /** Width of the displayed page in user-space units (swapped with the height on 90/270). */
    public double visibleWidth() {
        return rotation % 180 == 0 ? cropBox.width() : cropBox.height();
    }

    public double visibleHeight() {
        return rotation % 180 == 0 ? cropBox.height() : cropBox.width();
    }

    /**
     * The matrix {@code [a b c d e f]} taking visual coordinates (see {@link PdfCoordinateSpace#VISUAL}) to the page's
     * raw user space: {@code raw = (a*vx + c*vy + e, b*vx + d*vy + f)}.
     */
    public double[] visualToRaw() {
        double x0 = cropBox.llx();
        double y0 = cropBox.lly();
        double w = cropBox.width();
        double h = cropBox.height();
        return switch (rotation) {
            case 90 -> new double[]{0, 1, -1, 0, x0 + w, y0};
            case 180 -> new double[]{-1, 0, 0, -1, x0 + w, y0 + h};
            case 270 -> new double[]{0, -1, 1, 0, x0, y0 + h};
            default -> new double[]{1, 0, 0, 1, x0, y0};
        };
    }
}
