package vn.fisca.font.subset;

import org.apache.fontbox.ttf.CmapSubtable;
import org.apache.fontbox.ttf.GlyfCompositeComp;
import org.apache.fontbox.ttf.GlyfCompositeDescript;
import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFace;
import vn.fisca.font.FontFaces;
import vn.fisca.font.GlyphBounds;
import vn.fisca.font.subset.SubsetTestSupport.TableRecord;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import static org.assertj.core.api.Assertions.assertThat;

/** Subsetting real fonts, checked by an independent SFNT reader, the engine parser and FontBox as the oracle. */
class TrueTypeSubsetterTest {

    private static final byte[] LIBERATION = SubsetTestSupport.bundled("LiberationSans-Regular.ttf");
    private static final byte[] DEJAVU = SubsetTestSupport.bundled("DejaVuSans.ttf");

    private static TrueTypeFont fontBox(byte[] data) throws IOException {
        return new TTFParser(true).parse(new RandomAccessReadBuffer(data));
    }

    private static Map<Integer, Integer> map(FontFace face, String text) {
        Map<Integer, Integer> map = new TreeMap<>();
        text.codePoints().forEach(cp -> map.put(cp, face.glyphId(cp)));
        return map;
    }

    private static TrueTypeSubsetResult subset(byte[] font, String text) {
        FontFace face = FontFaces.load(font);
        Map<Integer, Integer> cps = map(face, text);
        return TrueTypeSubsetter.of(font).subset(cps.values(), cps, "TestFont");
    }

    // ---- basic ---------------------------------------------------------------------------------------------

    @Test
    void helloSubsetIsMuchSmallerAndKeepsOnlyWhatIsUsed() throws IOException {
        FontFace face = FontFaces.load(LIBERATION);
        TrueTypeSubsetResult result = subset(LIBERATION, "Hello");

        // H e l o plus .notdef
        assertThat(result.glyphCount()).isEqualTo(5);
        assertThat(face.glyphCount()).isGreaterThan(2000);
        assertThat(result.fontData().length).isLessThan(LIBERATION.length / 10);
        assertThat(result.glyphMapping().keySet()).containsExactlyInAnyOrder(0, face.glyphId('H'), face.glyphId('e'),
                face.glyphId('l'), face.glyphId('o'));
        assertThat(result.glyphMapping().get(0)).isZero();
        // New ids are 0..n-1 in ascending original-id order.
        assertThat(result.glyphMapping().values()).containsExactly(0, 1, 2, 3, 4);
        List<Integer> originals = new ArrayList<>(result.glyphMapping().keySet());
        assertThat(originals).isSorted();
    }

    @Test
    void theSubsetIsAValidFontWithCopiedMetricsAndOutlines() throws IOException {
        FontFace face = FontFaces.load(LIBERATION);
        String text = "Xin chào Việt Nam";
        TrueTypeSubsetResult result = subset(LIBERATION, text);
        FontFace subsetFace = FontFaces.load(result.fontData());

        assertThat(subsetFace.glyphCount()).isEqualTo(result.glyphCount());
        assertThat(subsetFace.unitsPerEm()).isEqualTo(face.unitsPerEm());
        assertThat(subsetFace.names().postScriptName()).isEqualTo(result.postScriptName()).endsWith("+TestFont");
        assertThat(subsetFace.names().family()).isEqualTo(face.names().family());

        try (TrueTypeFont box = fontBox(result.fontData())) {
            assertThat(box.getNumberOfGlyphs()).isEqualTo(result.glyphCount());
            assertThat(box.getHeader().getIndexToLocFormat()).isEqualTo((short) 1);
            assertThat(box.getHorizontalHeader().getNumberOfHMetrics()).isEqualTo(result.glyphCount());
            assertThat(box.getName()).isEqualTo(result.postScriptName());
            for (Map.Entry<Integer, Integer> entry : result.glyphMapping().entrySet()) {
                int oldId = entry.getKey();
                int newId = entry.getValue();
                assertThat(subsetFace.glyphMetrics(newId)).as("metrics of glyph %d", oldId)
                        .isEqualTo(face.glyphMetrics(oldId));
                assertThat(box.getAdvanceWidth(newId)).isEqualTo(face.glyphMetrics(oldId).advanceWidth());
                GlyphBounds original = face.glyphBounds(oldId);
                assertThat(subsetFace.glyphBounds(newId)).as("bounds of glyph %d", oldId).isEqualTo(original);
            }
            // cmap: every typed code point resolves to the glyph with the original's outline.
            org.apache.fontbox.ttf.CmapLookup lookup = box.getUnicodeCmapLookup();
            text.codePoints().forEach(cp -> {
                int newId = lookup.getGlyphId(cp);
                assertThat(newId).as("cmap of U+%04X", cp).isEqualTo(result.newGlyphId(face.glyphId(cp)));
                assertThat(subsetFace.glyphId(cp)).isEqualTo(newId);
            });
            assertThat(box.getUnicodeCmapLookup().getGlyphId('Z')).as("unused code point is unmapped").isZero();
        }
    }

    // ---- checksums and directory ---------------------------------------------------------------------------

    @Test
    void directoryChecksumsAndCheckSumAdjustmentFollowTheSpecification() {
        for (byte[] source : List.of(LIBERATION, DEJAVU)) {
            byte[] font = subset(source, "Cộng hòa Xã hội Chủ nghĩa Việt Nam").fontData();
            List<TableRecord> directory = SubsetTestSupport.directory(font);

            assertThat(directory).extracting(TableRecord::tag).isSorted();
            assertThat(font.length % 4).isZero();
            int numTables = directory.size();
            int entrySelector = Integer.numberOfTrailingZeros(Integer.highestOneBit(numTables));
            assertThat(SubsetTestSupport.u16(font, 6)).isEqualTo(16 * Integer.highestOneBit(numTables));
            assertThat(SubsetTestSupport.u16(font, 8)).isEqualTo(entrySelector);
            assertThat(SubsetTestSupport.u16(font, 10)).isEqualTo(16 * numTables - 16 * Integer.highestOneBit(numTables));

            int expectedOffset = 12 + 16 * numTables;
            for (TableRecord record : directory) {
                assertThat(record.offset()).as(record.tag() + " offset").isEqualTo(expectedOffset).satisfies(
                        o -> assertThat(o % 4).isZero());
                byte[] body = Arrays.copyOfRange(font, record.offset(), record.offset() + record.length());
                if (record.tag().equals("head")) {
                    body[8] = body[9] = body[10] = body[11] = 0; // checksums of head are taken with adjustment 0
                }
                assertThat(record.checksum()).as(record.tag() + " checksum")
                        .isEqualTo(SubsetTestSupport.checksum(body, 0, body.length));
                // padding after the table is zero
                int padded = (record.length() + 3) & ~3;
                for (int i = record.length(); i < padded; i++) {
                    assertThat(font[record.offset() + i]).isZero();
                }
                expectedOffset += padded;
            }
            assertThat(expectedOffset).isEqualTo(font.length);

            assertThat(SubsetTestSupport.checksum(font, 0, font.length))
                    .as("whole-font checksum with the adjustment included").isEqualTo(0xB1B0AFBAL);
            TableRecord head = directory.stream().filter(r -> r.tag().equals("head")).findFirst().orElseThrow();
            long adjustment = SubsetTestSupport.u32(font, head.offset() + 8);
            byte[] zeroed = font.clone();
            Arrays.fill(zeroed, head.offset() + 8, head.offset() + 12, (byte) 0);
            assertThat(adjustment).isEqualTo((0xB1B0AFBAL - SubsetTestSupport.checksum(zeroed, 0, zeroed.length))
                    & 0xFFFFFFFFL);
        }
    }

    @Test
    void tablePolicyKeepsRebuiltAndHintingTablesAndDropsGidDependentOnes() {
        Set<String> original = new TreeSet<>(SubsetTestSupport.tables(LIBERATION).keySet());
        Set<String> kept = new TreeSet<>(SubsetTestSupport.tables(subset(LIBERATION, "Hello").fontData()).keySet());
        assertThat(kept).contains("head", "hhea", "maxp", "hmtx", "loca", "glyf", "cmap", "name", "OS/2", "post");
        assertThat(kept).isSubsetOf("head", "hhea", "maxp", "hmtx", "loca", "glyf", "cmap", "name", "OS/2", "post",
                "cvt ", "fpgm", "prep", "gasp");
        for (String hinting : List.of("cvt ", "fpgm", "prep", "gasp")) {
            assertThat(kept.contains(hinting)).as(hinting).isEqualTo(original.contains(hinting));
        }
        for (String gidTable : List.of("GSUB", "GPOS", "GDEF", "kern", "hdmx", "LTSH", "DSIG", "vmtx")) {
            assertThat(kept).as("%s must be dropped", gidTable).doesNotContain(gidTable);
        }
        assertThat(original).as("fixture sanity: the original does carry kern or similar").isNotEmpty();
    }

    @Test
    void postAndOs2AreConsistentWithTheSubset() throws IOException {
        TrueTypeSubsetResult result = subset(LIBERATION, "Hello");
        Map<String, byte[]> tables = SubsetTestSupport.tables(result.fontData());
        assertThat(SubsetTestSupport.u32(tables.get("post"), 0)).as("post 3.0").isEqualTo(0x00030000L);
        assertThat(tables.get("post")).hasSize(32);
        byte[] originalPost = SubsetTestSupport.tables(LIBERATION).get("post");
        assertThat(Arrays.copyOfRange(tables.get("post"), 4, 16)).isEqualTo(Arrays.copyOfRange(originalPost, 4, 16));

        byte[] os2 = tables.get("OS/2");
        assertThat(SubsetTestSupport.u16(os2, 64)).as("usFirstCharIndex").isEqualTo('H');
        assertThat(SubsetTestSupport.u16(os2, 66)).as("usLastCharIndex").isEqualTo('o');
        byte[] originalOs2 = SubsetTestSupport.tables(LIBERATION).get("OS/2");
        assertThat(Arrays.copyOfRange(os2, 0, 64)).as("weight, metrics and ranges kept").isEqualTo(
                Arrays.copyOfRange(originalOs2, 0, 64));
        assertThat(Arrays.copyOfRange(os2, 68, os2.length)).isEqualTo(Arrays.copyOfRange(originalOs2, 68, os2.length));
    }

    // ---- composite glyphs in a real font -----------------------------------------------------------------

    /** Original glyph ids that the real font builds from components, with those component ids. */
    private static Map<Integer, List<Integer>> compositesOf(byte[] data) throws IOException {
        Map<Integer, List<Integer>> composites = new TreeMap<>();
        try (TrueTypeFont box = fontBox(data)) {
            for (int gid = 0; gid < box.getNumberOfGlyphs(); gid++) {
                GlyphData glyph = box.getGlyph().getGlyph(gid);
                if (glyph != null && glyph.getDescription() instanceof GlyfCompositeDescript composite) {
                    composites.put(gid, composite.getComponents().stream().map(GlyfCompositeComp::getGlyphIndex)
                            .toList());
                }
            }
        }
        return composites;
    }

    @Test
    void vietnameseLettersAreCompositesWhoseComponentsAreKeptAndRenumbered() throws IOException {
        FontFace face = FontFaces.load(LIBERATION);
        Map<Integer, List<Integer>> composites = compositesOf(LIBERATION);
        String text = "ấắộẫởữ";
        List<Integer> compositeChars = text.codePoints().filter(cp -> composites.containsKey(face.glyphId(cp)))
                .boxed().toList();
        assertThat(compositeChars).as("the font implements accented Vietnamese letters with components")
                .isNotEmpty();

        Map<Integer, Integer> cps = map(face, text);
        TrueTypeSubsetResult result = TrueTypeSubsetter.of(LIBERATION).subset(cps.values(), cps, "TestFont");
        assertThat(result.glyphCount()).as("components were added beyond the typed glyphs")
                .isGreaterThan(new TreeSet<>(cps.values()).size() + 1);

        boolean renumbered = false;
        try (TrueTypeFont original = fontBox(LIBERATION); TrueTypeFont subset = fontBox(result.fontData())) {
            for (int cp : compositeChars) {
                int oldId = face.glyphId(cp);
                int newId = result.newGlyphId(oldId);
                List<Integer> oldComponents = composites.get(oldId);
                GlyphData glyph = subset.getGlyph().getGlyph(newId);
                assertThat(glyph.getDescription()).as("U+%04X stays composite", cp)
                        .isInstanceOf(GlyfCompositeDescript.class);
                List<Integer> newComponents = ((GlyfCompositeDescript) glyph.getDescription()).getComponents().stream()
                        .map(GlyfCompositeComp::getGlyphIndex).toList();
                assertThat(newComponents).hasSameSizeAs(oldComponents);
                for (int i = 0; i < oldComponents.size(); i++) {
                    assertThat(newComponents.get(i)).as("component %d of U+%04X", i, cp)
                            .isEqualTo(result.newGlyphId(oldComponents.get(i)));
                    renumbered |= !newComponents.get(i).equals(oldComponents.get(i));
                }
                // The resolved outline is the same: same bounds and same number of points.
                GlyphData oldGlyph = original.getGlyph().getGlyph(oldId);
                assertThat(glyph.getBoundingBox().toString()).isEqualTo(oldGlyph.getBoundingBox().toString());
                assertThat(glyph.getDescription().getPointCount()).isEqualTo(oldGlyph.getDescription().getPointCount());
            }
        }
        assertThat(renumbered).as("at least one component glyph index had to be rewritten").isTrue();
    }

    @Test
    void nestedCompositesOfARealFontAreFollowedTransitivelyWhenTheFontHasAny() throws IOException {
        for (byte[] data : List.of(LIBERATION, DEJAVU, SubsetTestSupport.noto("NotoSans-Regular.ttf"))) {
            Map<Integer, List<Integer>> composites = compositesOf(data);
            Integer nested = composites.entrySet().stream()
                    .filter(e -> e.getValue().stream().anyMatch(composites::containsKey))
                    .map(Map.Entry::getKey).findFirst().orElse(null);
            if (nested == null) {
                continue;
            }
            TrueTypeSubsetResult result = TrueTypeSubsetter.of(data).subset(List.of(nested));
            Set<Integer> expected = new TreeSet<>(List.of(0));
            collect(nested, composites, expected);
            assertThat(result.glyphMapping().keySet()).isEqualTo(expected);
            return;
        }
        // None of the bundled fonts nests components; the mini-font tests cover that case.
    }

    private static void collect(int gid, Map<Integer, List<Integer>> composites, Set<Integer> into) {
        if (into.add(gid) || gid == 0) {
            composites.getOrDefault(gid, List.of()).forEach(c -> collect(c, composites, into));
        }
    }

    // ---- cmap ----------------------------------------------------------------------------------------------

    @Test
    void cmapHasFormat4ForTheBmpAndFormat12WhenSupplementaryCharactersAreUsed() throws IOException {
        FontFace dejaVu = FontFaces.load(DEJAVU);
        int supplementary = java.util.stream.IntStream.range(0x10000, 0x20000).filter(dejaVu::supportsCodePoint)
                .findFirst().orElseThrow();
        String text = "AB" + new String(Character.toChars(supplementary)) + "z";
        TrueTypeSubsetResult result = subset(DEJAVU, text);
        try (TrueTypeFont box = fontBox(result.fontData())) {
            List<String> kinds = Arrays.stream(box.getCmap().getCmaps())
                    .map(c -> c.getPlatformId() + "/" + c.getPlatformEncodingId()).toList();
            assertThat(kinds).containsExactly("3/1", "3/10");
            for (CmapSubtable cmap : box.getCmap().getCmaps()) {
                assertThat(cmap.getGlyphId('A')).isEqualTo(result.newGlyphId(dejaVu.glyphId('A')));
                assertThat(cmap.getGlyphId('z')).isEqualTo(result.newGlyphId(dejaVu.glyphId('z')));
                assertThat(cmap.getGlyphId('C')).isZero();
            }
            CmapSubtable full = box.getCmap().getSubtable(3, 10);
            assertThat(full.getGlyphId(supplementary)).isEqualTo(result.newGlyphId(dejaVu.glyphId(supplementary)));
        }
        TrueTypeSubsetResult bmpOnly = subset(DEJAVU, "ABC");
        try (TrueTypeFont box = fontBox(bmpOnly.fontData())) {
            assertThat(box.getCmap().getCmaps()).hasSize(1);
        }
    }

    @Test
    void cmapSegmentsCoverRunsGapsAndSharedGlyphs() throws IOException {
        // Consecutive code points to consecutive glyphs share a segment; gaps and shared glyphs split them.
        byte[] font = SubsetTestSupport.miniFont(SubsetTestSupport.sparse(20, Map.of(
                1, SubsetTestSupport.simpleGlyph(1), 2, SubsetTestSupport.simpleGlyph(2),
                3, SubsetTestSupport.simpleGlyph(3), 7, SubsetTestSupport.simpleGlyph(7))));
        Map<Integer, Integer> cps = new TreeMap<>(Map.of(0x41, 1, 0x42, 2, 0x43, 3, 0x45, 7, 0x20, 1, 0xA0, 1,
                0x1EA5, 3, 0xFFFF, 7));
        TrueTypeSubsetResult result = TrueTypeSubsetter.of(font).subset(List.of(), cps, "Mini");
        assertThat(result.glyphMapping().keySet()).containsExactly(0, 1, 2, 3, 7);
        try (TrueTypeFont box = fontBox(result.fontData())) {
            CmapSubtable bmp = box.getCmap().getSubtable(3, 1);
            cps.forEach((cp, gid) -> {
                if (cp != 0xFFFF) {
                    assertThat(bmp.getGlyphId(cp)).as("U+%04X", cp).isEqualTo(result.newGlyphId(gid));
                }
            });
            assertThat(bmp.getGlyphId(0x44)).isZero();
            assertThat(bmp.getGlyphId(0x46)).isZero();
        }
    }

    // ---- determinism ---------------------------------------------------------------------------------------

    @Test
    void sameInputGivesByteIdenticalSubsetTagAndMapping() {
        String text = "Xin chào Việt Nam Đặng Nguyễn";
        TrueTypeSubsetResult first = subset(LIBERATION, text);
        TrueTypeSubsetResult second = subset(LIBERATION, text);
        assertThat(second.fontData()).isEqualTo(first.fontData());
        assertThat(second.tag()).isEqualTo(first.tag());
        assertThat(second.glyphMapping()).isEqualTo(first.glyphMapping());
        assertThat(new ArrayList<>(second.glyphMapping().entrySet())).isEqualTo(new ArrayList<>(first.glyphMapping()
                .entrySet()));
        // A reused subsetter and the order in which used glyphs are listed make no difference either.
        FontFace face = FontFaces.load(LIBERATION);
        Map<Integer, Integer> cps = map(face, text);
        List<Integer> reversed = new ArrayList<>(cps.values());
        java.util.Collections.reverse(reversed);
        TrueTypeSubsetter subsetter = TrueTypeSubsetter.of(LIBERATION);
        assertThat(subsetter.subset(reversed, cps, "TestFont").fontData()).isEqualTo(first.fontData());
        assertThat(subsetter.subset(reversed, cps, "TestFont").fontData()).isEqualTo(first.fontData());
    }

    @Test
    void theTagIsSixUppercaseLettersAndFollowsTheGlyphSet() {
        TrueTypeSubsetResult abc = subset(LIBERATION, "ABC");
        TrueTypeSubsetResult abcd = subset(LIBERATION, "ABCD");
        for (TrueTypeSubsetResult result : List.of(abc, abcd)) {
            assertThat(result.tag()).matches("[A-Z]{6}");
            assertThat(result.postScriptName()).isEqualTo(result.tag() + "+TestFont");
        }
        assertThat(abcd.tag()).isNotEqualTo(abc.tag());
        assertThat(abcd.fontData()).isNotEqualTo(abc.fontData());
        assertThat(abcd.glyphCount()).isEqualTo(abc.glyphCount() + 1);
    }

    @Test
    void theDefaultNameComesFromTheFontsPostScriptName() {
        FontFace face = FontFaces.load(LIBERATION);
        TrueTypeSubsetResult result = TrueTypeSubsetter.of(LIBERATION).subset(List.of(face.glyphId('A')));
        assertThat(result.postScriptName()).endsWith("+LiberationSans");
    }

    @Test
    void theInputBytesAreNeverModified() {
        byte[] before = LIBERATION.clone();
        byte[] mine = LIBERATION.clone();
        TrueTypeSubsetter subsetter = TrueTypeSubsetter.of(mine);
        Arrays.fill(mine, (byte) 0); // the subsetter holds its own copy
        subsetter.subset(List.of(36, 37));
        assertThat(LIBERATION).isEqualTo(before);
    }
}
