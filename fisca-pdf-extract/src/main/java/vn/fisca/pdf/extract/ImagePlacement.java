package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.reader.PdfInlineImage;

/**
 * One drawing of an image: an image XObject (with its reference when it has one) or an inline image.
 *
 * @param stream     the image XObject, or {@code null} for an inline image
 * @param reference  the XObject's indirect reference, or {@code null}
 * @param inline     the inline image, or {@code null}
 * @param resources  the resources in effect (for named colour spaces of inline images)
 * @param userMatrix maps the unit square to default user space (the CTM at the time of drawing)
 * @param x          left of the axis-aligned bounds in display space
 * @param y          top of the bounds in display space
 * @param width      width of the bounds in display space
 * @param height     height of the bounds in display space
 * @param fillRgb    current fill colour, which paints a stencil mask
 * @param sequence   position in drawing order across the page (shared with text glyphs)
 */
public record ImagePlacement(PdfStream stream, PdfIndirectReference reference, PdfInlineImage inline,
                             PdfDictionary resources, Matrix userMatrix, double x, double y, double width,
                             double height, int fillRgb, int sequence) {

    /** The image dictionary (XObject or inline). */
    public PdfDictionary dictionary() {
        return stream != null ? stream.dictionary() : inline.dictionary();
    }

    /** Pixel width from /Width (or /W). */
    public int pixelWidth() {
        return pixels("Width", "W");
    }

    /** Pixel height from /Height (or /H). */
    public int pixelHeight() {
        return pixels("Height", "H");
    }

    /** The larger of the horizontal and vertical resolution this drawing gives the image, in pixels per inch. */
    public double effectiveDpi() {
        double w = userMatrix.scaleX();
        double h = userMatrix.scaleY();
        if (w <= 0 || h <= 0) {
            return 0;
        }
        return Math.max(pixelWidth() / (w / 72.0), pixelHeight() / (h / 72.0));
    }

    private int pixels(String key, String abbreviation) {
        PdfDictionary dictionary = dictionary();
        Object value = dictionary.get(key);
        if (value == null) {
            value = dictionary.get(abbreviation);
        }
        return value instanceof vn.fisca.pdf.core.PdfNumber number ? number.value().intValue() : 0;
    }
}
