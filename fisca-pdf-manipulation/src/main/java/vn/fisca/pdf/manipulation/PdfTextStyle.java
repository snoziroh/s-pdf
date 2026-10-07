package vn.fisca.pdf.manipulation;

import java.util.Objects;

/** Font, size and colour of added text. */
public record PdfTextStyle(PdfOverlayFont font, double size, PdfColor color) {

    public PdfTextStyle {
        Objects.requireNonNull(font, "font");
        Objects.requireNonNull(color, "color");
        if (!(size > 0) || !Double.isFinite(size)) {
            throw new IllegalArgumentException("Font size must be positive and finite: " + size);
        }
    }

    public static PdfTextStyle of(PdfOverlayFont font, double size) {
        return new PdfTextStyle(font, size, PdfColor.BLACK);
    }

    public PdfTextStyle withColor(PdfColor newColor) {
        return new PdfTextStyle(font, size, newColor);
    }

    public PdfTextStyle withSize(double newSize) {
        return new PdfTextStyle(font, newSize, color);
    }
}
