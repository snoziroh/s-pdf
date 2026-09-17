package vn.fisca.pdfmaker.font;

import vn.fisca.pdfmaker.api.exception.FontException;

/**
 * Loads and inspects a font program.
 *
 * <p>An implementation added in a later phase may parse TrueType/OpenType
 * metadata, but it must return the source-independent {@link FontFace}
 * model rather than exposing a parser-specific font object.</p>
 */
public interface FontLoader {

    /**
     * Loads a font face from encoded font-program bytes.
     *
     * @param data encoded font bytes
     * @param sourceName optional diagnostic source name; may be {@code null}
     * @return loaded font face
     * @throws FontException when the font cannot be parsed or validated
     */
    FontFace load(
            byte[] data,
            String sourceName
    ) throws FontException;
}