package vn.fisca.pdf.reader;

import java.nio.charset.StandardCharsets;

/**
 * Decodes PDF "text strings" (document metadata, outline titles...): UTF-16BE or UTF-16LE with a byte-order mark,
 * UTF-8 with a BOM (PDF 2.0), otherwise PDFDocEncoding. Not for text shown by content streams, which uses font encodings.
 */
public final class PdfTextStrings {

    /** PDFDocEncoding for 0x18-0x1F, 0x80-0xA0 (ISO 32000-1 Annex D.2); everything else equals ISO-8859-1. */
    private static final String LOW = "˘ˇˆ˙˝˛˚˜";
    private static final char[] HIGH = {
            '•', '†', '‡', '…', '—', '–', 'ƒ', '⁄',
            '‹', '›', '−', '‰', '„', '“', '”', '‘',
            '’', '‚', '™', 'ﬁ', 'ﬂ', 'Ł', 'Œ', 'Š',
            'Ÿ', 'Ž', 'ı', 'ł', 'œ', 'š', 'ž', '�',
            '€'};

    private PdfTextStrings() {
    }

    public static String decode(byte[] bytes) {
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        StringBuilder out = new StringBuilder(bytes.length);
        for (byte value : bytes) {
            int c = value & 0xFF;
            if (c >= 0x18 && c <= 0x1F) {
                out.append(LOW.charAt(c - 0x18));
            } else if (c >= 0x80 && c <= 0xA0) {
                out.append(HIGH[c - 0x80]);
            } else {
                out.append((char) c);
            }
        }
        return out.toString();
    }
}
