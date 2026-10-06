package vn.fisca.font.subset;

import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFormatException;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Closure and rewriting on hand-built fonts (every flag layout, nesting, sparse ids) and the failure modes of hostile
 * fonts: each ends in a {@link FontFormatException} or {@link IllegalArgumentException}, never another exception.
 */
class CompositeAndMalformedFontTest {

    private static final int WORDS_XY = 0x0003;      // ARG_1_AND_2_ARE_WORDS | ARGS_ARE_XY_VALUES
    private static final int BYTES_XY = 0x0002;      // ARGS_ARE_XY_VALUES with byte arguments
    private static final int SCALE = 0x0008;
    private static final int XY_SCALE = 0x0040;
    private static final int TWO_BY_TWO = 0x0080;
    private static final int USE_MY_METRICS = 0x0200;
    private static final int OVERLAP = 0x0400;
    private static final int SCALED_OFFSET = 0x0800;

    // ---- closure, renumbering, byte-exact rewriting ---------------------------------------------------------

    @Test
    void nestedCompositesAreClosedTransitivelyAndComponentIdsAreRewritten() {
        byte[] g17 = SubsetTestSupport.simpleGlyph(17);
        byte[] g18 = SubsetTestSupport.simpleGlyph(18);
        byte[] g900 = SubsetTestSupport.simpleGlyph(900);
        byte[] g950 = SubsetTestSupport.compositeGlyph(
                new int[]{WORDS_XY | SCALE, BYTES_XY | XY_SCALE | USE_MY_METRICS, WORDS_XY | TWO_BY_TWO | OVERLAP
                        | SCALED_OFFSET}, new int[]{900, 17, 18}, true);
        byte[] g960 = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY, BYTES_XY}, new int[]{950, 18}, false);
        byte[] font = SubsetTestSupport.miniFont(SubsetTestSupport.sparse(1000, Map.of(
                17, g17, 18, g18, 900, g900, 950, g950, 960, g960)));

        TrueTypeSubsetResult result = TrueTypeSubsetter.of(font).subset(List.of(960), Map.of(), "Mini");

        assertThat(result.glyphMapping()).containsExactlyInAnyOrderEntriesOf(
                Map.of(0, 0, 17, 1, 18, 2, 900, 3, 950, 4, 960, 5));
        Map<String, byte[]> tables = SubsetTestSupport.tables(result.fontData());
        assertThat(SubsetTestSupport.u16(tables.get("maxp"), 4)).isEqualTo(6);
        assertThat(SubsetTestSupport.u16(tables.get("hhea"), 34)).isEqualTo(6);
        assertThat(tables.get("hmtx")).hasSize(24);

        byte[] glyf = tables.get("glyf");
        byte[] loca = tables.get("loca");
        // The simple glyphs are byte-identical copies.
        assertThat(glyph(glyf, loca, 1)).startsWith(g17).endsWith(new byte[glyph(glyf, loca, 1).length - g17.length]);
        assertThat(glyph(glyf, loca, 3)).startsWith(g900);
        // The composites differ from the originals exactly at their component glyph-id fields.
        byte[] rewritten950 = Arrays.copyOf(glyph(glyf, loca, 4), g950.length);
        assertThat(componentIds(rewritten950)).containsExactly(3, 1, 2);
        assertThat(componentIds(glyph(glyf, loca, 5))).containsExactly(4, 2);
        assertThat(componentIds(g950)).as("the original is untouched").containsExactly(900, 17, 18);
        // Flags, arguments, transforms and instructions of every component are intact.
        assertThat(withoutIds(g950)).isEqualTo(withoutIds(rewritten950));

        // Advances and bearings are copied per glyph.
        byte[] hmtx = tables.get("hmtx");
        int[] oldIds = {0, 17, 18, 900, 950, 960};
        for (int i = 0; i < oldIds.length; i++) {
            assertThat(SubsetTestSupport.u16(hmtx, 4 * i)).as("advance of old glyph %d", oldIds[i])
                    .isEqualTo(500 + oldIds[i]);
            assertThat(SubsetTestSupport.u16(hmtx, 4 * i + 2)).isEqualTo(oldIds[i] % 50);
        }
    }

    @Test
    void glyphsStartOnFourByteBoundariesAndEmptyGlyphsTakeNoSpace() {
        byte[] font = SubsetTestSupport.miniFont(SubsetTestSupport.sparse(10, Map.of(
                2, SubsetTestSupport.simpleGlyph(2), 5, SubsetTestSupport.simpleGlyph(5))));
        TrueTypeSubsetResult result = TrueTypeSubsetter.of(font).subset(List.of(2, 3, 5), Map.of(), "Mini");
        byte[] loca = SubsetTestSupport.tables(result.fontData()).get("loca");
        assertThat(result.glyphCount()).isEqualTo(4);
        long[] offsets = new long[5];
        for (int i = 0; i < 5; i++) {
            offsets[i] = SubsetTestSupport.u32(loca, 4 * i);
            assertThat(offsets[i] % 4).isZero();
        }
        assertThat(offsets).containsExactly(0, 0, 20, 20, 40); // .notdef empty, glyph 2, empty glyph 3, glyph 5
    }

    @Test
    void anEmptyRequestStillKeepsNotdef() {
        byte[] font = SubsetTestSupport.miniFont(SubsetTestSupport.sparse(5, Map.of(
                0, SubsetTestSupport.simpleGlyph(0))));
        TrueTypeSubsetResult result = TrueTypeSubsetter.of(font).subset(List.of(), Map.of(), "Mini");
        assertThat(result.glyphMapping()).containsExactlyEntriesOf(Map.of(0, 0));
        assertThat(SubsetTestSupport.checksum(result.fontData(), 0, result.fontData().length)).isEqualTo(0xB1B0AFBAL);
    }

    // ---- hostile input ---------------------------------------------------------------------------------------

    private static byte[] withGlyphs(Map<Integer, byte[]> glyphs, int count) {
        return SubsetTestSupport.miniFont(SubsetTestSupport.sparse(count, glyphs));
    }

    private static void assertRejected(byte[] font, List<Integer> used) {
        assertThatThrownBy(() -> TrueTypeSubsetter.of(font).subset(used, Map.of(), "Mini"))
                .isInstanceOf(FontFormatException.class);
    }

    @Test
    void compositeCyclesAreRejectedNotLooped() {
        byte[] a = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{2}, false);
        byte[] b = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{1}, false);
        assertRejected(withGlyphs(Map.of(1, a, 2, b), 4), List.of(1));
        byte[] self = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{1}, false);
        assertRejected(withGlyphs(Map.of(1, self), 4), List.of(1));
    }

    @Test
    void invalidComponentGlyphIdsAreRejected() {
        byte[] bad = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{4}, false);
        assertRejected(withGlyphs(Map.of(1, bad), 4), List.of(1));
        byte[] huge = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{0xFFFF}, false);
        assertRejected(withGlyphs(Map.of(1, huge), 4), List.of(1));
    }

    @Test
    void tooDeepNestingIsRejectedAtTheLimitAndAccepted_below() {
        int depth = TrueTypeSubsetter.MAX_COMPOSITE_DEPTH;
        Map<Integer, byte[]> chain = new java.util.HashMap<>();
        // glyph k is a composite of glyph k+1; the last one is simple.
        for (int k = 1; k <= depth + 2; k++) {
            chain.put(k, k == depth + 2 ? SubsetTestSupport.simpleGlyph(k)
                    : SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{k + 1}, false));
        }
        byte[] tooDeep = withGlyphs(chain, depth + 5);
        assertRejected(tooDeep, List.of(1)); // 1 -> ... -> depth+2 is depth+1 levels of nesting

        Map<Integer, byte[]> shallow = new java.util.HashMap<>();
        for (int k = 1; k <= 10; k++) {
            shallow.put(k, k == 10 ? SubsetTestSupport.simpleGlyph(k)
                    : SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY}, new int[]{k + 1}, false));
        }
        TrueTypeSubsetResult ok = TrueTypeSubsetter.of(withGlyphs(shallow, 12)).subset(List.of(1), Map.of(), "Mini");
        assertThat(ok.glyphCount()).isEqualTo(11);
    }

    @Test
    void tooManyComponentsAreRejected() {
        int n = TrueTypeSubsetter.MAX_COMPONENTS_PER_GLYPH + 1;
        int[] flags = new int[n];
        int[] ids = new int[n];
        Arrays.fill(flags, WORDS_XY);
        Arrays.fill(ids, 2);
        byte[] many = SubsetTestSupport.compositeGlyph(flags, ids, false);
        assertRejected(withGlyphs(Map.of(1, many, 2, SubsetTestSupport.simpleGlyph(2)), 4), List.of(1));
    }

    @Test
    void truncatedCompositesAndInstructionsAreRejected() {
        byte[] full = SubsetTestSupport.compositeGlyph(new int[]{WORDS_XY | SCALE, WORDS_XY}, new int[]{2, 3}, true);
        for (int cut : new int[]{11, 13, 15, 17, 19, full.length - 6, full.length - 3}) {
            byte[] truncated = Arrays.copyOf(full, cut);
            assertRejected(withGlyphs(Map.of(1, truncated, 2, SubsetTestSupport.simpleGlyph(2),
                    3, SubsetTestSupport.simpleGlyph(3)), 5), List.of(1));
        }
        // A glyph shorter than its 10-byte header.
        assertRejected(withGlyphs(Map.of(1, new byte[6]), 4), List.of(1));
    }

    @Test
    void invalidLocaAndTableSizesAreRejected() {
        byte[] g = SubsetTestSupport.simpleGlyph(1);
        Map<String, byte[]> tables = SubsetTestSupport.miniTables(SubsetTestSupport.sparse(4, Map.of(1, g)));

        Map<String, byte[]> pastEnd = new java.util.LinkedHashMap<>(tables);
        byte[] loca = tables.get("loca").clone();
        loca[4 * 2 + 3] = (byte) 0x7F; // offset of glyph 2 far beyond 'glyf'
        pastEnd.put("loca", loca);
        assertRejected(SubsetTestSupport.assemble(pastEnd), List.of(1));

        Map<String, byte[]> decreasing = new java.util.LinkedHashMap<>(tables);
        byte[] loca2 = tables.get("loca").clone();
        loca2[4 * 2 + 3] = 0; // glyph 1 ends at 0 but starts at 0 -> glyph 1 would be empty; make start > end instead
        loca2[4 * 1 + 3] = 40;
        decreasing.put("loca", loca2);
        assertRejected(SubsetTestSupport.assemble(decreasing), List.of(1));

        Map<String, byte[]> shortLoca = new java.util.LinkedHashMap<>(tables);
        shortLoca.put("loca", Arrays.copyOf(tables.get("loca"), 8));
        assertRejected(SubsetTestSupport.assemble(shortLoca), List.of(1));

        Map<String, byte[]> noGlyf = new java.util.LinkedHashMap<>(tables);
        noGlyf.remove("glyf");
        assertThatThrownBy(() -> TrueTypeSubsetter.of(SubsetTestSupport.assemble(noGlyf)))
                .isInstanceOf(FontFormatException.class);

        Map<String, byte[]> shortHmtx = new java.util.LinkedHashMap<>(tables);
        shortHmtx.put("hmtx", Arrays.copyOf(tables.get("hmtx"), 6));
        assertRejected(SubsetTestSupport.assemble(shortHmtx), List.of(1));

        Map<String, byte[]> zeroGlyphs = new java.util.LinkedHashMap<>(tables);
        byte[] maxp = tables.get("maxp").clone();
        maxp[4] = maxp[5] = 0;
        zeroGlyphs.put("maxp", maxp);
        assertThatThrownBy(() -> TrueTypeSubsetter.of(SubsetTestSupport.assemble(zeroGlyphs)))
                .isInstanceOf(FontFormatException.class);

        Map<String, byte[]> badHead = new java.util.LinkedHashMap<>(tables);
        badHead.put("head", Arrays.copyOf(tables.get("head"), 20));
        assertThatThrownBy(() -> TrueTypeSubsetter.of(SubsetTestSupport.assemble(badHead)))
                .isInstanceOf(FontFormatException.class);
    }

    @Test
    void callerMistakesAreIllegalArguments() {
        byte[] font = withGlyphs(Map.of(1, SubsetTestSupport.simpleGlyph(1)), 4);
        TrueTypeSubsetter subsetter = TrueTypeSubsetter.of(font);
        assertThatThrownBy(() -> subsetter.subset(List.of(4), Map.of(), "Mini"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> subsetter.subset(List.of(-1), Map.of(), "Mini"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> subsetter.subset(List.of(1), Map.of(0xD800, 1), "Mini"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> subsetter.subset(List.of(1), Map.of(0x110000, 1), "Mini"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> subsetter.subset(List.of(1), Map.of(0x41, 9), "Mini"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> subsetter.subset(List.of(1), Map.of(), "bad name"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TrueTypeSubsetter.of(new byte[0])).isInstanceOf(FontFormatException.class);
        assertThatThrownBy(() -> TrueTypeSubsetter.of(new byte[]{1, 2, 3})).isInstanceOf(FontFormatException.class);
    }

    @Test
    void corruptedRealFontsNeverEscapeAsAnythingButFontFormatException() {
        byte[] good = SubsetTestSupport.bundled("LiberationSans-Regular.ttf");
        Random random = new Random(20261006L);
        int rejected = 0;
        int accepted = 0;
        for (int round = 0; round < 400; round++) {
            byte[] bad = good.clone();
            int flips = 1 + random.nextInt(24);
            // Concentrate damage near the directory and table headers, where offsets and counts live, and in glyf/loca.
            for (int i = 0; i < flips; i++) {
                int at = random.nextInt(4) == 0 ? random.nextInt(good.length) : random.nextInt(600);
                bad[at] = (byte) random.nextInt(256);
            }
            if (round % 5 == 0) {
                bad = Arrays.copyOf(bad, random.nextInt(bad.length));
            }
            try {
                TrueTypeSubsetter.of(bad).subset(List.of(36, 68, 258, 500, 1500), Map.of(0x48, 36), "Fuzz");
                accepted++;
            } catch (FontFormatException | IllegalArgumentException expected) {
                rejected++;
            }
        }
        assertThat(rejected + accepted).isEqualTo(400);
        assertThat(rejected).as("most damaged fonts must be refused").isGreaterThan(20);
    }

    // ---- helpers -----------------------------------------------------------------------------------------

    private static byte[] glyph(byte[] glyf, byte[] loca, int index) {
        long from = SubsetTestSupport.u32(loca, 4 * index);
        long to = SubsetTestSupport.u32(loca, 4 * (index + 1));
        return Arrays.copyOfRange(glyf, (int) from, (int) to);
    }

    /** The glyph ids of a composite glyph's components, read straight from the bytes. */
    private static List<Integer> componentIds(byte[] glyph) {
        List<Integer> ids = new ArrayList<>();
        int at = 10;
        int flags;
        do {
            flags = SubsetTestSupport.u16(glyph, at);
            ids.add(SubsetTestSupport.u16(glyph, at + 2));
            at += 4 + ((flags & 1) != 0 ? 4 : 2);
            at += (flags & SCALE) != 0 ? 2 : (flags & XY_SCALE) != 0 ? 4 : (flags & TWO_BY_TWO) != 0 ? 8 : 0;
        } while ((flags & 0x20) != 0);
        return ids;
    }

    /** The glyph with each component's id field zeroed, to compare everything else. */
    private static byte[] withoutIds(byte[] glyph) {
        byte[] copy = glyph.clone();
        int at = 10;
        int flags;
        do {
            flags = SubsetTestSupport.u16(copy, at);
            copy[at + 2] = 0;
            copy[at + 3] = 0;
            at += 4 + ((flags & 1) != 0 ? 4 : 2);
            at += (flags & SCALE) != 0 ? 2 : (flags & XY_SCALE) != 0 ? 4 : (flags & TWO_BY_TWO) != 0 ? 8 : 0;
        } while ((flags & 0x20) != 0);
        return copy;
    }
}
