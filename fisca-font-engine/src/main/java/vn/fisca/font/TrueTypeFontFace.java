package vn.fisca.font;

/**
 * A TrueType-outline font parsed from SFNT data. Required tables: head, maxp, hhea, hmtx, cmap, loca, glyf. Optional:
 * name (names are empty without it) and OS/2. Parsing validates everything up front, so a constructed face does not
 * fail later on lookups (except {@link #glyphBounds} reading a damaged glyph header).
 */
public final class TrueTypeFontFace implements FontFace {

    private final FontNames names;
    private final HeadTable head;
    private final MaxpTable maxp;
    private final HheaTable hhea;
    private final HmtxTable hmtx;
    private final CmapTable cmap;
    private final LocaTable loca;
    private final GlyfTable glyf;
    private final Os2Table os2;
    private final FontMetrics metrics;

    private TrueTypeFontFace(SfntFont font) {
        if (!font.hasTable("glyf") && (font.hasTable("CFF ") || font.hasTable("CFF2"))) {
            throw new UnsupportedFontFormatException("CFF/CFF2 outlines are read by CffFontFace, not TrueTypeFontFace");
        }
        this.head = HeadTable.parse(font.table("head"));
        this.maxp = MaxpTable.parse(font.table("maxp"));
        this.hhea = HheaTable.parse(font.table("hhea"), maxp.numGlyphs());
        this.hmtx = HmtxTable.parse(font.table("hmtx"), hhea.numberOfHMetrics(), maxp.numGlyphs());
        this.cmap = CmapTable.parse(font.table("cmap"));
        FontDataReader glyfData = font.table("glyf");
        this.loca = LocaTable.parse(font.table("loca"), head.indexToLocFormat(), maxp.numGlyphs(), glyfData.length());
        this.glyf = new GlyfTable(glyfData, loca);
        this.names = font.hasTable("name") ? NameTable.parse(font.table("name")) : FontNames.EMPTY;
        this.os2 = font.hasTable("OS/2") ? Os2Table.parse(font.table("OS/2")) : null;
        PostTable post = font.hasTable("post") ? PostTable.parse(font.table("post")) : PostTable.ABSENT;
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

    static TrueTypeFontFace parse(byte[] data) {
        return parse(SfntFont.parse(data));
    }

    static TrueTypeFontFace parse(SfntFont font) {
        return new TrueTypeFontFace(font);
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
        return maxp.numGlyphs();
    }

    @Override
    public int glyphId(int codePoint) {
        int glyph = cmap.unicode().glyphId(codePoint);
        return glyph < maxp.numGlyphs() ? glyph : 0;
    }

    @Override
    public GlyphHorizontalMetrics glyphMetrics(int glyphId) {
        return hmtx.metrics(glyphId);
    }

    @Override
    public GlyphBounds glyphBounds(int glyphId) {
        return glyf.bounds(glyphId);
    }

    @Override
    public FontMetrics metrics() {
        return metrics;
    }

    /** Offset and length of the glyph inside 'glyf', for the later subsetting phase. */
    public GlyphLocation glyphLocation(int glyphId) {
        return loca.glyphLocation(glyphId);
    }

    /** The head table's bounding box and flags; exposed for the PDF font descriptor work to come. */
    public HeadTable head() {
        return head;
    }

    /** Platform, encoding and format of the cmap subtable in use, e.g. {@code 3/1 format 4}. */
    public String cmapDescription() {
        CmapTable.Subtable subtable = cmap.unicode();
        return subtable.platformId() + "/" + subtable.encodingId() + " format " + subtable.format();
    }
}
