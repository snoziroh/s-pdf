package vn.fisca.pdf.manipulation;

import java.util.Objects;

/**
 * Visible page numbers (text drawn on the page). This does not write {@code /PageLabels}, which stays unsupported.
 * Add the pages first: the format sees the final page count.
 */
public final class PdfPageNumbers {

    private PdfPageNumbers() {
    }

    public record Options(PdfTextStyle style, PdfPlacement placement, PdfPageNumberFormat format, PdfPageSelector pages) {

        public Options {
            Objects.requireNonNull(style, "style");
            Objects.requireNonNull(placement, "placement");
            Objects.requireNonNull(format, "format");
            Objects.requireNonNull(pages, "pages");
        }

        /** The bare number, bottom centre, 36 units from the edge, on every page. */
        public static Options defaults(PdfTextStyle style) {
            return new Options(style, PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_CENTER, 36),
                    PdfPageNumberFormat.plain(), PdfPageSelector.all());
        }

        public Options withPlacement(PdfPlacement newPlacement) {
            return new Options(style, newPlacement, format, pages);
        }

        public Options withFormat(PdfPageNumberFormat newFormat) {
            return new Options(style, placement, newFormat, pages);
        }

        public Options withPages(PdfPageSelector selector) {
            return new Options(style, placement, format, selector);
        }
    }

    public static void add(PdfOutputDocument output, Options options) {
        Objects.requireNonNull(options, "options");
        OverlayDrawing.forEachSelected(output, options.pages(), (page, index, count) -> {
            String text = options.format().format(index, count);
            if (text == null || text.isEmpty()) {
                return;
            }
            page.add(PdfLayer.OVERLAY, PdfCoordinateSpace.VISUAL,
                    canvas -> OverlayDrawing.placedText(canvas, options.style(), text, options.placement()));
        });
    }
}
