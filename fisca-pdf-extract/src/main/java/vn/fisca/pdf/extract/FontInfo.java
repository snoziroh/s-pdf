package vn.fisca.pdf.extract;

/**
 * What a text consumer needs to know about the font a glyph was drawn with.
 *
 * @param family    a readable family name with subset prefix and style suffixes removed, e.g. "Times New Roman"
 * @param baseFont  the /BaseFont as stored, subset prefix removed
 * @param bold      bold by name, /FontWeight, /Flags ForceBold or fill-and-stroke rendering
 * @param italic    italic by name, /Flags or /ItalicAngle
 * @param serif     serif by /Flags or a known serif family
 * @param monospace fixed pitch by /Flags or a known monospaced family
 */
public record FontInfo(String family, String baseFont, boolean bold, boolean italic, boolean serif,
                       boolean monospace) {

    static final FontInfo UNKNOWN = new FontInfo("Arial", "Unknown", false, false, false, false);

    FontInfo withFamily(String newFamily) {
        return new FontInfo(newFamily, baseFont, bold, italic, serif, monospace);
    }

    FontInfo withBold() {
        return bold ? this : new FontInfo(family, baseFont, true, italic, serif, monospace);
    }
}
