package vn.fisca.pdf.core;

/** A rectangle in default user space units (ISO 32000-1 section 7.9.5), normalized so that lower-left is below/left of upper-right. */
public record PdfRectangle(double llx, double lly, double urx, double ury) {

    public PdfRectangle {
        if (!Double.isFinite(llx) || !Double.isFinite(lly) || !Double.isFinite(urx) || !Double.isFinite(ury)) {
            throw new IllegalArgumentException("Rectangle coordinates must be finite");
        }
        double minX = Math.min(llx, urx);
        double maxX = Math.max(llx, urx);
        double minY = Math.min(lly, ury);
        double maxY = Math.max(lly, ury);
        llx = minX;
        urx = maxX;
        lly = minY;
        ury = maxY;
    }

    public double width() {
        return urx - llx;
    }

    public double height() {
        return ury - lly;
    }

    public PdfArray toPdfArray() {
        return PdfArray.ofNumbers(llx, lly, urx, ury);
    }
}
