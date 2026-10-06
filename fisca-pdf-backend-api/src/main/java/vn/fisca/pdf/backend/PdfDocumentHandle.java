package vn.fisca.pdf.backend;

import java.io.OutputStream;

/**
 * A document under construction. Fonts and images are created by the document that will embed them and may only be
 * used on that document's pages. Not thread-safe.
 */
public interface PdfDocumentHandle extends AutoCloseable {

    /** Appends a page of the given size in points (1/72 inch). */
    PdfPageHandle addPage(double width, double height);

    PdfFont standardFont(PdfStandardFont font);

    /**
     * Embeds a TrueType font (the whole program) for Unicode text. The bytes are copied, so the caller keeps
     * ownership. Using the returned handle on several pages shares one embedded copy. Characters the font lacks make
     * {@link PdfCanvas#showText} throw {@link MissingGlyphException}. Malformed data is rejected with an exception
     * naming the defect.
     */
    PdfFont embedTrueTypeFont(byte[] fontData);

    /** An 8-bit DeviceRGB image; {@code rgb} holds width * height * 3 bytes, row by row from the top. */
    PdfImage createRgbImage(int width, int height, byte[] rgb);

    /** Finishes every page and writes the file. The stream is left open for the caller. */
    void write(OutputStream outputStream);

    @Override
    void close();
}
