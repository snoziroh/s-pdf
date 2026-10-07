package vn.fisca.pdf.manipulation;

import java.util.Objects;

/**
 * One-line headers and footers stamped on the visible page: left, centre and right text, each optionally dependent on
 * the page. "Top" and "bottom" are as displayed, whatever the page's /Rotate. This is stamping, not flowing layout.
 */
public final class PdfHeadersFooters {

    private PdfHeadersFooters() {
    }

    /** Any of the three may be null. */
    public record Line(PdfPageNumberFormat left, PdfPageNumberFormat center, PdfPageNumberFormat right) {

        public static Line left(PdfPageNumberFormat text) {
            return new Line(text, null, null);
        }

        public static Line center(PdfPageNumberFormat text) {
            return new Line(null, text, null);
        }

        public static Line right(PdfPageNumberFormat text) {
            return new Line(null, null, text);
        }
    }

    /** Margins are the distances from the visible edges; either line may be null. */
    public record Options(PdfTextStyle style, Line header, Line footer, double marginX, double marginTop,
                          double marginBottom, PdfPageSelector pages) {

        public Options {
            Objects.requireNonNull(style, "style");
            Objects.requireNonNull(pages, "pages");
            if (!(marginX >= 0 && marginTop >= 0 && marginBottom >= 0) || !Double.isFinite(marginX + marginTop + marginBottom)) {
                throw new IllegalArgumentException("Margins must be finite and >= 0");
            }
        }

        public static Options of(PdfTextStyle style, Line header, Line footer) {
            return new Options(style, header, footer, 36, 36, 36, PdfPageSelector.all());
        }

        public Options withPages(PdfPageSelector selector) {
            return new Options(style, header, footer, marginX, marginTop, marginBottom, selector);
        }

        public Options withMargins(double x, double top, double bottom) {
            return new Options(style, header, footer, x, top, bottom, pages);
        }
    }

    public static void add(PdfOutputDocument output, Options options) {
        Objects.requireNonNull(options, "options");
        OverlayDrawing.forEachSelected(output, options.pages(), (page, index, count) ->
                page.add(PdfLayer.OVERLAY, PdfCoordinateSpace.VISUAL, canvas -> {
                    draw(canvas, options, options.header(), true, index, count);
                    draw(canvas, options, options.footer(), false, index, count);
                }));
    }

    private static void draw(PdfOverlayCanvas canvas, Options options, Line line, boolean top, int index, int count) {
        if (line == null) {
            return;
        }
        double margin = top ? options.marginTop() : options.marginBottom();
        PdfPlacement.Anchor[] anchors = top
                ? new PdfPlacement.Anchor[]{PdfPlacement.Anchor.TOP_LEFT, PdfPlacement.Anchor.TOP_CENTER,
                PdfPlacement.Anchor.TOP_RIGHT}
                : new PdfPlacement.Anchor[]{PdfPlacement.Anchor.BOTTOM_LEFT, PdfPlacement.Anchor.BOTTOM_CENTER,
                PdfPlacement.Anchor.BOTTOM_RIGHT};
        PdfPageNumberFormat[] texts = {line.left(), line.center(), line.right()};
        for (int i = 0; i < 3; i++) {
            if (texts[i] == null) {
                continue;
            }
            String text = texts[i].format(index, count);
            if (text != null && !text.isEmpty()) {
                OverlayDrawing.placedText(canvas, options.style(), text,
                        new PdfPlacement(anchors[i], options.marginX(), margin));
            }
        }
    }
}
