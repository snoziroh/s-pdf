package vn.fisca.font;

import org.apache.fontbox.cff.CFFCIDFont;
import org.apache.fontbox.cff.CFFFont;
import org.apache.fontbox.cff.CFFParser;
import org.apache.fontbox.cff.CFFType1Font;
import org.apache.fontbox.cff.Type2CharString;
import org.apache.fontbox.ttf.OTFParser;
import org.apache.fontbox.ttf.OpenTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;
import vn.fisca.font.cff.CffFont;
import vn.fisca.font.cff.CffSubsetter;

import java.awt.geom.Rectangle2D;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** OpenType fonts with CFF outlines: the face, the outline scanner and the subsetter, with FontBox as the oracle. */
class CffFontFaceTest {

    static final byte[] INTER = read("Inter-Regular.otf");
    private static final String VIETNAMESE = "Xin chào Việt Nam. Đặng Nguyễn, Cộng hòa Xã hội Chủ nghĩa: 0123456789";

    static byte[] read(String name) {
        try {
            return Files.readAllBytes(Path.of(System.getProperty("fisca.cfffonts.dir"), name));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static OpenTypeFont oracle() throws IOException {
        return new OTFParser().parse(new RandomAccessReadBuffer(INTER));
    }

    private static byte[] cffTable() throws IOException {
        return oracle().getTableBytes(oracle().getTableMap().get("CFF "));
    }

    @Test
    void loadsAsCffFaceWithTheSameMetricsAndCmapAsFontBox() throws IOException {
        FontFace face = FontFaces.load(INTER);
        OpenTypeFont oracle = oracle();
        assertThat(face).isInstanceOf(CffFontFace.class);
        assertThat(face.names().postScriptName()).isEqualTo("Inter-Regular");
        assertThat(face.unitsPerEm()).isEqualTo(2048);
        assertThat(face.glyphCount()).isEqualTo(oracle.getNumberOfGlyphs());
        for (int cp : VIETNAMESE.codePoints().toArray()) {
            int glyph = face.glyphId(cp);
            assertThat(glyph).as("U+%04X", cp).isEqualTo(oracle.getUnicodeCmapLookup().getGlyphId(cp)).isPositive();
            assertThat(face.glyphMetrics(glyph).advanceWidth()).isEqualTo(oracle.getAdvanceWidth(glyph));
        }
        assertThat(face.supportsText(VIETNAMESE)).isTrue();
        assertThat(((CffFontFace) face).cff().cidKeyed()).isFalse();
    }

    @Test
    void glyphBoundsCoverFontBoxOutlines() throws IOException {
        CffFontFace face = (CffFontFace) FontFaces.load(INTER);
        CFFType1Font oracle = (CFFType1Font) oracle().getCFF().getFont();
        for (int gid = 0; gid < face.glyphCount(); gid += 7) {
            Rectangle2D ink = oracle.getType2CharString(gid).getPath().getBounds2D();
            GlyphBounds bounds = face.glyphBounds(gid);
            if (ink.isEmpty()) {
                continue;
            }
            assertThat(bounds.isEmpty()).as("glyph %d", gid).isFalse();
            // Ours includes Bézier control points, so it may be larger than the ink, but never smaller.
            assertThat(bounds.xMin()).as("glyph %d xMin", gid).isLessThanOrEqualTo((int) Math.floor(ink.getMinX()) + 1);
            assertThat(bounds.yMin()).as("glyph %d yMin", gid).isLessThanOrEqualTo((int) Math.floor(ink.getMinY()) + 1);
            assertThat(bounds.xMax()).as("glyph %d xMax", gid).isGreaterThanOrEqualTo((int) Math.ceil(ink.getMaxX()) - 1);
            assertThat(bounds.yMax()).as("glyph %d yMax", gid).isGreaterThanOrEqualTo((int) Math.ceil(ink.getMaxY()) - 1);
            assertThat(bounds.xMax() - bounds.xMin()).isLessThanOrEqualTo((int) ink.getWidth() + 400);
        }
        // Straight glyphs have no control points: exact but for rounding outwards to whole units.
        GlyphBounds h = face.glyphBounds(face.glyphId('H'));
        Rectangle2D hInk = oracle.getType2CharString(face.glyphId('H')).getPath().getBounds2D();
        assertThat(h.yMax()).isEqualTo((int) Math.ceil(hInk.getMaxY()));
        assertThat(h.xMin()).isEqualTo((int) Math.floor(hInk.getMinX()));
        assertThat(face.glyphBounds(face.glyphId(' '))).isEqualTo(GlyphBounds.EMPTY);
    }

    private static List<Integer> glyphsOf(FontFace face, String text) {
        Set<Integer> glyphs = new LinkedHashSet<>();
        glyphs.add(0);
        text.codePoints().forEach(cp -> glyphs.add(face.glyphId(cp)));
        return new ArrayList<>(glyphs);
    }

    @Test
    void subsetIsCidKeyedWithIdentityCharsetAndTheSameOutlines() throws IOException {
        CffFontFace face = (CffFontFace) FontFaces.load(INTER);
        List<Integer> glyphs = glyphsOf(face, VIETNAMESE);
        byte[] subset = CffSubsetter.subset(face.cff(), glyphs, "ABCDEF+Inter-Regular");

        CFFType1Font source = (CFFType1Font) oracle().getCFF().getFont();
        List<CFFFont> parsed = new CFFParser().parse(new RandomAccessReadBuffer(subset));
        assertThat(parsed).hasSize(1);
        assertThat(parsed.get(0)).isInstanceOf(CFFCIDFont.class);
        CFFCIDFont cid = (CFFCIDFont) parsed.get(0);
        assertThat(cid.getName()).isEqualTo("ABCDEF+Inter-Regular");
        assertThat(cid.getRegistry()).isEqualTo("Adobe");
        assertThat(cid.getOrdering()).isEqualTo("Identity");
        assertThat(cid.getNumCharStrings()).isEqualTo(glyphs.size());
        assertThat(cid.getFontMatrix()).containsExactlyElementsOf(source.getFontMatrix());
        for (int i = 0; i < glyphs.size(); i++) {
            Type2CharString expected = source.getType2CharString(glyphs.get(i));
            Type2CharString actual = cid.getType2CharString(i); // CID i is glyph i
            assertThat(actual.getGID()).isEqualTo(i);
            assertThat(actual.getPath().getBounds2D()).as("CID %d", i).isEqualTo(expected.getPath().getBounds2D());
            assertThat(actual.getWidth()).as("CID %d width", i).isEqualTo(expected.getWidth());
        }
        // Only what the glyphs use is kept: far smaller than the whole program.
        assertThat(subset.length).isLessThan(cffTable().length / 10);
    }

    @Test
    void aCidKeyedSourceSubsetsAgain() throws IOException {
        CffFontFace face = (CffFontFace) FontFaces.load(INTER);
        List<Integer> all = new ArrayList<>();
        for (int gid = 0; gid < face.glyphCount(); gid++) {
            all.add(gid);
        }
        byte[] cidKeyed = CffSubsetter.subset(face.cff(), all, "Inter-Regular");
        CffFont reparsed = CffFont.parse(FontDataReader.of(cidKeyed));
        assertThat(reparsed.cidKeyed()).isTrue();
        assertThat(reparsed.glyphCount()).isEqualTo(face.glyphCount());

        List<Integer> glyphs = glyphsOf(face, "Việt Nam");
        byte[] again = CffSubsetter.subset(reparsed, glyphs, "QWERTY+Inter-Regular");
        CFFCIDFont cid = (CFFCIDFont) new CFFParser().parse(new RandomAccessReadBuffer(again)).get(0);
        CFFType1Font source = (CFFType1Font) oracle().getCFF().getFont();
        for (int i = 0; i < glyphs.size(); i++) {
            assertThat(cid.getType2CharString(i).getPath().getBounds2D())
                    .isEqualTo(source.getType2CharString(glyphs.get(i)).getPath().getBounds2D());
        }
    }

    @Test
    void damagedCffDataFailsOnlyAsFontFormatException() throws IOException {
        byte[] cff = cffTable();
        Random random = new Random(11);
        int loaded = 0;
        for (int round = 0; round < 300; round++) {
            byte[] damaged = cff.clone();
            for (int flips = 0; flips < 1 + random.nextInt(4); flips++) {
                // Mostly the header, INDEXes and DICTs at the front, where damage matters most.
                int at = random.nextInt(4) == 0 ? random.nextInt(damaged.length) : random.nextInt(Math.min(4000, damaged.length));
                damaged[at] = (byte) random.nextInt(256);
            }
            try {
                CffFont font = CffFont.parse(FontDataReader.of(damaged));
                loaded++;
                for (int gid = 0; gid < font.glyphCount(); gid += 13) {
                    try {
                        font.scan(gid);
                    } catch (FontFormatException expected) {
                        // reported as damage
                    }
                }
                try {
                    CffSubsetter.subset(font, List.of(0, 1, 2, 3), "X");
                } catch (FontFormatException expected) {
                    // reported as damage
                }
            } catch (FontFormatException expected) {
                // reported as damage
            }
        }
        assertThat(loaded).isPositive();
        assertThatThrownBy(() -> CffFont.parse(FontDataReader.of(java.util.Arrays.copyOf(cff, 40))))
                .isInstanceOf(FontFormatException.class);
    }
}
