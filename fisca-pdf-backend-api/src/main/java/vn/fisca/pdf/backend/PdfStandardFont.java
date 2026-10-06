package vn.fisca.pdf.backend;

/**
 * The twelve text faces of the PDF standard 14 fonts, which every reader supplies. They cover WinAnsi (Windows-1252)
 * text only. Symbol and ZapfDingbats are left out because they use their own encodings. Constant names match
 * PDFBox's {@code Standard14Fonts.FontName} so the PDFBox adapter can map by name.
 */
public enum PdfStandardFont {
    TIMES_ROMAN("Times-Roman"),
    TIMES_BOLD("Times-Bold"),
    TIMES_ITALIC("Times-Italic"),
    TIMES_BOLD_ITALIC("Times-BoldItalic"),
    HELVETICA("Helvetica"),
    HELVETICA_BOLD("Helvetica-Bold"),
    HELVETICA_OBLIQUE("Helvetica-Oblique"),
    HELVETICA_BOLD_OBLIQUE("Helvetica-BoldOblique"),
    COURIER("Courier"),
    COURIER_BOLD("Courier-Bold"),
    COURIER_OBLIQUE("Courier-Oblique"),
    COURIER_BOLD_OBLIQUE("Courier-BoldOblique");

    private final String baseFontName;

    PdfStandardFont(String baseFontName) {
        this.baseFontName = baseFontName;
    }

    public String baseFontName() {
        return baseFontName;
    }
}
