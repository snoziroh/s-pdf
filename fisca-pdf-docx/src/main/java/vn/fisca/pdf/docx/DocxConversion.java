package vn.fisca.pdf.docx;

/**
 * The outcome of {@link PdfToDocx#convert}.
 *
 * @param docx          the Word document
 * @param pages         PDF pages converted
 * @param paragraphs    paragraphs written (table cells included)
 * @param tables        tables recognized
 * @param images        pictures placed
 * @param scannedPages  pages with no text layer, kept as a picture of the scan (they need OCR to become editable)
 */
public record DocxConversion(byte[] docx, int pages, int paragraphs, int tables, int images, int scannedPages) {
}
