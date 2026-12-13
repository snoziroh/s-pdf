package vn.fisca.pdf.extract;

import vn.fisca.pdf.reader.PdfReadDocument;

import java.util.ArrayList;
import java.util.List;

/** Plain-text extraction of a whole document, pages separated by a form feed. */
public final class PdfTextExtractor {

    private PdfTextExtractor() {
    }

    /** Text of every page, in reading order, pages separated by {@code "\n\f"}. */
    public static String text(PdfReadDocument document) {
        PdfContentExtractor extractor = new PdfContentExtractor(document);
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < document.pageCount(); i++) {
            if (i > 0) {
                text.append("\n\f");
            }
            text.append(TextLayout.text(extractor.page(i)));
        }
        return text.toString();
    }

    /** Text of each page, in reading order. */
    public static List<String> pages(PdfReadDocument document) {
        PdfContentExtractor extractor = new PdfContentExtractor(document);
        List<String> pages = new ArrayList<>();
        for (int i = 0; i < document.pageCount(); i++) {
            pages.add(TextLayout.text(extractor.page(i)));
        }
        return pages;
    }
}
