package vn.fisca.pdf.extract;

import java.util.HashMap;
import java.util.Map;

/**
 * Reads the 'cmap' table of an embedded TrueType/OpenType font program, just enough to map glyph ids back to
 * Unicode (for Type 0 fonts without /ToUnicode) and character codes to glyph ids (symbolic simple fonts).
 * Malformed data gives an empty result instead of an error.
 */
final class TrueTypeCmap {

    /** Unicode by glyph id (first code point found wins), from a Unicode subtable. */
    final Map<Integer, String> unicodeByGlyph = new HashMap<>();
    /** Glyph id by code from a (3,0) symbol subtable, codes as stored (often 0xF000 + byte). */
    final Map<Integer, Integer> symbolGlyphs = new HashMap<>();
    /** Glyph id by code from a (1,0) Macintosh subtable. */
    final Map<Integer, Integer> macGlyphs = new HashMap<>();

    private final byte[] data;

    private TrueTypeCmap(byte[] data) {
        this.data = data;
    }

    static TrueTypeCmap parse(byte[] font) {
        TrueTypeCmap result = new TrueTypeCmap(font);
        try {
            result.read();
        } catch (RuntimeException e) {
            result.unicodeByGlyph.clear();
            result.symbolGlyphs.clear();
            result.macGlyphs.clear();
        }
        return result;
    }

    private void read() {
        if (data.length < 12) {
            return;
        }
        int tables = u16(4);
        int cmap = -1;
        for (int i = 0; i < tables; i++) {
            int record = 12 + i * 16;
            if (record + 16 > data.length) {
                return;
            }
            if (data[record] == 'c' && data[record + 1] == 'm' && data[record + 2] == 'a' && data[record + 3] == 'p') {
                cmap = (int) u32(record + 8);
            }
        }
        if (cmap < 0 || cmap + 4 > data.length) {
            return;
        }
        int count = u16(cmap + 2);
        int unicodeOffset = -1;
        int unicodeRank = -1;
        for (int i = 0; i < count; i++) {
            int record = cmap + 4 + i * 8;
            int platform = u16(record);
            int encoding = u16(record + 2);
            int offset = cmap + (int) u32(record + 4);
            int rank = platform == 3 && encoding == 10 ? 4 : platform == 0 ? 3 : platform == 3 && encoding == 1 ? 2 : -1;
            if (rank > unicodeRank) {
                unicodeRank = rank;
                unicodeOffset = offset;
            }
            if (platform == 3 && encoding == 0) {
                readSubtable(offset, symbolGlyphs);
            } else if (platform == 1 && encoding == 0) {
                readSubtable(offset, macGlyphs);
            }
        }
        if (unicodeOffset >= 0) {
            Map<Integer, Integer> glyphs = new HashMap<>();
            readSubtable(unicodeOffset, glyphs);
            glyphs.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .forEach(e -> {
                        if (e.getValue() != 0) {
                            unicodeByGlyph.putIfAbsent(e.getValue(), new String(Character.toChars(e.getKey())));
                        }
                    });
        }
    }

    private void readSubtable(int offset, Map<Integer, Integer> out) {
        int format = u16(offset);
        switch (format) {
            case 0 -> {
                for (int code = 0; code < 256; code++) {
                    out.put(code, data[offset + 6 + code] & 0xFF);
                }
            }
            case 4 -> {
                int segments = u16(offset + 6) / 2;
                int ends = offset + 14;
                int starts = ends + segments * 2 + 2;
                int deltas = starts + segments * 2;
                int rangeOffsets = deltas + segments * 2;
                for (int s = 0; s < segments; s++) {
                    int end = u16(ends + s * 2);
                    int start = u16(starts + s * 2);
                    int delta = (short) u16(deltas + s * 2);
                    int rangeOffset = u16(rangeOffsets + s * 2);
                    if (start > end || end == 0xFFFF && start == 0xFFFF) {
                        continue;
                    }
                    for (int code = start; code <= end && code < 0xFFFF; code++) {
                        int glyph;
                        if (rangeOffset == 0) {
                            glyph = (code + delta) & 0xFFFF;
                        } else {
                            int at = rangeOffsets + s * 2 + rangeOffset + (code - start) * 2;
                            if (at + 2 > data.length) {
                                continue;
                            }
                            glyph = u16(at);
                            if (glyph != 0) {
                                glyph = (glyph + delta) & 0xFFFF;
                            }
                        }
                        if (glyph != 0) {
                            out.put(code, glyph);
                        }
                    }
                }
            }
            case 6 -> {
                int first = u16(offset + 6);
                int entries = u16(offset + 8);
                for (int i = 0; i < entries; i++) {
                    out.put(first + i, u16(offset + 10 + i * 2));
                }
            }
            case 12 -> {
                long groups = u32(offset + 12);
                for (long g = 0; g < groups && g < 100_000; g++) {
                    int group = (int) (offset + 16 + g * 12);
                    long start = u32(group);
                    long end = u32(group + 4);
                    long glyph = u32(group + 8);
                    for (long code = start; code <= end && code <= 0x10FFFF && code - start < 65_536; code++) {
                        out.put((int) code, (int) (glyph + code - start));
                    }
                }
            }
            default -> {
            }
        }
    }

    private int u16(int at) {
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    private long u32(int at) {
        return ((long) u16(at) << 16) | u16(at + 2);
    }
}
