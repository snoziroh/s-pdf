package vn.fisca.font;

/**
 * A parsed font as layout sees it: Unicode in, glyphs and design-unit metrics out. Implementations are immutable and
 * thread-safe. Layout code must not depend on how the data was parsed.
 *
 * <p><b>Coverage.</b> {@link #glyphId} returns 0 (.notdef) for a code point the font cannot render. A code point is
 * <em>supported</em> only when the cmap maps it to a glyph in 1..glyphCount-1; glyph 0 is never a real character.
 * Mappings past glyphCount (a damaged font) count as unsupported rather than as an error.
 */
public interface FontFace {

    FontNames names();

    int unitsPerEm();

    int glyphCount();

    /** The glyph for a Unicode code point; 0 when unmapped, out of the Unicode range or a lone surrogate. */
    int glyphId(int codePoint);

    /** Horizontal metrics in design units; {@code IllegalArgumentException} unless 0 <= glyphId < glyphCount. */
    GlyphHorizontalMetrics glyphMetrics(int glyphId);

    /** The glyf header bounds in design units; {@link GlyphBounds#EMPTY} for outline-less glyphs. */
    GlyphBounds glyphBounds(int glyphId);

    FontMetrics metrics();

    default boolean supportsCodePoint(int codePoint) {
        int glyph = glyphId(codePoint);
        return glyph > 0 && glyph < glyphCount();
    }

    /** True when every code point of {@code text} is supported; the empty string is supported. */
    default boolean supportsText(String text) {
        return text.codePoints().allMatch(this::supportsCodePoint);
    }
}
