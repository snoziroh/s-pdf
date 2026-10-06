package vn.fisca.font;

/** Where a glyph's data lies inside the 'glyf' table; {@code length} 0 means the glyph has no outline (a space). */
public record GlyphLocation(long offset, long length) {

    public boolean isEmpty() {
        return length == 0;
    }
}
