package vn.fisca.pdf.manipulation;

import java.util.Objects;

/**
 * Text and image watermarks on the pages of an output document, placed in visual coordinates (so they honour CropBox,
 * /Rotate and a non-zero MediaBox origin). Add pages first: the selector sees the final page count.
 */
public final class PdfWatermarks {

    private PdfWatermarks() {
    }

    /**
     * @param rotationDegrees counter-clockwise, about the centre of the text box
     * @param opacity         fill alpha 0..1 through an ExtGState (/ca); the text is never rasterized
     */
    public record TextOptions(PdfTextStyle style, double opacity, double rotationDegrees, PdfPlacement placement,
                              PdfPageSelector pages, PdfLayer layer) {

        public TextOptions {
            Objects.requireNonNull(style, "style");
            Objects.requireNonNull(placement, "placement");
            Objects.requireNonNull(pages, "pages");
            Objects.requireNonNull(layer, "layer");
            OverlayDrawing.requireOpacity(opacity);
            OverlayDrawing.requireFinite("rotation", rotationDegrees);
        }

        /** Centred, 45 degrees, on every page, above the content. */
        public static TextOptions centeredDiagonal(PdfTextStyle style, double opacity) {
            return new TextOptions(style, opacity, 45, PdfPlacement.center(), PdfPageSelector.all(), PdfLayer.OVERLAY);
        }

        public TextOptions withRotation(double degrees) {
            return new TextOptions(style, opacity, degrees, placement, pages, layer);
        }

        public TextOptions withPlacement(PdfPlacement newPlacement) {
            return new TextOptions(style, opacity, rotationDegrees, newPlacement, pages, layer);
        }

        public TextOptions withPages(PdfPageSelector selector) {
            return new TextOptions(style, opacity, rotationDegrees, placement, selector, layer);
        }

        public TextOptions withLayer(PdfLayer newLayer) {
            return new TextOptions(style, opacity, rotationDegrees, placement, pages, newLayer);
        }
    }

    /**
     * Size: both {@code width} and {@code height} given, else one of them with the aspect ratio kept, else the natural
     * size (1 pixel = 0.75 user units) times {@code scale}. A null size is "not given".
     */
    public record ImageOptions(Double width, Double height, double scale, double opacity, double rotationDegrees,
                               PdfPlacement placement, PdfPageSelector pages, PdfLayer layer) {

        public ImageOptions {
            Objects.requireNonNull(placement, "placement");
            Objects.requireNonNull(pages, "pages");
            Objects.requireNonNull(layer, "layer");
            OverlayDrawing.requireOpacity(opacity);
            OverlayDrawing.requireFinite("rotation", rotationDegrees);
            if (!(scale > 0) || !Double.isFinite(scale)) {
                throw new IllegalArgumentException("scale must be positive and finite: " + scale);
            }
            for (Double size : new Double[]{width, height}) {
                if (size != null && (!(size > 0) || !Double.isFinite(size))) {
                    throw new IllegalArgumentException("Image size must be positive and finite: " + size);
                }
            }
        }

        /** Natural size, centred, opaque, unrotated, every page, above the content. */
        public static ImageOptions defaults() {
            return new ImageOptions(null, null, 1, 1, 0, PdfPlacement.center(), PdfPageSelector.all(), PdfLayer.OVERLAY);
        }

        public ImageOptions withSize(Double newWidth, Double newHeight) {
            return new ImageOptions(newWidth, newHeight, scale, opacity, rotationDegrees, placement, pages, layer);
        }

        public ImageOptions withScale(double newScale) {
            return new ImageOptions(width, height, newScale, opacity, rotationDegrees, placement, pages, layer);
        }

        public ImageOptions withOpacity(double newOpacity) {
            return new ImageOptions(width, height, scale, newOpacity, rotationDegrees, placement, pages, layer);
        }

        public ImageOptions withRotation(double degrees) {
            return new ImageOptions(width, height, scale, opacity, degrees, placement, pages, layer);
        }

        public ImageOptions withPlacement(PdfPlacement newPlacement) {
            return new ImageOptions(width, height, scale, opacity, rotationDegrees, newPlacement, pages, layer);
        }

        public ImageOptions withPages(PdfPageSelector selector) {
            return new ImageOptions(width, height, scale, opacity, rotationDegrees, placement, selector, layer);
        }

        public ImageOptions withLayer(PdfLayer newLayer) {
            return new ImageOptions(width, height, scale, opacity, rotationDegrees, placement, pages, newLayer);
        }
    }

    public static void addText(PdfOutputDocument output, String text, TextOptions options) {
        Objects.requireNonNull(text, "text");
        Objects.requireNonNull(options, "options");
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Watermark text is empty");
        }
        PdfTextStyle style = options.style();
        double width = style.font().width(text, style.size()); // fails early for unsupported characters
        double height = style.size();
        OverlayDrawing.forEachSelected(output, options.pages(), (page, index, count) ->
                page.add(options.layer(), PdfCoordinateSpace.VISUAL, canvas -> {
                    canvas.saveState();
                    OverlayDrawing.centerAndRotate(canvas, options.placement(), width, height, options.rotationDegrees());
                    if (options.opacity() < 1) {
                        canvas.setFillAlpha(options.opacity());
                    }
                    OverlayDrawing.text(canvas, style, text, -width / 2, -OverlayDrawing.MIDDLE_TO_BASELINE * height);
                    canvas.restoreState();
                }));
    }

    public static void addImage(PdfOutputDocument output, PdfOverlayImage image, ImageOptions options) {
        Objects.requireNonNull(image, "image");
        Objects.requireNonNull(options, "options");
        double width;
        double height;
        if (options.width() != null && options.height() != null) {
            width = options.width();
            height = options.height();
        } else if (options.width() != null) {
            width = options.width();
            height = width * image.height() / image.width();
        } else if (options.height() != null) {
            height = options.height();
            width = height * image.width() / image.height();
        } else {
            width = image.width() * 0.75 * options.scale();
            height = image.height() * 0.75 * options.scale();
        }
        double drawWidth = width;
        double drawHeight = height;
        OverlayDrawing.forEachSelected(output, options.pages(), (page, index, count) ->
                page.add(options.layer(), PdfCoordinateSpace.VISUAL, canvas -> {
                    canvas.saveState();
                    OverlayDrawing.centerAndRotate(canvas, options.placement(), drawWidth, drawHeight,
                            options.rotationDegrees());
                    if (options.opacity() < 1) {
                        canvas.setFillAlpha(options.opacity());
                    }
                    canvas.drawImage(image, -drawWidth / 2, -drawHeight / 2, drawWidth, drawHeight);
                    canvas.restoreState();
                }));
    }
}
