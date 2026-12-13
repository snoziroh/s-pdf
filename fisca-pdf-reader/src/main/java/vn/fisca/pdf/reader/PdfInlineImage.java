package vn.fisca.pdf.reader;

import vn.fisca.pdf.core.PdfDictionary;

/**
 * An inline image ({@code BI ... ID data EI}). The dictionary keeps the keys as written, abbreviations included
 * (W, H, BPC, CS, F, DP, IM, D, I); {@code data} is the image bytes as stored, still encoded by any /F filter.
 */
public record PdfInlineImage(PdfDictionary dictionary, byte[] data) {

    public PdfInlineImage {
        data = data.clone();
    }

    @Override
    public byte[] data() {
        return data.clone();
    }
}
