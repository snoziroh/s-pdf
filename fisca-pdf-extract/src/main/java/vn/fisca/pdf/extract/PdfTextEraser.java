package vn.fisca.pdf.extract;

import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.reader.PdfReadDocument;

import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Removes text from a page for real: the glyphs inside the given regions are taken out of the content stream, not
 * covered. Everything else on the page (other text, paths, images) is copied byte for byte, and text that stays keeps
 * its exact position because each removed glyph is replaced by a {@code TJ} displacement of the same width.
 *
 * <p>Text drawn inside a form XObject is removed from a copy of the form; the page then draws the copy under a new
 * name (see {@link Rewrite#forms()}), so other pages that use the same form are not affected. The caller (for example
 * {@code PdfPageEditor.eraseText} in fisca-pdf-manipulation) writes the rewritten content and the copies.
 *
 * <p>Not covered: text in annotation appearances (form fields, stamps), and text drawn as paths or images (scans).
 */
public final class PdfTextEraser {

    private final PdfContentExtractor extractor;

    public PdfTextEraser(PdfReadDocument document) {
        this.extractor = new PdfContentExtractor(Objects.requireNonNull(document, "document"));
    }

    /**
     * Removes the glyphs of page {@code pageIndex} whose centre lies in one of {@code regions}.
     *
     * @return the rewritten page, or {@code null} when no glyph was in a region
     */
    public Rewrite erase(int pageIndex, List<Region> regions) {
        List<Region> copy = List.copyOf(regions);
        if (copy.isEmpty()) {
            return null;
        }
        return extractor.rewrite(pageIndex, glyph -> {
            for (Region region : copy) {
                if (region.contains(glyph)) {
                    return true;
                }
            }
            return false;
        });
    }

    /**
     * A rectangle in display space, like {@link TextGlyph}: points, origin at the top-left corner of the crop box as the
     * page is displayed, y growing downwards.
     */
    public record Region(double x, double y, double width, double height) {

        public Region {
            if (!(width >= 0) || !(height >= 0) || !Double.isFinite(x) || !Double.isFinite(y)
                    || !Double.isFinite(width) || !Double.isFinite(height)) {
                throw new IllegalArgumentException("A region needs finite coordinates and a non-negative size");
            }
        }

        /** True when the middle of the glyph's box (half its advance along the baseline, 0.3 em up) is inside. */
        public boolean contains(TextGlyph glyph) {
            double cos = Math.cos(glyph.angle());
            double sin = Math.sin(glyph.angle());
            double up = glyph.fontSize() * 0.3;
            double cx = glyph.x() + glyph.width() / 2 * cos + up * sin;
            double cy = glyph.y() + glyph.width() / 2 * sin - up * cos;
            return cx >= x && cx <= x + width && cy >= y && cy <= y + height;
        }
    }

    /**
     * A rewritten content stream.
     *
     * @param content the whole decoded content (for a page: all its content streams joined); write it unfiltered or
     *                compress it again
     * @param forms   form copies the content draws, by the new name it uses for each; the name goes into the
     *                {@code /XObject} resources next to the original form
     * @param erased  glyphs removed (on a page: including those in forms)
     */
    public record Rewrite(byte[] content, Map<String, FormCopy> forms, int erased) {

        public Rewrite {
            Objects.requireNonNull(content, "content");
            forms = Map.copyOf(forms);
        }
    }

    /**
     * A copy of a form XObject with some text removed.
     *
     * @param source  the original form, in the source document; the copy keeps its dictionary (/BBox, /Matrix,
     *                /Resources...) apart from the stream filters and length
     * @param content the copy's content, which may itself draw further copies
     */
    public record FormCopy(PdfIndirectReference source, Rewrite content) {

        public FormCopy {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(content, "content");
        }
    }
}
