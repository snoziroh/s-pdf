package vn.fisca.pdf.writer;

import vn.fisca.font.FontFace;
import vn.fisca.font.FontMetrics;
import vn.fisca.font.GlyphBounds;

/**
 * The FontDescriptor numbers for a font, all in PDF glyph space (1000 units per em). Sources and rules, in order:
 *
 * <ul>
 *   <li><b>FontBBox</b>: head xMin/yMin/xMax/yMax.</li>
 *   <li><b>Ascent / Descent</b>: OS/2 typo metrics if the table has them and they are not both 0; else hhea;
 *       else OS/2 win metrics (winDescent is a positive magnitude and is negated).</li>
 *   <li><b>CapHeight</b>: OS/2 sCapHeight (version 2+) if positive; else the top of the glyph for 'H'; else Ascent.</li>
 *   <li><b>ItalicAngle</b>: post italicAngle; 0 without a post table.</li>
 *   <li><b>StemV</b>: TrueType has no stem data and viewers use it only as a hint when substituting, so it is
 *       estimated from the OS/2 weight class (400 when absent): {@code 50 + (weight / 65)^2}, rounded.</li>
 *   <li><b>Flags</b>: Nonsymbolic always (the font is used through its Unicode cmap, never as a symbol font);
 *       FixedPitch from post; Serif when the OS/2 family class is 1-5 or 7; Script when it is 10; Italic when
 *       fsSelection bit 0 is set or the italic angle is not 0. Never Symbolic. ForceBold, AllCap and SmallCap are
 *       not set: they are rendering hints no source in the font determines.</li>
 * </ul>
 *
 * Scaling is {@code round-half-up(value * 1000 / unitsPerEm)}, exact in integer arithmetic.
 */
record FontDescriptorValues(int flags, int xMin, int yMin, int xMax, int yMax, double italicAngle,
                            int ascent, int descent, int capHeight, int stemV) {

    static final int FIXED_PITCH = 1;
    static final int SERIF = 1 << 1;
    static final int SYMBOLIC = 1 << 2;
    static final int SCRIPT = 1 << 3;
    static final int NONSYMBOLIC = 1 << 5;
    static final int ITALIC = 1 << 6;

    static FontDescriptorValues of(FontFace face) {
        FontMetrics m = face.metrics();
        int upem = face.unitsPerEm();

        int ascent;
        int descent;
        if (m.hasOs2Metrics() && (m.typoAscender() != 0 || m.typoDescender() != 0)) {
            ascent = m.typoAscender();
            descent = m.typoDescender();
        } else if (m.ascender() != 0 || m.descender() != 0) {
            ascent = m.ascender();
            descent = m.descender();
        } else {
            ascent = m.winAscent();
            descent = -m.winDescent();
        }

        int capHeight = m.capHeight();
        if (capHeight <= 0 && face.supportsCodePoint('H')) {
            GlyphBounds h = face.glyphBounds(face.glyphId('H'));
            capHeight = h.isEmpty() ? 0 : h.yMax();
        }
        if (capHeight <= 0) {
            capHeight = ascent;
        }

        int flags = NONSYMBOLIC;
        int familyGroup = m.familyClass() >> 8;
        if (m.fixedPitch()) {
            flags |= FIXED_PITCH;
        }
        if ((familyGroup >= 1 && familyGroup <= 5) || familyGroup == 7) {
            flags |= SERIF;
        }
        if (familyGroup == 10) {
            flags |= SCRIPT;
        }
        if ((m.fsSelection() & 1) != 0 || m.italicAngle() != 0) {
            flags |= ITALIC;
        }

        double weight = m.weightClass() > 0 ? m.weightClass() : 400;
        int stemV = (int) Math.round(50 + (weight / 65) * (weight / 65));

        return new FontDescriptorValues(flags,
                scale(m.xMin(), upem), scale(m.yMin(), upem), scale(m.xMax(), upem), scale(m.yMax(), upem),
                m.italicAngle(), scale(ascent, upem), scale(descent, upem), scale(capHeight, upem), stemV);
    }

    /** Font design units to PDF's 1000-unit em, rounding halves up. */
    static int scale(int value, int unitsPerEm) {
        return Math.toIntExact(Math.floorDiv(2000L * value + unitsPerEm, 2L * unitsPerEm));
    }
}
