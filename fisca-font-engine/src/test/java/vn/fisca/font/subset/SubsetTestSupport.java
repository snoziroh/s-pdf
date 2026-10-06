package vn.fisca.font.subset;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** Test fixtures: bundled fonts, a hand-built mini TrueType font, and an independent SFNT directory reader. */
final class SubsetTestSupport {

    private SubsetTestSupport() {
    }

    static byte[] bundled(String name) {
        return read(Path.of(System.getProperty("fisca.fonts.dir"), name));
    }

    static byte[] noto(String name) {
        return read(Path.of(System.getProperty("fisca.notofonts.dir"), name));
    }

    private static byte[] read(Path path) {
        try {
            return Files.readAllBytes(path);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    // ---- independent SFNT reader (does not use the engine) -----------------------------------------------

    record TableRecord(String tag, long checksum, int offset, int length) {
    }

    static List<TableRecord> directory(byte[] font) {
        int count = u16(font, 4);
        TableRecord[] records = new TableRecord[count];
        for (int i = 0; i < count; i++) {
            int at = 12 + 16 * i;
            records[i] = new TableRecord(new String(font, at, 4, StandardCharsets.ISO_8859_1), u32(font, at + 4),
                    (int) u32(font, at + 8), (int) u32(font, at + 12));
        }
        return List.of(records);
    }

    static Map<String, byte[]> tables(byte[] font) {
        Map<String, byte[]> tables = new TreeMap<>();
        for (TableRecord record : directory(font)) {
            tables.put(record.tag(), java.util.Arrays.copyOfRange(font, record.offset(),
                    record.offset() + record.length()));
        }
        return tables;
    }

    /** Sum of big-endian uint32 words mod 2^32, zero padded; written independently of the production code. */
    static long checksum(byte[] data, int from, int to) {
        long sum = 0;
        for (int i = from; i < to; i += 4) {
            for (int b = 0; b < 4; b++) {
                int index = i + b;
                long value = index < to ? data[index] & 0xFF : 0;
                sum = (sum + (value << (8 * (3 - b)))) & 0xFFFFFFFFL;
            }
        }
        return sum;
    }

    static int u16(byte[] data, int at) {
        return ((data[at] & 0xFF) << 8) | (data[at + 1] & 0xFF);
    }

    static long u32(byte[] data, int at) {
        return ((long) u16(data, at) << 16) | u16(data, at + 2);
    }

    // ---- mini font ---------------------------------------------------------------------------------------

    /** A 19-byte simple glyph (one contour, one point). */
    static byte[] simpleGlyph(int marker) {
        ByteBuffer b = ByteBuffer.allocate(19);
        b.putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 100).putShort((short) 100);
        b.putShort((short) 0); // endPtsOfContours[0]
        b.putShort((short) 0); // instructionLength
        b.put((byte) 1).putShort((short) marker).putShort((short) marker);
        return b.array();
    }

    /**
     * A composite glyph. {@code flags[i]} are the component's flags without MORE_COMPONENTS (added here);
     * the argument/transform bytes follow from those flags. With {@code instructions} the last component sets
     * WE_HAVE_INSTRUCTIONS and 4 instruction bytes follow.
     */
    static byte[] compositeGlyph(int[] flags, int[] glyphIds, boolean instructions) {
        ByteBuffer b = ByteBuffer.allocate(16384);
        b.putShort((short) -1).putShort((short) 0).putShort((short) 0).putShort((short) 100).putShort((short) 100);
        for (int i = 0; i < flags.length; i++) {
            int f = flags[i];
            if (i < flags.length - 1) {
                f |= 0x0020;
            } else if (instructions) {
                f |= 0x0100;
            }
            b.putShort((short) f).putShort((short) glyphIds[i]);
            if ((f & 1) != 0) {
                b.putShort((short) (10 + i)).putShort((short) (20 + i));
            } else {
                b.put((byte) (10 + i)).put((byte) (20 + i));
            }
            int transform = (f & 0x0008) != 0 ? 2 : (f & 0x0040) != 0 ? 4 : (f & 0x0080) != 0 ? 8 : 0;
            for (int t = 0; t < transform; t++) {
                b.put((byte) (0x40 + t));
            }
        }
        if (instructions) {
            b.putShort((short) 4).put(new byte[]{1, 2, 3, 4});
        }
        return java.util.Arrays.copyOf(b.array(), b.position());
    }

    /** Default tables of a mini font (head, maxp, hhea, hmtx, loca (long), glyf); tests may alter the map. */
    static Map<String, byte[]> miniTables(List<byte[]> glyphs) {
        int n = glyphs.size();
        ByteBuffer glyf = ByteBuffer.allocate(glyphs.stream().mapToInt(g -> (g.length + 3) & ~3).sum());
        ByteBuffer loca = ByteBuffer.allocate(4 * (n + 1));
        for (byte[] glyph : glyphs) {
            loca.putInt(glyf.position());
            glyf.put(glyph);
            glyf.position(glyf.position() + (((glyph.length + 3) & ~3) - glyph.length));
        }
        loca.putInt(glyf.position());

        ByteBuffer head = ByteBuffer.allocate(54);
        head.putInt(0x00010000).putInt(0x00010000).putInt(0).putInt(0x5F0F3CF5).putShort((short) 0)
                .putShort((short) 1000);
        head.position(50);
        head.putShort((short) 1).putShort((short) 0);
        ByteBuffer maxp = ByteBuffer.allocate(32);
        maxp.putInt(0x00010000).putShort((short) n);
        ByteBuffer hhea = ByteBuffer.allocate(36);
        hhea.putInt(0x00010000).putShort((short) 800).putShort((short) -200);
        hhea.position(34);
        hhea.putShort((short) n);
        ByteBuffer hmtx = ByteBuffer.allocate(4 * n);
        for (int i = 0; i < n; i++) {
            hmtx.putShort((short) (500 + i)).putShort((short) (i % 50));
        }
        Map<String, byte[]> tables = new LinkedHashMap<>();
        tables.put("head", head.array());
        tables.put("maxp", maxp.array());
        tables.put("hhea", hhea.array());
        tables.put("hmtx", hmtx.array());
        tables.put("loca", loca.array());
        tables.put("glyf", glyf.array());
        return tables;
    }

    /** Assembles an SFNT without sorting or checksums (the parser ignores both). */
    static byte[] assemble(Map<String, byte[]> tables) {
        int count = tables.size();
        int size = 12 + 16 * count;
        for (byte[] body : tables.values()) {
            size += (body.length + 3) & ~3;
        }
        ByteBuffer out = ByteBuffer.allocate(size);
        out.putInt(0x00010000).putShort((short) count).putShort((short) 0).putShort((short) 0).putShort((short) 0);
        int offset = 12 + 16 * count;
        for (Map.Entry<String, byte[]> table : tables.entrySet()) {
            out.put(table.getKey().getBytes(StandardCharsets.ISO_8859_1)).putInt(0).putInt(offset)
                    .putInt(table.getValue().length);
            int position = out.position();
            out.position(offset).put(table.getValue());
            offset += (table.getValue().length + 3) & ~3;
            out.position(position);
        }
        return out.array();
    }

    static byte[] miniFont(List<byte[]> glyphs) {
        return assemble(miniTables(glyphs));
    }

    /** n glyphs, all empty except the given ones. */
    static List<byte[]> sparse(int n, Map<Integer, byte[]> glyphs) {
        byte[][] all = new byte[n][];
        for (int i = 0; i < n; i++) {
            all[i] = glyphs.getOrDefault(i, new byte[0]);
        }
        return List.of(all);
    }
}
