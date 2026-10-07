package vn.fisca.pdf.manipulation;

import java.util.Objects;

/** Shared drawing steps of the high-level helpers; all in visual coordinates. */
final class OverlayDrawing {

    /** Baseline offset from the vertical middle of a line of text, as a share of the font size. */
    static final double MIDDLE_TO_BASELINE = 0.28;

    private OverlayDrawing() {
    }

    static void requireOpacity(double opacity) {
        if (!Double.isFinite(opacity) || opacity < 0 || opacity > 1) {
            throw new IllegalArgumentException("Opacity must be within [0,1]: " + opacity);
        }
    }

    static void requireFinite(String what, double value) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(what + " must be finite: " + value);
        }
    }

    static void forEachSelected(PdfOutputDocument output, PdfPageSelector selector, PageAction action) {
        Objects.requireNonNull(output, "output");
        Objects.requireNonNull(selector, "selector");
        int count = output.pageCount();
        for (int index = 0; index < count; index++) {
            if (selector.selects(index, count)) {
                action.apply(output.page(index), index, count);
            }
        }
    }

    @FunctionalInterface
    interface PageAction {
        void apply(PdfPageEditor page, int index, int count);
    }

    /** Text with its left baseline origin at {@code (x, baselineY)}, unrotated. */
    static void text(PdfOverlayCanvas canvas, PdfTextStyle style, String text, double x, double baselineY) {
        canvas.saveState();
        canvas.setFillColor(style.color());
        canvas.beginText();
        canvas.setFont(style.font(), style.size());
        canvas.setTextMatrix(1, 0, 0, 1, x, baselineY);
        canvas.showText(text);
        canvas.endText();
        canvas.restoreState();
    }

    /** A line of text whose box is placed by {@code placement}; the box is as wide as the text and one font size high. */
    static void placedText(PdfOverlayCanvas canvas, PdfTextStyle style, String text, PdfPlacement placement) {
        double width = style.font().width(text, style.size());
        double[] origin = placement.origin(canvas.width(), canvas.height(), width, style.size());
        text(canvas, style, text, origin[0], origin[1] + style.size() / 2 - MIDDLE_TO_BASELINE * style.size());
    }

    /** Moves the origin to the centre of the box placed by {@code placement} and rotates by {@code degrees}. */
    static void centerAndRotate(PdfOverlayCanvas canvas, PdfPlacement placement, double width, double height,
                                double degrees) {
        double[] origin = placement.origin(canvas.width(), canvas.height(), width, height);
        double radians = Math.toRadians(degrees);
        double cos = Math.cos(radians);
        double sin = Math.sin(radians);
        canvas.transform(cos, sin, -sin, cos, origin[0] + width / 2, origin[1] + height / 2);
    }
}
