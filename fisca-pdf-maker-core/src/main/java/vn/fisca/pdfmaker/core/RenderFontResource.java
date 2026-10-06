package vn.fisca.pdfmaker.core;

import vn.fisca.font.FontFace;
import vn.fisca.font.FontMetrics;
import vn.fisca.font.GlyphBounds;
import vn.fisca.font.TextMeasurer;
import vn.fisca.pdf.backend.PdfFont;

/** Layout metrics are independent of the per-document embedded PDF handle. */
record RenderFontResource(FontFace face, PdfFont pdfFont) {

    /**
     * Width of already printable text at {@code fontSize}: the advances a PDF writes to the font's width array,
     * each rounded to 1/1000 em, summed and scaled. Layout measured with PDFBox's {@code getStringWidth} gets the
     * same numbers, so line breaks do not depend on the backend that draws the text.
     */
    float width(String text, float fontSize) {
        int units = 0;

        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            units += TextMeasurer.pdfAdvance(face, codePoint);
            offset += Character.charCount(codePoint);
        }

        return units / 1000.0f * fontSize;
    }

    /** See {@link Vertical}. */
    Vertical vertical() {
        FontMetrics metrics = face.metrics();
        float scaling = 1000.0f / face.unitsPerEm();
        float unitsPerEm = face.unitsPerEm();
        float capHeight;

        if (metrics.capHeight() > 0) {
            capHeight = metrics.capHeight() * scaling;
        } else if (face.supportsCodePoint('H')) {
            // OS/2 before version 2 has no cap height: PDFBox reads it from the top of the glyph for 'H'.
            GlyphBounds bounds = face.glyphBounds(face.glyphId('H'));
            capHeight = bounds.isEmpty() ? 0.0f : bounds.yMax() * scaling;
        } else {
            capHeight = (metrics.typoAscender() + metrics.typoDescender()) * scaling;
        }

        return new Vertical(
                metrics.ascender() * scaling,
                metrics.descender() * scaling,
                capHeight,
                (float) metrics.italicAngle(),
                metrics.hasOs2Metrics(),
                metrics.winAscent() / unitsPerEm * 1000,
                metrics.winDescent() / unitsPerEm * 1000
        );
    }

    /**
     * Vertical numbers of a face in 1000-unit glyph space, taken from the font tables by the rules PDFBox applies
     * to a FontDescriptor (hhea ascender and descender; OS/2 capHeight, else the height of 'H'). Spreadsheet
     * row fitting and baselines were calibrated on these values, so they are derived from the face here instead
     * of being read back from whichever backend embeds it.
     *
     * @param hasWindowsMetrics whether the OS/2 table carried {@code winAscent}/{@code winDescent}
     */
    record Vertical(
            float ascent,
            float descent,
            float capHeight,
            float italicAngle,
            boolean hasWindowsMetrics,
            float windowsAscent,
            float windowsDescent
    ) {
    }
}
