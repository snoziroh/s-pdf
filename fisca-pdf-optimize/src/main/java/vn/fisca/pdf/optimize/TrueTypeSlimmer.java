package vn.fisca.pdf.optimize;

import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Removes from an embedded TrueType program what a PDF viewer never uses: hinting (the {@code fpgm}, {@code prep} and
 * {@code cvt } programs and every glyph's instructions), device tables, layout tables (PDF positions each glyph itself)
 * and the digital signature. Outlines, glyph numbers, metrics and {@code cmap} stay exactly as they are, so text draws
 * and extracts the same. Glyph names ({@code post}) are dropped only for CID fonts, which never look them up.
 */
final class TrueTypeSlimmer {

    private static final Set<String> DROPPED = Set.of(
            "fpgm", "prep", "cvt ", "hdmx", "VDMX", "LTSH", "DSIG", "gasp", "kern", "PCLT",
            "GPOS", "GSUB", "GDEF", "JSTF", "BASE", "MATH", "morx", "mort", "feat", "kerx", "trak", "meta");

    /**
     * Fonts whose outlines are only right after their hinting programs run (FreeType's "tricky" fonts, mostly
     * Chinese, built from strokes placed by instructions); they are left alone.
     */
    private static final String[] TRICKY = {
        "mingli", "pmingli", "dfkai", "dfming", "dfhei", "dfhs", "dfgothic", "dfgyosho", "dfgirl", "dlc",
        "huatian", "cpop", "mingmedium", "ming(for iso10646)"
    };

    private static final int SIMPLE_HEADER = 10;
    private static final int ARG_1_AND_2_ARE_WORDS = 0x0001;
    private static final int WE_HAVE_A_SCALE = 0x0008;
    private static final int MORE_COMPONENTS = 0x0020;
    private static final int WE_HAVE_AN_X_AND_Y_SCALE = 0x0040;
    private static final int WE_HAVE_A_TWO_BY_TWO = 0x0080;
    private static final int WE_HAVE_INSTRUCTIONS = 0x0100;

    private TrueTypeSlimmer() {
    }

    static boolean needsHinting(String fontName) {
        String name = fontName == null ? "" : fontName.toLowerCase(Locale.ROOT);
        int plus = name.indexOf('+');
        if (plus == 6) {
            name = name.substring(plus + 1); // subset tag
        }
        for (String tricky : TRICKY) {
            if (name.startsWith(tricky) || name.contains(tricky)) {
                return true;
            }
        }
        return false;
    }

    /** The slimmed program, or null when it is not a TrueType program this class can rewrite safely. */
    static byte[] slim(byte[] font, boolean cid) {
        try {
            return slimOrThrow(font, cid);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static byte[] slimOrThrow(byte[] font, boolean cid) {
        ByteBuffer in = ByteBuffer.wrap(font);
        int version = in.getInt(0);
        if (version != 0x00010000 && version != 0x74727565) { // 1.0 or 'true'
            return null;
        }
        int count = in.getShort(4) & 0xFFFF;
        Map<String, byte[]> tables = new TreeMap<>();
        for (int i = 0; i < count; i++) {
            int record = 12 + i * 16;
            String tag = new String(font, record, 4, java.nio.charset.StandardCharsets.ISO_8859_1);
            int offset = in.getInt(record + 8);
            int length = in.getInt(record + 12);
            if (offset < 0 || length < 0 || (long) offset + length > font.length) {
                return null;
            }
            byte[] data = new byte[length];
            System.arraycopy(font, offset, data, 0, length);
            tables.put(tag, data);
        }
        byte[] head = tables.get("head");
        byte[] maxp = tables.get("maxp");
        byte[] loca = tables.get("loca");
        byte[] glyf = tables.get("glyf");
        if (head == null || head.length < 54 || maxp == null || maxp.length < 6 || loca == null || glyf == null
                || tables.containsKey("CFF ") || tables.containsKey("CFF2")) {
            return null;
        }
        boolean longOffsets = ByteBuffer.wrap(head).getShort(50) != 0;
        int glyphs = ByteBuffer.wrap(maxp).getShort(4) & 0xFFFF;
        int[] offsets = readLoca(loca, glyphs, longOffsets);
        if (offsets == null) {
            return null;
        }

        ByteArrayOutputStream newGlyf = new ByteArrayOutputStream(glyf.length);
        int[] newOffsets = new int[glyphs + 1];
        for (int g = 0; g < glyphs; g++) {
            newOffsets[g] = newGlyf.size();
            int start = offsets[g];
            int end = offsets[g + 1];
            if (end > start) {
                if (start < 0 || end > glyf.length) {
                    return null;
                }
                byte[] stripped = stripInstructions(glyf, start, end);
                newGlyf.write(stripped, 0, stripped.length);
                if ((newGlyf.size() & 1) != 0) {
                    newGlyf.write(0);
                }
            }
        }
        newOffsets[glyphs] = newGlyf.size();
        if (!longOffsets && newGlyf.size() > 0x1FFFE) {
            return null; // cannot happen when only shrinking, but never write a short loca that overflows
        }

        tables.keySet().removeIf(DROPPED::contains);
        tables.put("glyf", newGlyf.toByteArray());
        tables.put("loca", writeLoca(newOffsets, longOffsets));
        if (cid && tables.containsKey("post") && tables.get("post").length >= 32) {
            byte[] post = new byte[32];
            System.arraycopy(tables.get("post"), 0, post, 0, 32);
            ByteBuffer.wrap(post).putInt(0, 0x00030000); // format 3: no glyph names
            tables.put("post", post);
        }
        return write(tables);
    }

    private static int[] readLoca(byte[] loca, int glyphs, boolean longOffsets) {
        ByteBuffer buffer = ByteBuffer.wrap(loca);
        int entry = longOffsets ? 4 : 2;
        if ((long) (glyphs + 1) * entry > loca.length) {
            return null;
        }
        int[] offsets = new int[glyphs + 1];
        for (int i = 0; i <= glyphs; i++) {
            offsets[i] = longOffsets ? buffer.getInt(i * 4) : (buffer.getShort(i * 2) & 0xFFFF) * 2;
            if (i > 0 && offsets[i] < offsets[i - 1]) {
                return null; // out-of-order loca: glyphs may overlap, keep the program as it is
            }
        }
        return offsets;
    }

    private static byte[] writeLoca(int[] offsets, boolean longOffsets) {
        ByteBuffer out = ByteBuffer.allocate(offsets.length * (longOffsets ? 4 : 2));
        for (int offset : offsets) {
            if (longOffsets) {
                out.putInt(offset);
            } else {
                out.putShort((short) (offset / 2));
            }
        }
        return out.array();
    }

    /** One glyph without its instructions; the bytes after them (flags and coordinates) are copied unchanged. */
    static byte[] stripInstructions(byte[] glyf, int start, int end) {
        ByteBuffer g = ByteBuffer.wrap(glyf, 0, end);
        int contours = g.getShort(start);
        ByteArrayOutputStream out = new ByteArrayOutputStream(end - start);
        if (contours >= 0) {
            int instructionLengthAt = start + SIMPLE_HEADER + contours * 2;
            int length = g.getShort(instructionLengthAt) & 0xFFFF;
            int rest = instructionLengthAt + 2 + length;
            int outlineEnd = contours == 0 ? rest : simpleGlyphEnd(g, start, contours, rest);
            if (outlineEnd > end) {
                throw new IllegalArgumentException("glyph data runs past the glyph");
            }
            out.write(glyf, start, instructionLengthAt - start);
            out.write(0);
            out.write(0);
            out.write(glyf, rest, outlineEnd - rest);
            return out.toByteArray();
        }
        byte[] copy = new byte[end - start];
        System.arraycopy(glyf, start, copy, 0, copy.length);
        ByteBuffer c = ByteBuffer.wrap(copy);
        int at = SIMPLE_HEADER;
        int flags;
        do {
            flags = c.getShort(at) & 0xFFFF;
            c.putShort(at, (short) (flags & ~WE_HAVE_INSTRUCTIONS));
            at += 4 + ((flags & ARG_1_AND_2_ARE_WORDS) != 0 ? 4 : 2);
            if ((flags & WE_HAVE_A_SCALE) != 0) {
                at += 2;
            } else if ((flags & WE_HAVE_AN_X_AND_Y_SCALE) != 0) {
                at += 4;
            } else if ((flags & WE_HAVE_A_TWO_BY_TWO) != 0) {
                at += 8;
            }
            if (at > copy.length) {
                throw new IllegalArgumentException("composite glyph runs past the glyph");
            }
        } while ((flags & MORE_COMPONENTS) != 0);
        // Without instructions the component records are the whole glyph; anything after them was instructions
        // (when the flag was set) or padding.
        byte[] result = new byte[at];
        System.arraycopy(copy, 0, result, 0, at);
        return result;
    }

    /** Where a simple glyph's coordinates end, so the padding after them is not carried over. */
    private static int simpleGlyphEnd(ByteBuffer g, int start, int contours, int flagsAt) {
        int points = (g.getShort(start + SIMPLE_HEADER + (contours - 1) * 2) & 0xFFFF) + 1;
        int at = flagsAt;
        int xBytes = 0;
        int yBytes = 0;
        for (int point = 0; point < points; ) {
            int flag = g.get(at++) & 0xFF;
            int repeat = 1;
            if ((flag & 0x08) != 0) {
                repeat += g.get(at++) & 0xFF;
            }
            int x = (flag & 0x02) != 0 ? 1 : (flag & 0x10) != 0 ? 0 : 2;
            int y = (flag & 0x04) != 0 ? 1 : (flag & 0x20) != 0 ? 0 : 2;
            xBytes += x * repeat;
            yBytes += y * repeat;
            point += repeat;
        }
        return at + xBytes + yBytes;
    }

    private static byte[] write(Map<String, byte[]> tables) {
        int count = tables.size();
        int searchRange = Integer.highestOneBit(count) * 16;
        int entrySelector = Integer.numberOfTrailingZeros(Integer.highestOneBit(count));
        int headerLength = 12 + count * 16;
        int total = headerLength;
        for (byte[] data : tables.values()) {
            total += (data.length + 3) & ~3;
        }
        ByteBuffer out = ByteBuffer.allocate(total);
        out.putInt(0x00010000);
        out.putShort((short) count);
        out.putShort((short) searchRange);
        out.putShort((short) entrySelector);
        out.putShort((short) (count * 16 - searchRange));
        int offset = headerLength;
        int headOffset = -1;
        for (Map.Entry<String, byte[]> table : tables.entrySet()) { // TreeMap: tags in the required order
            byte[] data = table.getValue();
            if (table.getKey().equals("head")) {
                data = data.clone();
                ByteBuffer.wrap(data).putInt(8, 0); // checkSumAdjustment is computed over the whole file below
                table.setValue(data);
                headOffset = offset;
            }
            out.put(table.getKey().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
            out.putInt(checksum(data));
            out.putInt(offset);
            out.putInt(data.length);
            offset += (data.length + 3) & ~3;
        }
        for (byte[] data : tables.values()) {
            out.put(data);
            out.position((out.position() + 3) & ~3);
        }
        byte[] result = out.array();
        if (headOffset >= 0) {
            ByteBuffer.wrap(result).putInt(headOffset + 8, (int) (0xB1B0AFBAL - (checksum(result) & 0xFFFFFFFFL)));
        }
        return result;
    }

    private static int checksum(byte[] data) {
        long sum = 0;
        for (int i = 0; i < data.length; i += 4) {
            long word = 0;
            for (int j = 0; j < 4; j++) {
                word = (word << 8) | (i + j < data.length ? data[i + j] & 0xFF : 0);
            }
            sum += word;
        }
        return (int) sum;
    }
}
