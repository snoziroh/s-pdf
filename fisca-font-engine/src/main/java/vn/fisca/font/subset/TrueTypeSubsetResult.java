package vn.fisca.font.subset;

import java.util.Collections;
import java.util.Map;
import java.util.TreeMap;

/**
 * A subset TrueType font.
 *
 * @param fontData      the subset SFNT bytes; do not modify
 * @param glyphMapping  original GID to subset GID for every glyph kept, sorted by original GID (iteration order is
 *                      deterministic)
 * @param postScriptName the subset name {@code ABCDEF+BaseName}, as written into the font's name table
 * @param tag           the six-letter prefix of {@code postScriptName}
 */
public record TrueTypeSubsetResult(byte[] fontData, Map<Integer, Integer> glyphMapping, String postScriptName,
                                   String tag) {

    public TrueTypeSubsetResult {
        glyphMapping = Collections.unmodifiableMap(new TreeMap<>(glyphMapping));
    }

    public int glyphCount() {
        return glyphMapping.size();
    }

    /** The subset GID of an original GID; {@code IllegalArgumentException} when the glyph is not in the subset. */
    public int newGlyphId(int originalGlyphId) {
        Integer mapped = glyphMapping.get(originalGlyphId);
        if (mapped == null) {
            throw new IllegalArgumentException("Glyph " + originalGlyphId + " is not in the subset");
        }
        return mapped;
    }
}
