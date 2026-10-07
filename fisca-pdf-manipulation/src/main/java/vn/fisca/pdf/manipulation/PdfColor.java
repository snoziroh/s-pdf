package vn.fisca.pdf.manipulation;

/** A DeviceRGB colour, components in 0..1. */
public record PdfColor(double red, double green, double blue) {

    public static final PdfColor BLACK = new PdfColor(0, 0, 0);
    public static final PdfColor WHITE = new PdfColor(1, 1, 1);
    public static final PdfColor RED = new PdfColor(1, 0, 0);
    public static final PdfColor GRAY = new PdfColor(0.5, 0.5, 0.5);

    public PdfColor {
        check(red);
        check(green);
        check(blue);
    }

    /** From 0xRRGGBB. */
    public static PdfColor rgb(int rgb) {
        return new PdfColor(((rgb >> 16) & 0xFF) / 255.0, ((rgb >> 8) & 0xFF) / 255.0, (rgb & 0xFF) / 255.0);
    }

    private static void check(double component) {
        if (!(component >= 0 && component <= 1)) {
            throw new IllegalArgumentException("Colour components must be within [0,1]: " + component);
        }
    }
}
