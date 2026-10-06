package vn.fisca.font;

/**
 * The 'glyf' header of one glyph, in font design units. {@code numberOfContours} is negative for a composite glyph.
 * A glyph without outline data (such as a space) is {@link #EMPTY}.
 */
public record GlyphBounds(int numberOfContours, int xMin, int yMin, int xMax, int yMax) {

    public static final GlyphBounds EMPTY = new GlyphBounds(0, 0, 0, 0, 0);

    public boolean isComposite() {
        return numberOfContours < 0;
    }

    public boolean isEmpty() {
        return this.equals(EMPTY);
    }
}
