package vn.fisca.font;

import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.OS2WindowsMetricsTable;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** FontBox is the reference reader here only; the engine itself never touches it. */
class FontBoxOracleTest {

    private static final List<String> BUNDLED = List.of("LiberationSans-Regular.ttf", "LiberationSans-Bold.ttf",
            "LiberationSerif-Italic.ttf", "LiberationMono-Regular.ttf", "Carlito-Regular.ttf", "DejaVuSans.ttf");

    @Test
    void agreesWithFontBoxOnEveryBundledFont() throws IOException {
        for (String name : BUNDLED) {
            compare(name, TestFonts.bundled(name));
        }
        compare("NotoSans-Regular.ttf", TestFonts.noto("NotoSans-Regular.ttf"));
        compare("NotoSans-BoldItalic.ttf", TestFonts.noto("NotoSans-BoldItalic.ttf"));
    }

    private static void compare(String name, byte[] data) throws IOException {
        FontFace ours = FontFaces.load(data);
        try (TrueTypeFont reference = new TTFParser().parse(new RandomAccessReadBuffer(data))) {
            assertThat(ours.unitsPerEm()).as(name + " unitsPerEm").isEqualTo(reference.getUnitsPerEm());
            assertThat(ours.glyphCount()).as(name + " glyphs").isEqualTo(reference.getNumberOfGlyphs());

            FontMetrics metrics = ours.metrics();
            assertThat(metrics.ascender()).as(name + " ascender").isEqualTo(reference.getHorizontalHeader().getAscender());
            assertThat(metrics.descender()).as(name + " descender").isEqualTo(reference.getHorizontalHeader().getDescender());
            assertThat(metrics.lineGap()).as(name + " lineGap").isEqualTo(reference.getHorizontalHeader().getLineGap());
            OS2WindowsMetricsTable os2 = reference.getOS2Windows();
            assertThat(metrics.weightClass()).as(name + " weight").isEqualTo(os2.getWeightClass());
            assertThat(metrics.widthClass()).as(name + " width").isEqualTo(os2.getWidthClass());
            assertThat(metrics.typoAscender()).as(name + " typoAscender").isEqualTo(os2.getTypoAscender());
            assertThat(metrics.typoDescender()).as(name + " typoDescender").isEqualTo(os2.getTypoDescender());
            assertThat(metrics.typoLineGap()).as(name + " typoLineGap").isEqualTo(os2.getTypoLineGap());
            assertThat(metrics.winAscent()).as(name + " winAscent").isEqualTo(os2.getWinAscent());
            assertThat(metrics.winDescent()).as(name + " winDescent").isEqualTo(os2.getWinDescent());
            assertThat(metrics.fsSelection()).as(name + " fsSelection").isEqualTo(os2.getFsSelection());

            assertThat(metrics.italicAngle()).as(name + " italicAngle")
                    .isCloseTo(reference.getPostScript().getItalicAngle(), org.assertj.core.data.Offset.offset(0.001));
            assertThat(metrics.fixedPitch()).as(name + " fixedPitch")
                    .isEqualTo(reference.getPostScript().getIsFixedPitch() != 0);
            assertThat(metrics.familyClass()).as(name + " familyClass").isEqualTo(os2.getFamilyClass());
            if (os2.getVersion() >= 2) {
                assertThat(metrics.capHeight()).as(name + " capHeight").isEqualTo(os2.getCapHeight());
                assertThat(metrics.xHeight()).as(name + " xHeight").isEqualTo(os2.getHeight());
            } else {
                assertThat(metrics.capHeight()).as(name + " capHeight of an old OS/2").isZero();
            }

            assertThat(ours.names().family()).as(name + " family").isEqualTo(reference.getNaming().getFontFamily());
            assertThat(ours.names().subfamily()).as(name + " subfamily")
                    .isEqualTo(reference.getNaming().getFontSubFamily());
            assertThat(ours.names().postScriptName()).as(name + " postscript")
                    .isEqualTo(reference.getNaming().getPostScriptName());

            var cmap = reference.getUnicodeCmapLookup();
            for (int cp = 0; cp <= 0x10FFFF; cp++) {
                int expected = cmap.getGlyphId(cp);
                if (ours.glyphId(cp) != expected) {
                    assertThat(ours.glyphId(cp)).as("%s glyph for U+%04X", name, cp).isEqualTo(expected);
                }
            }
            for (int glyph = 0; glyph < ours.glyphCount(); glyph++) {
                GlyphHorizontalMetrics horizontal = ours.glyphMetrics(glyph);
                if (horizontal.advanceWidth() != reference.getAdvanceWidth(glyph)
                        || horizontal.leftSideBearing() != reference.getHorizontalMetrics().getLeftSideBearing(glyph)) {
                    assertThat(horizontal).as("%s metrics of glyph %d", name, glyph)
                            .isEqualTo(new GlyphHorizontalMetrics(reference.getAdvanceWidth(glyph),
                                    reference.getHorizontalMetrics().getLeftSideBearing(glyph)));
                }
                GlyphData glyphData = reference.getGlyph().getGlyph(glyph);
                GlyphBounds bounds = ours.glyphBounds(glyph);
                if (glyphData != null && !bounds.isEmpty()) {
                    GlyphBounds expected = new GlyphBounds(glyphData.getNumberOfContours(), glyphData.getXMinimum(),
                            glyphData.getYMinimum(), glyphData.getXMaximum(), glyphData.getYMaximum());
                    if (!bounds.equals(expected)) {
                        assertThat(bounds).as("%s bounds of glyph %d", name, glyph).isEqualTo(expected);
                    }
                }
            }
        }
    }
}
