package vn.fisca.pdf.manipulation;

import java.util.Objects;

/**
 * Where a box goes on the visible page (visual coordinates). Margins apply to the edges the anchor touches; on a
 * centred axis they are ignored.
 */
public record PdfPlacement(Anchor anchor, double marginX, double marginY) {

    public enum Anchor {
        TOP_LEFT, TOP_CENTER, TOP_RIGHT,
        MIDDLE_LEFT, CENTER, MIDDLE_RIGHT,
        BOTTOM_LEFT, BOTTOM_CENTER, BOTTOM_RIGHT
    }

    public PdfPlacement {
        Objects.requireNonNull(anchor, "anchor");
        if (!Double.isFinite(marginX) || !Double.isFinite(marginY) || marginX < 0 || marginY < 0) {
            throw new IllegalArgumentException("Margins must be finite and >= 0");
        }
    }

    public static PdfPlacement center() {
        return new PdfPlacement(Anchor.CENTER, 0, 0);
    }

    public static PdfPlacement of(Anchor anchor, double margin) {
        return new PdfPlacement(anchor, margin, margin);
    }

    /** Left/bottom corner of a {@code width} x {@code height} box on a {@code pageWidth} x {@code pageHeight} page. */
    double[] origin(double pageWidth, double pageHeight, double width, double height) {
        String name = anchor.name();
        double x;
        if (name.endsWith("LEFT")) {
            x = marginX;
        } else if (name.endsWith("RIGHT")) {
            x = pageWidth - marginX - width;
        } else {
            x = (pageWidth - width) / 2;
        }
        double y;
        if (name.startsWith("TOP")) {
            y = pageHeight - marginY - height;
        } else if (name.startsWith("BOTTOM")) {
            y = marginY;
        } else {
            y = (pageHeight - height) / 2;
        }
        return new double[]{x, y};
    }
}
