package vn.fisca.font.subset;

import vn.fisca.font.FontFormatException;
import vn.fisca.font.SfntFont;

import java.nio.ByteBuffer;
import java.util.Map;
import java.util.SortedSet;

/**
 * Builds the subset 'glyf' and 'loca'. Glyphs are laid out in new-GID order. Simple glyphs are copied byte for byte;
 * composite glyphs are copied byte for byte except that each component's glyph index is replaced by its new GID, so
 * flags, arguments, transforms and instructions are untouched. Every glyph starts on a 4-byte boundary (padding is
 * zero bytes); outline-less glyphs take no space. 'loca' is always the long format (uint32 offsets), which is why
 * the subset's head.indexToLocFormat is 1.
 */
final class GlyfSubsetBuilder {

    record Result(byte[] glyf, byte[] loca) {
    }

    private GlyfSubsetBuilder() {
    }

    static Result build(GlyphSource source, SortedSet<Integer> oldGlyphIds, Map<Integer, Integer> newGlyphIds,
                        int maxComponents) {
        int count = oldGlyphIds.size();
        byte[][] glyphs = new byte[count][];
        long total = 0;
        int index = 0;
        for (int oldId : oldGlyphIds) {
            byte[] bytes = source.glyphBytes(oldId);
            for (GlyphSource.Component component : GlyphSource.components(bytes, oldId, maxComponents)) {
                Integer mapped = newGlyphIds.get(component.glyphId());
                if (mapped == null) {
                    throw new IllegalStateException("Component glyph " + component.glyphId() + " of glyph " + oldId
                            + " is missing from the subset");
                }
                bytes[component.fieldOffset()] = (byte) (mapped >> 8);
                bytes[component.fieldOffset() + 1] = (byte) (int) mapped;
            }
            glyphs[index++] = bytes;
            total += padded(bytes.length);
            if (total > SfntFont.MAX_FONT_BYTES) {
                throw new FontFormatException("Subset 'glyf' exceeds the " + SfntFont.MAX_FONT_BYTES + "-byte limit");
            }
        }
        ByteBuffer glyf = ByteBuffer.allocate((int) total);
        ByteBuffer loca = ByteBuffer.allocate(4 * (count + 1));
        for (byte[] glyph : glyphs) {
            loca.putInt(glyf.position());
            glyf.put(glyph);
            glyf.position(glyf.position() + (padded(glyph.length) - glyph.length)); // zero padding
        }
        loca.putInt(glyf.position());
        return new Result(glyf.array(), loca.array());
    }

    private static int padded(int length) {
        return (length + 3) & ~3;
    }
}
