package vn.fisca.pdf.manipulation;

import java.util.List;
import java.util.Objects;

/**
 * A generic graphical stamp: a box that may have a background, a border, an image and centred lines of text, with one
 * opacity and rotation for the whole stamp. It carries no meaning of its own ("approved", "paid"...): callers supply the
 * words and colours.
 */
public final class PdfStamps {

    private PdfStamps() {
    }

    /**
     * @param fill        background colour, or null
     * @param border      border colour, or null
     * @param image       drawn to fill the box (above the background, below the text), or null
     * @param lines       text lines centred in the box, drawn with {@code style}; may be empty
     * @param style       required when {@code lines} is not empty, else may be null
     * @param opacity     whole-stamp alpha 0..1
     * @param rotationDegrees counter-clockwise about the centre of the box
     */
    public record Options(double width, double height, PdfColor fill, PdfColor border, double borderWidth,
                          PdfOverlayImage image, List<String> lines, PdfTextStyle style, double opacity,
                          double rotationDegrees, PdfPlacement placement, PdfPageSelector pages, PdfLayer layer) {

        public Options {
            Objects.requireNonNull(lines, "lines");
            lines = List.copyOf(lines);
            Objects.requireNonNull(placement, "placement");
            Objects.requireNonNull(pages, "pages");
            Objects.requireNonNull(layer, "layer");
            if (!(width > 0) || !(height > 0) || !Double.isFinite(width) || !Double.isFinite(height)) {
                throw new IllegalArgumentException("Stamp size must be positive and finite: " + width + "x" + height);
            }
            if (!(borderWidth >= 0) || !Double.isFinite(borderWidth)) {
                throw new IllegalArgumentException("Border width must be finite and >= 0: " + borderWidth);
            }
            if (!lines.isEmpty() && style == null) {
                throw new IllegalArgumentException("A stamp with text needs a text style");
            }
            OverlayDrawing.requireOpacity(opacity);
            OverlayDrawing.requireFinite("rotation", rotationDegrees);
        }

        /** An empty, opaque, unrotated stamp of the given size at the page centre, on every page, above the content. */
        public static Options box(double width, double height) {
            return new Options(width, height, null, null, 1, null, List.of(), null, 1, 0, PdfPlacement.center(),
                    PdfPageSelector.all(), PdfLayer.OVERLAY);
        }

        public Options withFill(PdfColor color) {
            return new Options(width, height, color, border, borderWidth, image, lines, style, opacity, rotationDegrees,
                    placement, pages, layer);
        }

        public Options withBorder(PdfColor color, double widthInUnits) {
            return new Options(width, height, fill, color, widthInUnits, image, lines, style, opacity, rotationDegrees,
                    placement, pages, layer);
        }

        public Options withImage(PdfOverlayImage newImage) {
            return new Options(width, height, fill, border, borderWidth, newImage, lines, style, opacity,
                    rotationDegrees, placement, pages, layer);
        }

        public Options withText(PdfTextStyle newStyle, String... newLines) {
            return new Options(width, height, fill, border, borderWidth, image, List.of(newLines), newStyle, opacity,
                    rotationDegrees, placement, pages, layer);
        }

        public Options withOpacity(double newOpacity) {
            return new Options(width, height, fill, border, borderWidth, image, lines, style, newOpacity,
                    rotationDegrees, placement, pages, layer);
        }

        public Options withRotation(double degrees) {
            return new Options(width, height, fill, border, borderWidth, image, lines, style, opacity, degrees,
                    placement, pages, layer);
        }

        public Options withPlacement(PdfPlacement newPlacement) {
            return new Options(width, height, fill, border, borderWidth, image, lines, style, opacity, rotationDegrees,
                    newPlacement, pages, layer);
        }

        public Options withPages(PdfPageSelector selector) {
            return new Options(width, height, fill, border, borderWidth, image, lines, style, opacity, rotationDegrees,
                    placement, selector, layer);
        }

        public Options withLayer(PdfLayer newLayer) {
            return new Options(width, height, fill, border, borderWidth, image, lines, style, opacity, rotationDegrees,
                    placement, pages, newLayer);
        }
    }

    public static void add(PdfOutputDocument output, Options options) {
        Objects.requireNonNull(options, "options");
        OverlayDrawing.forEachSelected(output, options.pages(), (page, index, count) ->
                page.add(options.layer(), PdfCoordinateSpace.VISUAL, canvas -> draw(canvas, options)));
    }

    private static void draw(PdfOverlayCanvas canvas, Options o) {
        canvas.saveState();
        OverlayDrawing.centerAndRotate(canvas, o.placement(), o.width(), o.height(), o.rotationDegrees());
        if (o.opacity() < 1) {
            canvas.setFillAlpha(o.opacity());
            canvas.setStrokeAlpha(o.opacity());
        }
        double left = -o.width() / 2;
        double bottom = -o.height() / 2;
        if (o.fill() != null) {
            canvas.saveState();
            canvas.setFillColor(o.fill());
            canvas.rectangle(left, bottom, o.width(), o.height());
            canvas.fill();
            canvas.restoreState();
        }
        if (o.image() != null) {
            canvas.drawImage(o.image(), left, bottom, o.width(), o.height());
        }
        if (o.border() != null && o.borderWidth() > 0) {
            canvas.saveState();
            canvas.setStrokeColor(o.border());
            canvas.setLineWidth(o.borderWidth());
            canvas.rectangle(left + o.borderWidth() / 2, bottom + o.borderWidth() / 2, o.width() - o.borderWidth(),
                    o.height() - o.borderWidth());
            canvas.stroke();
            canvas.restoreState();
        }
        if (!o.lines().isEmpty()) {
            PdfTextStyle style = o.style();
            double lineHeight = style.size() * 1.2;
            double top = (o.lines().size() - 1) * lineHeight / 2;
            for (int i = 0; i < o.lines().size(); i++) {
                String text = o.lines().get(i);
                double width = style.font().width(text, style.size());
                double middle = top - i * lineHeight;
                OverlayDrawing.text(canvas, style, text, -width / 2, middle - OverlayDrawing.MIDDLE_TO_BASELINE * style.size());
            }
        }
        canvas.restoreState();
    }
}
