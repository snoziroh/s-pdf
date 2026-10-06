package vn.fisca.pdf.writer;

/** Turns text into the two-byte character codes (big-endian CIDs) a Type0 Identity-H font expects. */
final class PdfTextEncoder {

    private PdfTextEncoder() {
    }

    /**
     * Encodes by code point, never by char. All characters are checked first, so text with a missing glyph leaves the
     * assignment untouched.
     */
    static byte[] encode(String text, CidAssignment cids) {
        text.codePoints().forEach(cids::requireSupported);
        byte[] codes = new byte[Math.multiplyExact(2, text.codePointCount(0, text.length()))];
        int at = 0;
        for (int offset = 0; offset < text.length(); ) {
            int codePoint = text.codePointAt(offset);
            offset += Character.charCount(codePoint);
            int cid = cids.cidFor(codePoint);
            codes[at++] = (byte) (cid >> 8);
            codes[at++] = (byte) cid;
        }
        return codes;
    }
}
