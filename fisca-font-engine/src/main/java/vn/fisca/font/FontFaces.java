package vn.fisca.font;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Loads fonts. Input larger than {@link SfntFont#MAX_FONT_BYTES} is rejected before it is buffered. The returned face
 * holds a private copy of the bytes, so the stream or file can be closed or changed afterwards.
 */
public final class FontFaces {

    private FontFaces() {
    }

    public static FontFace load(Path path) {
        try {
            if (Files.size(path) > SfntFont.MAX_FONT_BYTES) {
                throw new FontFormatException("Font file exceeds the " + SfntFont.MAX_FONT_BYTES + "-byte limit");
            }
            return load(Files.readAllBytes(path));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static FontFace load(byte[] data) {
        return parse(data.clone());
    }

    /** TrueType outlines ('glyf') or CFF outlines ('CFF '), whichever the font has. */
    static FontFace parse(byte[] data) {
        SfntFont font = SfntFont.parse(data);
        return !font.hasTable("glyf") && (font.hasTable("CFF ") || font.hasTable("CFF2"))
                ? CffFontFace.parse(font) : TrueTypeFontFace.parse(font);
    }

    /** Reads the stream to its end; the caller closes it. */
    public static FontFace load(InputStream input) {
        try {
            byte[] data = input.readNBytes(SfntFont.MAX_FONT_BYTES + 1);
            if (data.length > SfntFont.MAX_FONT_BYTES) {
                throw new FontFormatException("Font stream exceeds the " + SfntFont.MAX_FONT_BYTES + "-byte limit");
            }
            return parse(data);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
