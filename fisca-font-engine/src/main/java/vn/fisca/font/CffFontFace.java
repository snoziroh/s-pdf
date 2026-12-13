package vn.fisca.font;

import vn.fisca.font.cff.CffFont;
import vn.fisca.font.cff.Type2CharStringScanner;

/**
 * An OpenType font with CFF outlines ({@code OTTO}, a 'CFF ' table, usually a {@code .otf} file). Metrics, names and
 * the character map come from the same SFNT tables as for TrueType outlines; the outlines themselves stay in the CFF
 * program, which {@link CffFont} validates when the face is built. CFF2 (variable) outlines are not read.
 */
public final class CffFontFace implements FontFace {

    private final FontNames names;
    private final HeadTable head;
    private final int glyphCount;
    private final HmtxTable hmtx;
    private final CmapTable cmap;
    private final CffFont cff;
    private final FontMetrics metrics;
    private final double toDesignUnits;

    private CffFontFace(SfntFont font) {
        if (!font.hasTable("CFF ")) {
            throw new UnsupportedFontFormatException(font.hasTable("CFF2")
                    ? "CFF2 (variable) outlines are not supported" : "Font has neither 'glyf' nor 'CFF ' outlines");
        }
        this.head = HeadTable.parse(font.table("head"));
        MaxpTable maxp = MaxpTable.parse(font.table("maxp"));
        this.cff = CffFont.parse(font.table("CFF "));
        this.glyphCount = Math.min(maxp.numGlyphs(), cff.glyphCount());
        HheaTable hhea = HheaTable.parse(font.table("hhea"), glyphCount);
        this.hmtx = HmtxTable.parse(font.table("hmtx"), hhea.numberOfHMetrics(), glyphCount);
        this.cmap = CmapTable.parse(font.table("cmap"));
        this.names = font.hasTable("name") ? NameTable.parse(font.table("name")) : FontNames.EMPTY;
        Os2Table os2 = font.hasTable("OS/2") ? Os2Table.parse(font.table("OS/2")) : null;
        PostTable post = font.hasTable("post") ? PostTable.parse(font.table("post")) : PostTable.ABSENT;
        // FontMatrix is normally 1/unitsPerEm, stored as a rounded real (0.000488281 for 2048): snap that to 1.
        double scale = cff.fontMatrix()[0] * head.unitsPerEm();
        this.toDesignUnits = scale > 0 && Double.isFinite(scale) && Math.abs(scale - 1) > 1e-3 ? scale : 1;
        this.metrics = new FontMetrics(head.unitsPerEm(),
                hhea.ascender(), hhea.descender(), hhea.lineGap(), hhea.advanceWidthMax(),
                head.xMin(), head.yMin(), head.xMax(), head.yMax(),
                os2 == null ? 0 : os2.weightClass(), os2 == null ? 0 : os2.widthClass(),
                os2 == null ? 0 : os2.fsSelection(),
                os2 == null ? 0 : os2.typoAscender(), os2 == null ? 0 : os2.typoDescender(),
                os2 == null ? 0 : os2.typoLineGap(), os2 == null ? 0 : os2.winAscent(),
                os2 == null ? 0 : os2.winDescent(), os2 != null && os2.hasMetrics(),
                post.italicAngle(), post.fixedPitch(), os2 == null ? 0 : os2.familyClass(),
                os2 == null ? 0 : os2.xHeight(), os2 == null ? 0 : os2.capHeight());
    }

    static CffFontFace parse(SfntFont font) {
        return new CffFontFace(font);
    }

    @Override
    public FontNames names() {
        return names;
    }

    @Override
    public int unitsPerEm() {
        return head.unitsPerEm();
    }

    @Override
    public int glyphCount() {
        return glyphCount;
    }

    @Override
    public int glyphId(int codePoint) {
        int glyph = cmap.unicode().glyphId(codePoint);
        return glyph < glyphCount ? glyph : 0;
    }

    @Override
    public GlyphHorizontalMetrics glyphMetrics(int glyphId) {
        return hmtx.metrics(glyphId);
    }

    /**
     * The outline's box from its charstring, Bézier control points included; the font's head box when the charstring
     * cannot be read. The contour count is not known for CFF outlines and is reported as 1 for any glyph with points.
     */
    @Override
    public GlyphBounds glyphBounds(int glyphId) {
        if (glyphId < 0 || glyphId >= glyphCount) {
            throw new IllegalArgumentException("Glyph " + glyphId + " outside 0.." + (glyphCount - 1));
        }
        try {
            Type2CharStringScanner.Result outline = cff.scan(glyphId);
            if (outline.empty()) {
                return GlyphBounds.EMPTY;
            }
            return new GlyphBounds(1,
                    (int) Math.floor(outline.xMin() * toDesignUnits), (int) Math.floor(outline.yMin() * toDesignUnits),
                    (int) Math.ceil(outline.xMax() * toDesignUnits), (int) Math.ceil(outline.yMax() * toDesignUnits));
        } catch (FontFormatException unreadable) {
            return new GlyphBounds(1, head.xMin(), head.yMin(), head.xMax(), head.yMax());
        }
    }

    @Override
    public FontMetrics metrics() {
        return metrics;
    }

    /** The CFF font program, for subsetting. */
    public CffFont cff() {
        return cff;
    }
}
