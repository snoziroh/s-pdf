package vn.fisca.font;

/** A well-formed font of a kind this engine does not read yet (CFF outlines, collections, ...). */
public class UnsupportedFontFormatException extends FontFormatException {

    public UnsupportedFontFormatException(String message) {
        super(message);
    }
}
