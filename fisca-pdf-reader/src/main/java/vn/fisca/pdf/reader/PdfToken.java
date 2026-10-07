package vn.fisca.pdf.reader;

/**
 * One lexical token. {@code text} holds the lexeme for NUMBER and KEYWORD tokens and the decoded value for NAME;
 * {@code bytes} holds the decoded content of STRING and HEX_STRING tokens.
 */
record PdfToken(Type type, long offset, String text, byte[] bytes) {

    enum Type {
        NUMBER, NAME, STRING, HEX_STRING, ARRAY_START, ARRAY_END, DICT_START, DICT_END,
        TRUE, FALSE, NULL, OBJ, ENDOBJ, STREAM, ENDSTREAM, R,
        /** Any other bare word: xref, trailer, startxref, f, n, content operators... */
        KEYWORD,
        EOF
    }

    static PdfToken of(Type type, long offset) {
        return new PdfToken(type, offset, null, null);
    }

    boolean isKeyword(String word) {
        return type == Type.KEYWORD && word.equals(text);
    }

    /** True for a NUMBER lexeme that is a plain non-negative integer (digits only), as object numbers must be. */
    boolean isUnsignedInteger() {
        if (type != Type.NUMBER) {
            return false;
        }
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c < '0' || c > '9') {
                return false;
            }
        }
        return true;
    }

    @Override
    public String toString() {
        return type + (text != null ? "(" + text + ")" : "") + "@" + offset;
    }
}
