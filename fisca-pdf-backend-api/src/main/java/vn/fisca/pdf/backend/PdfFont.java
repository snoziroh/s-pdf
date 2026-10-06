package vn.fisca.pdf.backend;

/**
 * A font usable on one document. Created through {@link PdfDocumentHandle}; embedded (Unicode) fonts are added by
 * the later font-engine phase behind this same type.
 */
public interface PdfFont {

    /** The PostScript name the font is registered under in the PDF. */
    String name();
}
