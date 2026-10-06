package vn.fisca.font;

/** The font data is malformed, truncated or violates a documented limit. Never thrown for a valid font. */
public class FontFormatException extends RuntimeException {

    public FontFormatException(String message) {
        super(message);
    }

    public FontFormatException(String message, Throwable cause) {
        super(message, cause);
    }
}
