package vn.fisca.pdf.backend;

/** DeviceRGB components in [0,1]. */
public record PdfColor(double red, double green, double blue) {
    public PdfColor {
        for (double value : new double[]{red,green,blue})
            if (!Double.isFinite(value) || value<0 || value>1) throw new IllegalArgumentException("Invalid RGB color");
    }
    public static PdfColor rgb(double r,double g,double b) { return new PdfColor(r,g,b); }
}
