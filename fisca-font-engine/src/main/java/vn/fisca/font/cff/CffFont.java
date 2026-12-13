package vn.fisca.font.cff;

import vn.fisca.font.FontDataReader;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.UnsupportedFontFormatException;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * A parsed CFF (version 1) font program, the contents of an OpenType 'CFF ' table: name-keyed or CID-keyed, with
 * Type 2 charstrings. Everything the subsetter and the outline scanner need is validated up front: the INDEXes, the
 * Private DICTs and their local subroutines, and the FDSelect of a CID-keyed font. Glyph names, the charset and the
 * encoding are not read, because a PDF CIDFont addresses glyphs by CID and this library maps them itself.
 */
public final class CffFont {

    /** One Font DICT of a CID-keyed font, or the single top-level font of a name-keyed one. */
    record SubFont(CffDict fontDict, CffDict privateDict, byte[] privateBytes, CffIndex localSubrs,
                   int defaultWidthX, int nominalWidthX) {
    }

    private final String name;
    private final CffDict top;
    private final CffIndex globalSubrs;
    private final CffIndex charStrings;
    private final boolean cidKeyed;
    private final List<SubFont> subFonts;
    private final int[] fdSelect;

    private CffFont(String name, CffDict top, CffIndex globalSubrs, CffIndex charStrings, boolean cidKeyed,
                    List<SubFont> subFonts, int[] fdSelect) {
        this.name = name;
        this.top = top;
        this.globalSubrs = globalSubrs;
        this.charStrings = charStrings;
        this.cidKeyed = cidKeyed;
        this.subFonts = subFonts;
        this.fdSelect = fdSelect;
    }

    public static CffFont parse(FontDataReader cff) {
        if (cff.length() < 4) {
            throw new FontFormatException("CFF table too short");
        }
        int major = cff.u8At(0);
        int headerSize = cff.u8At(2);
        if (major == 2) {
            throw new UnsupportedFontFormatException("CFF2 (variable) outlines are not supported");
        }
        if (major != 1) {
            throw new FontFormatException("Unknown CFF major version " + major);
        }
        if (headerSize < 4 || headerSize > cff.length()) {
            throw new FontFormatException("CFF header size " + headerSize + " is invalid");
        }
        CffIndex names = CffIndex.read(cff, headerSize);
        CffIndex topDicts = CffIndex.read(cff, names.end());
        CffIndex strings = CffIndex.read(cff, topDicts.end());
        CffIndex globalSubrs = CffIndex.read(cff, strings.end());
        if (names.count() < 1 || topDicts.count() < 1) {
            throw new FontFormatException("CFF has no font");
        }
        String name = new String(names.bytes(0), StandardCharsets.ISO_8859_1);
        CffDict top = CffDict.parse(topDicts.item(0));
        if (top.intValue(1206, 2) != 2) {
            throw new UnsupportedFontFormatException("CFF charstring type " + top.intValue(1206, 2)
                    + " is not supported");
        }
        if (!top.has(CffDict.CHAR_STRINGS)) {
            throw new FontFormatException("CFF Top DICT has no CharStrings");
        }
        CffIndex charStrings = CffIndex.read(cff, offset(cff, top.intValue(CffDict.CHAR_STRINGS, 0)));
        if (charStrings.count() == 0) {
            throw new FontFormatException("CFF has no glyphs");
        }
        boolean cidKeyed = top.has(CffDict.ROS);
        List<SubFont> subFonts = new ArrayList<>();
        int[] fdSelect;
        if (cidKeyed) {
            if (!top.has(CffDict.FD_ARRAY) || !top.has(CffDict.FD_SELECT)) {
                throw new FontFormatException("CID-keyed CFF lacks FDArray or FDSelect");
            }
            CffIndex fdArray = CffIndex.read(cff, offset(cff, top.intValue(CffDict.FD_ARRAY, 0)));
            if (fdArray.count() == 0 || fdArray.count() > 255) {
                throw new FontFormatException("CFF FDArray holds " + fdArray.count() + " fonts");
            }
            for (int i = 0; i < fdArray.count(); i++) {
                CffDict fontDict = CffDict.parse(fdArray.item(i));
                subFonts.add(subFont(cff, fontDict, fontDict.get(CffDict.PRIVATE)));
            }
            fdSelect = readFdSelect(cff, offset(cff, top.intValue(CffDict.FD_SELECT, 0)), charStrings.count(),
                    fdArray.count());
        } else {
            subFonts.add(subFont(cff, null, top.get(CffDict.PRIVATE)));
            fdSelect = null;
        }
        return new CffFont(name, top, globalSubrs, charStrings, cidKeyed, List.copyOf(subFonts), fdSelect);
    }

    private static int offset(FontDataReader cff, int value) {
        if (value <= 0 || value >= cff.length()) {
            throw new FontFormatException("CFF offset " + value + " outside the table");
        }
        return value;
    }

    private static SubFont subFont(FontDataReader cff, CffDict fontDict, CffDict.Entry privateEntry) {
        if (privateEntry == null) {
            // A font without hints may omit Private; behave as if it were empty.
            return new SubFont(fontDict, CffDict.parse(FontDataReader.of(new byte[0])), new byte[0],
                    CffIndex.empty(cff, 0), 0, 0);
        }
        int size = privateEntry.intAt(0);
        int offset = privateEntry.intAt(1);
        if (size < 0 || offset < 0 || (long) offset + size > cff.length()) {
            throw new FontFormatException("CFF Private DICT " + offset + "+" + size + " outside the table");
        }
        FontDataReader privateData = cff.slice(offset, size);
        byte[] privateBytes = privateData.bytes(size);
        CffDict privateDict = CffDict.parse(cff.slice(offset, size));
        CffIndex localSubrs = CffIndex.empty(cff, 0);
        if (privateDict.has(CffDict.SUBRS)) {
            long subrsAt = (long) offset + privateDict.intValue(CffDict.SUBRS, 0);
            if (privateDict.intValue(CffDict.SUBRS, 0) <= 0 || subrsAt >= cff.length()) {
                throw new FontFormatException("CFF local Subrs offset outside the table");
            }
            localSubrs = CffIndex.read(cff, (int) subrsAt);
        }
        return new SubFont(fontDict, privateDict, privateBytes, localSubrs,
                (int) Math.round(privateDict.numberValue(CffDict.DEFAULT_WIDTH_X, 0)),
                (int) Math.round(privateDict.numberValue(CffDict.NOMINAL_WIDTH_X, 0)));
    }

    private static int[] readFdSelect(FontDataReader cff, int at, int glyphs, int fds) {
        cff.seek(at);
        int format = cff.u8();
        int[] select = new int[glyphs];
        if (format == 0) {
            for (int glyph = 0; glyph < glyphs; glyph++) {
                select[glyph] = cff.u8();
            }
        } else if (format == 3) {
            int ranges = cff.u16();
            if (ranges == 0) {
                throw new FontFormatException("CFF FDSelect format 3 without ranges");
            }
            int first = cff.u16();
            if (first != 0) {
                throw new FontFormatException("CFF FDSelect does not start at glyph 0");
            }
            for (int r = 0; r < ranges; r++) {
                int fd = cff.u8();
                int next = cff.u16();
                if (next <= first || next > glyphs) {
                    throw new FontFormatException("CFF FDSelect range " + first + ".." + next + " is invalid");
                }
                for (int glyph = first; glyph < next; glyph++) {
                    select[glyph] = fd;
                }
                first = next;
            }
            if (first != glyphs) {
                throw new FontFormatException("CFF FDSelect covers " + first + " of " + glyphs + " glyphs");
            }
        } else {
            throw new FontFormatException("CFF FDSelect format " + format + " is not supported");
        }
        for (int fd : select) {
            if (fd >= fds) {
                throw new FontFormatException("CFF FDSelect names font " + fd + " of " + fds);
            }
        }
        return select;
    }

    public String name() {
        return name;
    }

    public boolean cidKeyed() {
        return cidKeyed;
    }

    public int glyphCount() {
        return charStrings.count();
    }

    CffDict top() {
        return top;
    }

    CffIndex globalSubrs() {
        return globalSubrs;
    }

    CffIndex charStrings() {
        return charStrings;
    }

    List<SubFont> subFonts() {
        return subFonts;
    }

    /** The Font DICT a glyph uses; always 0 in a name-keyed font. */
    int fontIndex(int glyph) {
        return fdSelect == null ? 0 : fdSelect[glyph];
    }

    /** The FontMatrix, or the default 1/1000 em matrix. */
    public double[] fontMatrix() {
        double[] matrix = top.numbers(CffDict.FONT_MATRIX);
        return matrix != null && matrix.length == 6 ? matrix : new double[] {0.001, 0, 0, 0.001, 0, 0};
    }

    /** Scans the outline of one glyph. */
    public Type2CharStringScanner.Result scan(int glyph) {
        SubFont font = subFonts.get(fontIndex(glyph));
        return Type2CharStringScanner.scan(charStrings.item(glyph), globalSubrs, font.localSubrs());
    }
}
