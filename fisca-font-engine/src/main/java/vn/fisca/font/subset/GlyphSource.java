package vn.fisca.font.subset;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.SfntFont;

import java.util.ArrayList;
import java.util.List;

/**
 * Read access to the original font's 'glyf' and 'loca' as raw bytes, plus the component records of composite glyphs.
 * Nothing is decoded beyond what subsetting needs: simple glyphs stay opaque, composites expose where each component
 * glyph index sits so it can be rewritten. Every offset from the font is validated before use.
 */
final class GlyphSource {

    /** One component record of a composite glyph: where its glyph index is stored in the glyph's bytes, and its value. */
    record Component(int fieldOffset, int glyphId) {
    }

    static final int HEADER_LENGTH = 10;

    // Composite glyph flags (OpenType 'glyf' specification). Only the ones that change a record's length are
    // interpreted; the rest are listed because the subsetter copies flags verbatim and must not disturb them.
    static final int ARG_1_AND_2_ARE_WORDS = 0x0001;
    static final int ARGS_ARE_XY_VALUES = 0x0002;
    static final int ROUND_XY_TO_GRID = 0x0004;
    static final int WE_HAVE_A_SCALE = 0x0008;
    static final int MORE_COMPONENTS = 0x0020;
    static final int WE_HAVE_AN_X_AND_Y_SCALE = 0x0040;
    static final int WE_HAVE_A_TWO_BY_TWO = 0x0080;
    static final int WE_HAVE_INSTRUCTIONS = 0x0100;
    static final int USE_MY_METRICS = 0x0200;
    static final int OVERLAP_COMPOUND = 0x0400;
    static final int SCALED_COMPONENT_OFFSET = 0x0800;
    static final int UNSCALED_COMPONENT_OFFSET = 0x1000;

    private final FontDataReader glyf;
    private final FontDataReader loca;
    private final boolean longLoca;
    private final int numGlyphs;

    GlyphSource(SfntFont font) {
        FontDataReader head = font.table("head");
        if (head.length() < 54) {
            throw new FontFormatException("'head' table is " + head.length() + " bytes; at least 54 needed");
        }
        int format = head.i16At(50);
        if (format != 0 && format != 1) {
            throw new FontFormatException("indexToLocFormat " + format + " is neither 0 nor 1");
        }
        FontDataReader maxp = font.table("maxp");
        if (maxp.length() < 6) {
            throw new FontFormatException("'maxp' table is " + maxp.length() + " bytes; at least 6 needed");
        }
        this.longLoca = format == 1;
        this.numGlyphs = maxp.u16At(4);
        if (numGlyphs < 1) {
            throw new FontFormatException("numGlyphs is 0");
        }
        this.glyf = font.table("glyf");
        this.loca = font.table("loca");
        long needed = (long) (numGlyphs + 1) * (longLoca ? 4 : 2);
        if (loca.length() < needed) {
            throw new FontFormatException("'loca' table is " + loca.length() + " bytes; " + needed + " needed for "
                    + numGlyphs + " glyphs");
        }
    }

    int numGlyphs() {
        return numGlyphs;
    }

    private long locaOffset(int index) {
        return longLoca ? loca.u32At(4L * index) : 2L * loca.u16At(2L * index);
    }

    /** A copy of the glyph's bytes; empty for an outline-less glyph. */
    byte[] glyphBytes(int glyphId) {
        if (glyphId < 0 || glyphId >= numGlyphs) {
            throw new FontFormatException("Glyph id " + glyphId + " outside 0.." + (numGlyphs - 1));
        }
        long start = locaOffset(glyphId);
        long end = locaOffset(glyphId + 1);
        if (end < start || end > glyf.length()) {
            throw new FontFormatException("'loca' range " + start + ".." + end + " of glyph " + glyphId
                    + " is invalid for a " + glyf.length() + "-byte 'glyf'");
        }
        int length = (int) (end - start);
        if (length == 0) {
            return new byte[0];
        }
        if (length < HEADER_LENGTH) {
            throw new FontFormatException("Glyph " + glyphId + " has " + length + " bytes, fewer than its "
                    + HEADER_LENGTH + "-byte header");
        }
        return glyf.slice(start, length).bytes(length);
    }

    /**
     * The component records of a glyph, empty for simple and outline-less glyphs. Validates that the records, their
     * arguments and transforms, and the trailing instructions all lie inside the glyph's bytes.
     */
    static List<Component> components(byte[] glyph, int glyphId, int maxComponents) {
        if (glyph.length == 0) {
            return List.of();
        }
        int contours = (short) u16(glyph, 0);
        if (contours >= 0) {
            return List.of();
        }
        List<Component> components = new ArrayList<>();
        int position = HEADER_LENGTH;
        int flags;
        do {
            if (components.size() >= maxComponents) {
                throw new FontFormatException("Composite glyph " + glyphId + " has more than " + maxComponents
                        + " components");
            }
            if (position + 4 > glyph.length) {
                throw new FontFormatException("Composite glyph " + glyphId + " is truncated inside a component record");
            }
            flags = u16(glyph, position);
            components.add(new Component(position + 2, u16(glyph, position + 2)));
            position += 4;
            position += (flags & ARG_1_AND_2_ARE_WORDS) != 0 ? 4 : 2;
            if ((flags & WE_HAVE_A_SCALE) != 0) {
                position += 2;
            } else if ((flags & WE_HAVE_AN_X_AND_Y_SCALE) != 0) {
                position += 4;
            } else if ((flags & WE_HAVE_A_TWO_BY_TWO) != 0) {
                position += 8;
            }
            if (position > glyph.length) {
                throw new FontFormatException("Composite glyph " + glyphId + " is truncated inside a component");
            }
        } while ((flags & MORE_COMPONENTS) != 0);
        if ((flags & WE_HAVE_INSTRUCTIONS) != 0) {
            if (position + 2 > glyph.length) {
                throw new FontFormatException("Composite glyph " + glyphId + " is truncated before its instructions");
            }
            long end = position + 2L + u16(glyph, position);
            if (end > glyph.length) {
                throw new FontFormatException("Composite glyph " + glyphId + " instructions run past the glyph");
            }
        }
        return components;
    }

    static int u16(byte[] data, int at) {
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }
}
