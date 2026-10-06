package vn.fisca.pdf.writer;

import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFace;
import vn.fisca.font.FontFaces;
import vn.fisca.font.FontMetrics;
import vn.fisca.font.GlyphBounds;

import static org.assertj.core.api.Assertions.assertThat;

class FontDescriptorValuesTest {

    private static final int HEIGHT_GLYPH = 1;

    private static StubFontFace stub(FontMetrics metrics) {
        return new StubFontFace(5, cp -> cp == 'H' ? HEIGHT_GLYPH : 0, metrics, new GlyphBounds(1, 0, 0, 100, 1400));
    }

    /** hhea, OS/2 typo and win values given explicitly; everything else neutral. */
    private static FontMetrics metrics(int upem, int hheaAsc, int hheaDesc, boolean os2, int typoAsc, int typoDesc,
                                       int winAsc, int winDesc, int capHeight) {
        return new FontMetrics(upem, hheaAsc, hheaDesc, 0, 0, -100, -200, 1100, 900, 400, 5, 0,
                typoAsc, typoDesc, 0, winAsc, winDesc, os2, 0, false, 0, 0, capHeight);
    }

    @Test
    void scalesToAThousandUnitsPerEmRoundingHalvesUp() {
        assertThat(FontDescriptorValues.scale(1854, 2048)).isEqualTo(905);   // 905.27
        assertThat(FontDescriptorValues.scale(-434, 2048)).isEqualTo(-212);  // -211.91
        assertThat(FontDescriptorValues.scale(1, 2000)).isEqualTo(1);        // 0.5 rounds up
        assertThat(FontDescriptorValues.scale(-1, 2000)).isEqualTo(0);       // -0.5 rounds up toward +inf
        assertThat(FontDescriptorValues.scale(700, 1000)).isEqualTo(700);
        // Intermediate math is long, and a result that does not fit an int fails instead of wrapping.
        assertThat(FontDescriptorValues.scale(65_535, 16)).isEqualTo(4_095_938);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> FontDescriptorValues.scale(Integer.MAX_VALUE, 16))
                .isInstanceOf(ArithmeticException.class);
    }

    @Test
    void ascentAndDescentPreferTypoThenHheaThenWin() {
        FontDescriptorValues typo = FontDescriptorValues.of(stub(metrics(1000, 800, -200, true, 750, -250, 900, 300, 0)));
        assertThat(typo.ascent()).isEqualTo(750);
        assertThat(typo.descent()).isEqualTo(-250);

        FontDescriptorValues noOs2 = FontDescriptorValues.of(stub(metrics(1000, 800, -200, false, 750, -250, 900, 300, 0)));
        assertThat(noOs2.ascent()).as("OS/2 values ignored when the table lacks metrics").isEqualTo(800);
        assertThat(noOs2.descent()).isEqualTo(-200);

        FontDescriptorValues zeroTypo = FontDescriptorValues.of(stub(metrics(1000, 800, -200, true, 0, 0, 900, 300, 0)));
        assertThat(zeroTypo.ascent()).as("all-zero typo metrics are treated as absent").isEqualTo(800);

        FontDescriptorValues win = FontDescriptorValues.of(stub(metrics(1000, 0, 0, true, 0, 0, 900, 300, 0)));
        assertThat(win.ascent()).isEqualTo(900);
        assertThat(win.descent()).as("winDescent is a magnitude and is negated").isEqualTo(-300);
    }

    @Test
    void capHeightPrefersOs2ThenTheGlyphForHThenAscent() {
        assertThat(FontDescriptorValues.of(stub(metrics(1000, 800, -200, true, 750, -250, 0, 0, 650))).capHeight())
                .isEqualTo(650);
        assertThat(FontDescriptorValues.of(stub(metrics(1000, 800, -200, true, 750, -250, 0, 0, 0))).capHeight())
                .as("top of H").isEqualTo(1400);
        StubFontFace noH = StubFontFace.mapping(5, cp -> 0);
        FontMetrics noHMetrics = metrics(1000, 800, -200, false, 0, 0, 0, 0, 0);
        assertThat(FontDescriptorValues.of(new StubFontFace(5, cp -> 0, noHMetrics, GlyphBounds.EMPTY)).capHeight())
                .isEqualTo(800);
        assertThat(noH.supportsCodePoint('H')).isFalse();
    }

    @Test
    void valuesAreScaledFromTheFontsOwnUnitsPerEm() {
        FontDescriptorValues v = FontDescriptorValues.of(stub(metrics(2048, 1854, -434, false, 0, 0, 0, 0, 1409)));
        assertThat(v.ascent()).isEqualTo(905);
        assertThat(v.descent()).isEqualTo(-212);
        assertThat(v.capHeight()).isEqualTo(688);
        assertThat(v.xMin()).isEqualTo(-49);   // -100 * 1000 / 2048 = -48.8
        assertThat(v.yMin()).isEqualTo(-98);
        assertThat(v.xMax()).isEqualTo(537);
        assertThat(v.yMax()).isEqualTo(439);
    }

    @Test
    void flagsFollowTheDocumentedHeuristic() {
        FontMetrics base = metrics(1000, 800, -200, true, 750, -250, 0, 0, 0);
        assertThat(FontDescriptorValues.of(stub(base)).flags()).isEqualTo(FontDescriptorValues.NONSYMBOLIC);

        FontMetrics serif = new FontMetrics(1000, 800, -200, 0, 0, 0, 0, 0, 0, 400, 5, 0, 0, 0, 0, 0, 0, false,
                0, false, 0x0100 | 3, 0, 0);
        assertThat(FontDescriptorValues.of(stub(serif)).flags())
                .isEqualTo(FontDescriptorValues.NONSYMBOLIC | FontDescriptorValues.SERIF);

        FontMetrics script = new FontMetrics(1000, 800, -200, 0, 0, 0, 0, 0, 0, 400, 5, 0, 0, 0, 0, 0, 0, false,
                0, false, 10 << 8, 0, 0);
        assertThat(FontDescriptorValues.of(stub(script)).flags())
                .isEqualTo(FontDescriptorValues.NONSYMBOLIC | FontDescriptorValues.SCRIPT);

        FontMetrics mono = new FontMetrics(1000, 800, -200, 0, 0, 0, 0, 0, 0, 400, 5, 1, 0, 0, 0, 0, 0, false,
                -12.0, true, 8 << 8, 0, 0);
        int flags = FontDescriptorValues.of(stub(mono)).flags();
        assertThat(flags).isEqualTo(FontDescriptorValues.NONSYMBOLIC | FontDescriptorValues.FIXED_PITCH
                | FontDescriptorValues.ITALIC);
        assertThat(flags & FontDescriptorValues.SYMBOLIC).isZero();
    }

    @Test
    void stemVGrowsWithWeight() {
        FontMetrics regular = metrics(1000, 800, -200, false, 0, 0, 0, 0, 0);
        assertThat(FontDescriptorValues.of(stub(regular)).stemV()).isEqualTo(88); // 400 -> 50 + 37.9
        FontMetrics bold = new FontMetrics(1000, 800, -200, 0, 0, 0, 0, 0, 0, 700, 5, 0, 0, 0, 0, 0, 0, false,
                0, false, 0, 0, 0);
        assertThat(FontDescriptorValues.of(stub(bold)).stemV()).isEqualTo(166);   // 700 -> 50 + 116.0
    }

    @Test
    void realFontsGetSensibleDescriptors() {
        FontFace sans = FontFaces.load(TestFonts.bundled("LiberationSans-Regular.ttf"));
        FontDescriptorValues v = FontDescriptorValues.of(sans);
        assertThat(v.flags() & FontDescriptorValues.NONSYMBOLIC).isNotZero();
        assertThat(v.flags() & (FontDescriptorValues.SYMBOLIC | FontDescriptorValues.FIXED_PITCH)).isZero();
        assertThat(v.ascent()).isBetween(700, 1000);
        assertThat(v.descent()).isBetween(-400, -100);
        assertThat(v.capHeight()).isBetween(600, 800);
        assertThat(v.italicAngle()).isZero();

        FontDescriptorValues mono = FontDescriptorValues.of(FontFaces.load(TestFonts.bundled("LiberationMono-Regular.ttf")));
        assertThat(mono.flags() & FontDescriptorValues.FIXED_PITCH).isNotZero();
        FontDescriptorValues italic = FontDescriptorValues.of(FontFaces.load(TestFonts.bundled("LiberationSans-Italic.ttf")));
        assertThat(italic.flags() & FontDescriptorValues.ITALIC).isNotZero();
        assertThat(italic.italicAngle()).isNegative();
    }
}
