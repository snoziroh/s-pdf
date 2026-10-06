package vn.fisca.font;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Hand-built cmap tables: format selection, formats 4 and 12 and their malformed variants. */
class CmapTableTest {

    private static final class Bytes {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();

        Bytes u16(int value) {
            out.write(value >> 8);
            out.write(value);
            return this;
        }

        Bytes u32(long value) {
            return u16((int) (value >> 16) & 0xFFFF).u16((int) value & 0xFFFF);
        }

        Bytes bytes(byte[] value) {
            out.writeBytes(value);
            return this;
        }

        byte[] toArray() {
            return out.toByteArray();
        }
    }

    /** segments: {start, end, idDelta, idRangeOffset}; glyphIdArray follows the range offsets. */
    private static byte[] format4(int[][] segments, int... glyphIdArray) {
        int segCount = segments.length;
        Bytes b = new Bytes().u16(4).u16(16 + 8 * segCount + 2 * glyphIdArray.length).u16(0).u16(segCount * 2)
                .u16(0).u16(0).u16(0);
        for (int[] s : segments) {
            b.u16(s[1]);
        }
        b.u16(0);
        for (int[] s : segments) {
            b.u16(s[0]);
        }
        for (int[] s : segments) {
            b.u16(s[2] & 0xFFFF);
        }
        for (int[] s : segments) {
            b.u16(s[3]);
        }
        for (int g : glyphIdArray) {
            b.u16(g);
        }
        return b.toArray();
    }

    /** groups: {startCode, endCode, startGlyph}. */
    private static byte[] format12(long declaredGroups, long[][] groups) {
        Bytes b = new Bytes().u16(12).u16(0).u32(16 + 12L * groups.length).u32(0).u32(declaredGroups);
        for (long[] g : groups) {
            b.u32(g[0]).u32(g[1]).u32(g[2]);
        }
        return b.toArray();
    }

    private record Sub(int platform, int encoding, byte[] data) {
    }

    private static FontDataReader cmap(List<Sub> subtables) {
        Bytes b = new Bytes().u16(0).u16(subtables.size());
        long offset = 4 + 8L * subtables.size();
        for (Sub s : subtables) {
            b.u16(s.platform()).u16(s.encoding()).u32(offset);
            offset += s.data().length;
        }
        for (Sub s : subtables) {
            b.bytes(s.data());
        }
        return FontDataReader.of(b.toArray());
    }

    private static final byte[] BMP = format4(new int[][]{{0x41, 0x43, 5 - 0x41, 0}, {0xFFFF, 0xFFFF, 1, 0}});
    private static final byte[] FULL = format12(2, new long[][]{{0x41, 0x43, 50}, {0x1F600, 0x1F601, 90}});

    @Test
    void format4MapsThroughIdDelta() {
        CmapTable.Subtable table = CmapTable.parse(cmap(List.of(new Sub(3, 1, BMP)))).unicode();
        assertThat(table.format()).isEqualTo(4);
        assertThat(table.glyphId('A')).isEqualTo(5);
        assertThat(table.glyphId('C')).isEqualTo(7);
        assertThat(table.glyphId('D')).isZero();
        assertThat(table.glyphId('@')).isZero();
        assertThat(table.glyphId(0xFFFF)).isZero();
        assertThat(table.glyphId(0x1F600)).isZero();
        assertThat(table.glyphId(-1)).isZero();
    }

    @Test
    void format4MapsThroughGlyphIdArrayAndTreatsZeroEntriesAsMissing() {
        byte[] sub = format4(new int[][]{{0x41, 0x43, 100, 4}, {0xFFFF, 0xFFFF, 1, 0}}, 10, 0, 12);
        CmapTable.Subtable table = CmapTable.parse(cmap(List.of(new Sub(3, 1, sub)))).unicode();
        assertThat(table.glyphId('A')).isEqualTo(110);
        assertThat(table.glyphId('B')).as("array entry 0 means missing, delta not applied").isZero();
        assertThat(table.glyphId('C')).isEqualTo(112);
    }

    @Test
    void format4RangeOffsetPastTheTableIsTreatedAsMissing() {
        byte[] sub = format4(new int[][]{{0x41, 0x43, 0, 0x7000}, {0xFFFF, 0xFFFF, 1, 0}});
        assertThat(CmapTable.parse(cmap(List.of(new Sub(3, 1, sub)))).unicode().glyphId('A')).isZero();
    }

    @Test
    void format12MapsSupplementaryCodePoints() {
        CmapTable.Subtable table = CmapTable.parse(cmap(List.of(new Sub(3, 10, FULL)))).unicode();
        assertThat(table.format()).isEqualTo(12);
        assertThat(table.glyphId('B')).isEqualTo(51);
        assertThat(table.glyphId(0x1F601)).isEqualTo(91);
        assertThat(table.glyphId(0x1F602)).isZero();
        assertThat(table.glyphId(0x10FFFF)).isZero();
    }

    @Test
    void prefersFullUnicodeSubtablesRegardlessOfTheirOrder() {
        for (List<Sub> order : List.of(
                List.of(new Sub(3, 1, BMP), new Sub(3, 10, FULL)),
                List.of(new Sub(3, 10, FULL), new Sub(3, 1, BMP)),
                List.of(new Sub(1, 0, BMP), new Sub(3, 1, BMP), new Sub(0, 4, FULL)))) {
            CmapTable.Subtable table = CmapTable.parse(cmap(order)).unicode();
            assertThat(table.format()).isEqualTo(12);
            assertThat(table.glyphId(0x1F600)).isEqualTo(90);
        }
        // Windows BMP beats the legacy Unicode 1.0 encoding.
        CmapTable.Subtable bmp = CmapTable.parse(cmap(List.of(
                new Sub(0, 0, format4(new int[][]{{0x41, 0x41, 900 - 0x41, 0}, {0xFFFF, 0xFFFF, 1, 0}})),
                new Sub(3, 1, BMP)))).unicode();
        assertThat(bmp.platformId()).isEqualTo(3);
        assertThat(bmp.glyphId('A')).isEqualTo(5);
    }

    @Test
    void ignoresNonUnicodeEncodingsAndUnsupportedFormats() {
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(1, 0, BMP)))))
                .isInstanceOf(FontFormatException.class).hasMessageContaining("no Unicode");
        byte[] format6 = new Bytes().u16(6).u16(10).u16(0).u16(0x41).u16(0).toArray();
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 1, format6)))))
                .isInstanceOf(FontFormatException.class);
    }

    @Test
    void fallsBackToTheNextSubtableWhenTheBestIsMalformed() {
        byte[] broken = format12(1_000_000, new long[][]{{0x41, 0x43, 50}});
        CmapTable.Subtable table = CmapTable.parse(cmap(List.of(new Sub(3, 10, broken), new Sub(3, 1, BMP)))).unicode();
        assertThat(table.format()).isEqualTo(4);
        assertThat(table.glyphId('A')).isEqualTo(5);
    }

    @Test
    void malformedSubtablesWithNoFallbackAreRejected() {
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 10, format12(1_000_000, new long[][]{{1, 2, 3}}))))))
                .isInstanceOf(FontFormatException.class);
        // overlapping / unsorted groups
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 10,
                format12(2, new long[][]{{10, 20, 1}, {15, 30, 5}}))))))
                .isInstanceOf(FontFormatException.class);
        // end before start, and beyond U+10FFFF
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 10, format12(1, new long[][]{{20, 10, 1}}))))))
                .isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 10,
                format12(1, new long[][]{{0x10FFFF, 0x110000, 1}}))))))
                .isInstanceOf(FontFormatException.class);
        // format 4: odd segCountX2, zero segments, descending end codes, start after end
        byte[] odd = format4(new int[][]{{0x41, 0x43, 0, 0}, {0xFFFF, 0xFFFF, 1, 0}});
        odd[7] |= 1;
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 1, odd))))).isInstanceOf(FontFormatException.class);
        byte[] descending = format4(new int[][]{{0x50, 0x60, 0, 0}, {0x41, 0x43, 0, 0}});
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 1, descending)))))
                .isInstanceOf(FontFormatException.class);
        byte[] inverted = format4(new int[][]{{0x60, 0x50, 0, 0}});
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 1, inverted)))))
                .isInstanceOf(FontFormatException.class);
        byte[] truncated = new Bytes().u16(4).u16(0).u16(0).u16(0xFFFE).toArray();
        assertThatThrownBy(() -> CmapTable.parse(cmap(List.of(new Sub(3, 1, truncated)))))
                .isInstanceOf(FontFormatException.class);
    }

    @Test
    void tablesThatClaimMoreRecordsThanFitAreRejected() {
        byte[] data = new Bytes().u16(0).u16(0xFFFF).toArray();
        assertThatThrownBy(() -> CmapTable.parse(FontDataReader.of(data))).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> CmapTable.parse(FontDataReader.of(new byte[2]))).isInstanceOf(FontFormatException.class);
        List<Sub> none = new ArrayList<>();
        assertThatThrownBy(() -> CmapTable.parse(cmap(none))).isInstanceOf(FontFormatException.class);
    }

    @Test
    void recordOffsetsOutsideTheTableAreSkipped() {
        byte[] data = new Bytes().u16(0).u16(1).u16(3).u16(1).u32(0xFFFFFFF0L).toArray();
        assertThatThrownBy(() -> CmapTable.parse(FontDataReader.of(data))).isInstanceOf(FontFormatException.class);
    }
}
