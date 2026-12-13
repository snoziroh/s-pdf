package vn.fisca.pdf.optimize;

import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

import java.awt.geom.PathIterator;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TrueTypeSlimmerTest {

    static final Path FONTS = Path.of("..", "fisca-pdf-maker-core", "src", "main", "resources", "vn", "fisca",
            "pdfmaker", "core", "fonts");

    @Test
    void dropsHintingAndKeepsEveryOutlineAndMetric() throws IOException {
        byte[] original = Files.readAllBytes(FONTS.resolve("LiberationSerif-Regular.ttf"));
        byte[] slim = TrueTypeSlimmer.slim(original, false);

        assertThat(slim).isNotNull();
        assertThat(slim.length).isLessThan(original.length * 3 / 4);
        try (TrueTypeFont before = new TTFParser().parse(new RandomAccessReadBuffer(original));
             TrueTypeFont after = new TTFParser().parse(new RandomAccessReadBuffer(slim))) {
            assertThat(before.getTableMap()).containsKeys("fpgm", "prep", "cvt ");
            assertThat(after.getTableMap()).doesNotContainKeys("fpgm", "prep", "cvt ", "kern", "GSUB", "GPOS");
            assertThat(after.getTableMap()).containsKeys("cmap", "post", "OS/2", "name", "hmtx");
            assertThat(after.getNumberOfGlyphs()).isEqualTo(before.getNumberOfGlyphs());
            assertThat(after.getPostScript().getFormatType()).isEqualTo(2.0f); // simple fonts keep glyph names
            assertThat(after.nameToGID("uni1EC7")).isEqualTo(before.nameToGID("uni1EC7"));
            for (int gid = 0; gid < before.getNumberOfGlyphs(); gid++) {
                GlyphData a = before.getGlyph().getGlyph(gid);
                GlyphData b = after.getGlyph().getGlyph(gid);
                assertThat(b == null).as("glyph %d", gid).isEqualTo(a == null);
                if (a != null) {
                    assertThat(points(b)).as("glyph %d", gid).isEqualTo(points(a));
                }
                assertThat(after.getAdvanceWidth(gid)).isEqualTo(before.getAdvanceWidth(gid));
            }
            assertThat(after.getUnicodeCmapLookup().getGlyphId('ệ'))
                    .isEqualTo(before.getUnicodeCmapLookup().getGlyphId('ệ'));
        }
    }

    @Test
    void cidFontsLoseGlyphNamesOnly() throws IOException {
        byte[] original = Files.readAllBytes(FONTS.resolve("LiberationSerif-Regular.ttf"));
        byte[] named = TrueTypeSlimmer.slim(original, false);
        byte[] unnamed = TrueTypeSlimmer.slim(original, true);
        assertThat(unnamed.length).isLessThan(named.length);
        try (TrueTypeFont font = new TTFParser().parse(new RandomAccessReadBuffer(unnamed))) {
            assertThat(font.getPostScript().getFormatType()).isEqualTo(3.0f);
            assertThat(font.getNumberOfGlyphs()).isGreaterThan(1000);
        }
    }

    @Test
    void leavesWhatItCannotRewriteAlone() {
        assertThat(TrueTypeSlimmer.slim(new byte[] {'O', 'T', 'T', 'O', 0, 0, 0, 0, 0, 0, 0, 0}, false)).isNull();
        assertThat(TrueTypeSlimmer.slim(new byte[] {0, 1, 0, 0, 0, 1}, false)).isNull();
        assertThat(TrueTypeSlimmer.needsHinting("ABCDEF+MingLiU")).isTrue();
        assertThat(TrueTypeSlimmer.needsHinting("PMingLiU-ExtB")).isTrue();
        assertThat(TrueTypeSlimmer.needsHinting("TimesNewRomanPSMT")).isFalse();
        assertThat(TrueTypeSlimmer.needsHinting(null)).isFalse();
    }

    @Test
    void stripsCompositeInstructions() {
        // header (10) + one component: flags with ARG_1_AND_2_ARE_WORDS | WE_HAVE_INSTRUCTIONS, glyph 3, two words,
        // then 2 bytes of instruction length and 3 bytes of instructions.
        byte[] glyph = {
            (byte) 0xFF, (byte) 0xFF, 0, 0, 0, 0, 0, 10, 0, 10,
            0x01, 0x01, 0, 3, 0, 5, 0, 6,
            0, 3, 1, 2, 3
        };
        byte[] stripped = TrueTypeSlimmer.stripInstructions(glyph, 0, glyph.length);
        assertThat(stripped).hasSize(18);
        assertThat(stripped[10]).isEqualTo((byte) 0x00);
        assertThat(stripped[11]).isEqualTo((byte) 0x01);
    }

    private static List<Float> points(GlyphData glyph) {
        List<Float> points = new ArrayList<>();
        float[] coords = new float[6];
        for (PathIterator it = glyph.getPath().getPathIterator(null); !it.isDone(); it.next()) {
            int type = it.currentSegment(coords);
            points.add((float) type);
            for (int i = 0; i < 6; i++) {
                points.add(coords[i]);
            }
        }
        return points;
    }
}
