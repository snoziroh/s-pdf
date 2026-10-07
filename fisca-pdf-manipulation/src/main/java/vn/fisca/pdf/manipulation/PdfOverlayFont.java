package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.writer.TrueTypePdfFont;

import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.Objects;

/**
 * A font for added text: one of three standard-14 families (WinAnsi, Latin-1 text only, no Vietnamese) or an embedded
 * TrueType font that the writer subsets into a Type0 / CIDFontType2 font with ToUnicode. The same font (same standard
 * name, or same TTF bytes) used on many pages becomes one font object per output document.
 */
public final class PdfOverlayFont {

    public enum Standard {
        HELVETICA("Helvetica"),
        TIMES_ROMAN("Times-Roman"),
        COURIER("Courier");

        private final String baseFont;

        Standard(String baseFont) {
            this.baseFont = baseFont;
        }

        public String baseFont() {
            return baseFont;
        }
    }

    private static final Charset WIN_ANSI = Charset.forName("windows-1252");

    /** AFM advance widths of ASCII 32..126 (1000 units/em). */
    private static final int[] HELVETICA = {278, 278, 355, 556, 556, 889, 667, 191, 333, 333, 389, 584, 278, 333, 278, 278,
            556, 556, 556, 556, 556, 556, 556, 556, 556, 556, 278, 278, 584, 584, 584, 556, 1015, 667, 667, 722, 722, 667,
            611, 778, 722, 278, 500, 667, 556, 833, 722, 778, 667, 778, 722, 667, 611, 722, 667, 944, 667, 667, 611, 278,
            278, 278, 469, 556, 333, 556, 556, 500, 556, 556, 278, 556, 556, 222, 222, 500, 222, 833, 556, 556, 556, 556,
            333, 500, 278, 556, 500, 722, 500, 500, 500, 334, 260, 334, 584};
    private static final int[] TIMES = {250, 333, 408, 500, 500, 833, 778, 180, 333, 333, 500, 564, 250, 333, 250, 278,
            500, 500, 500, 500, 500, 500, 500, 500, 500, 500, 278, 278, 564, 564, 564, 444, 921, 722, 667, 667, 722, 611,
            556, 722, 722, 333, 389, 722, 611, 889, 722, 722, 556, 722, 667, 556, 611, 722, 722, 944, 722, 722, 611, 333,
            278, 333, 469, 500, 333, 444, 500, 444, 500, 444, 333, 500, 500, 278, 278, 500, 278, 778, 500, 500, 500, 500,
            333, 389, 278, 500, 500, 722, 500, 500, 444, 480, 200, 480, 541};

    private final String key;
    private final Standard standard;
    private final byte[] trueTypeData;
    private final TrueTypePdfFont trueType;

    private PdfOverlayFont(String key, Standard standard, byte[] trueTypeData, TrueTypePdfFont trueType) {
        this.key = key;
        this.standard = standard;
        this.trueTypeData = trueTypeData;
        this.trueType = trueType;
    }

    public static PdfOverlayFont standard(Standard font) {
        Objects.requireNonNull(font, "font");
        return new PdfOverlayFont("std:" + font.baseFont(), font, null, null);
    }

    /** @throws vn.fisca.font.FontFormatException when the data is not a usable TrueType font */
    public static PdfOverlayFont trueType(byte[] fontData) {
        Objects.requireNonNull(fontData, "fontData");
        try {
            String hash = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(fontData));
            return new PdfOverlayFont("ttf:" + hash, null, fontData.clone(), TrueTypePdfFont.create(fontData));
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
    }

    /** Width of {@code text} at {@code size}, in the size's units. Standard fonts: exact for ASCII, approximate beyond. */
    public double width(String text, double size) {
        if (!(size > 0) || !Double.isFinite(size)) {
            throw new IllegalArgumentException("Font size must be positive and finite: " + size);
        }
        if (trueType != null) {
            return trueType.textWidth(text, size);
        }
        long units = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (standard == Standard.COURIER) {
                units += 600;
            } else if (c >= 32 && c <= 126) {
                units += (standard == Standard.HELVETICA ? HELVETICA : TIMES)[c - 32];
            } else {
                units += standard == Standard.HELVETICA ? 556 : 500;
            }
        }
        return units * size / 1000.0;
    }

    public boolean isEmbedded() {
        return trueType != null;
    }

    String key() {
        return key;
    }

    Standard standard() {
        return standard;
    }

    int embeddedBytes() {
        return trueTypeData == null ? 0 : trueTypeData.length;
    }

    TrueTypePdfFont trueTypeFont() {
        return trueType;
    }

    /** Bytes of {@code text} for a standard font's content stream (WinAnsi). */
    static byte[] winAnsi(String text) {
        var encoder = WIN_ANSI.newEncoder();
        for (int i = 0; i < text.length(); i++) {
            if (!encoder.canEncode(text.charAt(i))) {
                throw new IllegalArgumentException("U+%04X cannot be drawn with a standard font (WinAnsi only); use a TrueType font"
                        .formatted((int) text.charAt(i)));
            }
        }
        return text.getBytes(WIN_ANSI);
    }
}
