package vn.fisca.font;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Golden values for Liberation Sans Regular, whose widths equal Arial's. */
class TrueTypeFontFaceTest {
    @Test
    void pdfGlyphAdvancesPreserveIntegerWidthLayoutWithoutChangingExactMeasurement() {
        // Liberation Sans 'A': 1366 design units / 2048 em => 666.9921875 PDF units.
        assertThat(TextMeasurer.pdfAdvance(FONT, 'A')).isEqualTo(667);
        assertThat(TextMeasurer.measureCodePoint(FONT, 'A', 1000)).isEqualTo(666.9921875);
        assertThat(TextMeasurer.pdfAdvance(FONT, 0x10FFFF))
                .isEqualTo(Math.round(FONT.glyphMetrics(0).advanceWidth() * (1000.0f / FONT.unitsPerEm())));
    }

    private static final FontFace FONT = TestFonts.liberationSans();

    private static final List<String> VIETNAMESE = List.of(
            "Xin chào Việt Nam", "Tiếng Việt có dấu", "Cộng hòa Xã hội Chủ nghĩa Việt Nam", "Đặng", "Nguyễn",
            "Trường", "Phương", "ă â ê ô ơ ư đ", "Đ đ",
            "á à ả ã ạ", "ắ ằ ẳ ẵ ặ", "ấ ầ ẩ ẫ ậ", "é è ẻ ẽ ẹ", "ế ề ể ễ ệ", "í ì ỉ ĩ ị", "ó ò ỏ õ ọ",
            "ố ồ ổ ỗ ộ", "ớ ờ ở ỡ ợ", "ú ù ủ ũ ụ", "ứ ừ ử ữ ự", "ý ỳ ỷ ỹ ỵ");

    @Test
    void readsHeadersAndNames() {
        assertThat(FONT.unitsPerEm()).isEqualTo(2048);
        assertThat(FONT.glyphCount()).isGreaterThan(1000);
        FontNames names = FONT.names();
        assertThat(names.family()).isEqualTo("Liberation Sans");
        assertThat(names.subfamily()).isEqualTo("Regular");
        assertThat(names.fullName()).isEqualTo("Liberation Sans");
        assertThat(names.postScriptName()).isEqualTo("LiberationSans");

        FontMetrics m = FONT.metrics();
        assertThat(m.unitsPerEm()).isEqualTo(2048);
        assertThat(m.ascender()).isPositive();
        assertThat(m.descender()).isNegative();
        assertThat(m.weightClass()).isEqualTo(400);
        assertThat(m.hasOs2Metrics()).isTrue();
        assertThat(m.winAscent()).isPositive();
        assertThat(m.xMax()).isGreaterThan(m.xMin());
    }

    @Test
    void asciiGlyphsAndAdvancesMatchArialMetrics() {
        assertThat(FONT.glyphId(' ')).isPositive();
        assertThat(FONT.glyphMetrics(FONT.glyphId(' ')).advanceWidth()).isEqualTo(569);
        assertThat(FONT.glyphMetrics(FONT.glyphId('A')).advanceWidth()).isEqualTo(1366);
        assertThat(FONT.glyphMetrics(FONT.glyphId('H')).advanceWidth()).isEqualTo(1479);
        assertThat(FONT.glyphMetrics(FONT.glyphId('a')).advanceWidth()).isEqualTo(1139);
        assertThat(FONT.glyphId('A')).isNotEqualTo(FONT.glyphId('B'));
        assertThat(FONT.glyphMetrics(FONT.glyphId('A')).leftSideBearing()).isNotNegative();
    }

    @Test
    void everyVietnameseCharacterMapsToARealGlyph() {
        for (String text : VIETNAMESE) {
            text.codePoints().filter(cp -> cp != ' ').forEach(cp -> {
                assertThat(FONT.glyphId(cp)).as("U+%04X %s", cp, Character.toString(cp)).isPositive();
                assertThat(FONT.supportsCodePoint(cp)).isTrue();
            });
            assertThat(FONT.supportsText(text)).as(text).isTrue();
        }
    }

    @Test
    void precomposedVietnameseLettersGetDistinctGlyphs() {
        String letters = "aăâeêioôơuưyáàảãạắằẳẵặấầẩẫậéèẻẽẹếềểễệíìỉĩịóòỏõọốồổỗộớờởỡợúùủũụứừửữựýỳỷỹỵđĐ";
        long distinct = letters.codePoints().map(FONT::glyphId).distinct().count();
        assertThat(distinct).isEqualTo(letters.codePointCount(0, letters.length()));
    }

    @Test
    void missingCharactersMapToNotdefAndAreNotSupported() {
        int hieroglyph = 0x13000; // Egyptian hieroglyph, outside any text font's coverage
        assertThat(FONT.glyphId(hieroglyph)).isZero();
        assertThat(FONT.supportsCodePoint(hieroglyph)).isFalse();
        assertThat(FONT.supportsText("Hello 𓀀")).isFalse(); // U+13000 as a surrogate pair
        assertThat(FONT.supportsText("")).isTrue();
        assertThat(FONT.glyphId(-1)).isZero();
        assertThat(FONT.glyphId(0x110000)).isZero();
        assertThat(FONT.glyphId(0xD800)).isZero();
        assertThat(FONT.supportsCodePoint(-5)).isFalse();
    }

    @Test
    void glyphBoundsComeFromTheGlyfHeader() {
        GlyphBounds a = FONT.glyphBounds(FONT.glyphId('A'));
        assertThat(a.isEmpty()).isFalse();
        assertThat(a.isComposite()).isFalse();
        assertThat(a.numberOfContours()).isEqualTo(2);
        assertThat(a.xMin()).isLessThan(a.xMax());
        assertThat(a.yMin()).isEqualTo(0);
        assertThat(a.yMax()).isBetween(1300, 1500); // cap height ~1409 units

        assertThat(FONT.glyphBounds(FONT.glyphId(' '))).isEqualTo(GlyphBounds.EMPTY);
        // Accented capitals are normally built from components.
        assertThat(FONT.glyphBounds(FONT.glyphId('Ấ')).yMax()).isGreaterThan(a.yMax());
    }

    @Test
    void glyphLocationsAreContiguous() {
        TrueTypeFontFace face = (TrueTypeFontFace) FONT;
        GlyphLocation first = face.glyphLocation(0);
        GlyphLocation second = face.glyphLocation(1);
        assertThat(second.offset()).isEqualTo(first.offset() + first.length());
        assertThat(face.glyphLocation(face.glyphCount() - 1).offset()).isNotNegative();
        assertThat(face.glyphLocation(FONT.glyphId(' ')).isEmpty()).isTrue();
        assertThat(face.glyphLocation(FONT.glyphId('A')).length()).isPositive();
        assertThatThrownBy(() -> face.glyphLocation(face.glyphCount())).isInstanceOf(IllegalArgumentException.class);
        assertThat(face.cmapDescription()).contains("format");
    }

    @Test
    void glyphIdsAreRangeChecked() {
        assertThatThrownBy(() -> FONT.glyphMetrics(-1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FONT.glyphMetrics(FONT.glyphCount())).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> FONT.glyphBounds(FONT.glyphCount())).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void measuresTextFromAdvanceWidthsOnly() {
        // H e l l o _ F i s c a in Arial units: 1479 1139 455 455 1139 569 1251 455 1024 1024 1139 = 10129
        assertThat(TextMeasurer.advanceUnits(FONT, "Hello Fisca")).isEqualTo(10_129);
        assertThat(TextMeasurer.measure(FONT, "Hello Fisca", 12)).isEqualTo(10_129 * 12 / 2048.0);
        assertThat(TextMeasurer.measure(FONT, "", 12)).isZero();
        assertThat(TextMeasurer.measure(FONT, "Hello Fisca", 24)).isEqualTo(2 * TextMeasurer.measure(FONT, "Hello Fisca", 12));
        assertThat(TextMeasurer.measureCodePoint(FONT, 'A', 10)).isEqualTo(1366 * 10 / 2048.0);
    }

    @Test
    void measuresVietnameseWithoutFallingBackToNotdef() {
        double width = TextMeasurer.measure(FONT, "Xin chào Việt Nam", 12);
        long expected = "Xin chào Việt Nam".codePoints()
                .mapToLong(cp -> FONT.glyphMetrics(FONT.glyphId(cp)).advanceWidth()).sum();
        assertThat(width).isEqualTo(expected * 12 / 2048.0).isGreaterThan(80).isLessThan(120);
        // A precomposed letter has the advance of its base letter in this font.
        assertThat(TextMeasurer.advanceUnits(FONT, "ế")).isEqualTo(TextMeasurer.advanceUnits(FONT, "e"));
        assertThat(TextMeasurer.advanceUnits(FONT, "Đặng Nguyễn")).isPositive();
    }

    @Test
    void missingCodePointsAreMeasuredWithTheNotdefAdvance() {
        long notdef = FONT.glyphMetrics(0).advanceWidth();
        assertThat(TextMeasurer.advanceUnits(FONT, "𓀀")).as("one code point, counted once").isEqualTo(notdef);
    }

    @Test
    void measurerRejectsBadSizes() {
        assertThatThrownBy(() -> TextMeasurer.measure(FONT, "a", -1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> TextMeasurer.measure(FONT, "a", Double.NaN)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void notoSansCoversVietnameseToo() {
        FontFace noto = FontFaces.load(TestFonts.noto("NotoSans-Regular.ttf"));
        assertThat(noto.names().family()).isEqualTo("Noto Sans");
        for (String text : VIETNAMESE) {
            assertThat(noto.supportsText(text)).as(text).isTrue();
        }
        assertThat(noto.unitsPerEm()).isEqualTo(1000);
    }

    @Test
    void loadsFromPathBytesAndStreamIdentically() throws IOException {
        Path path = Path.of(System.getProperty("fisca.fonts.dir"), TestFonts.LIBERATION_SANS);
        byte[] bytes = Files.readAllBytes(path);
        FontFace fromPath = FontFaces.load(path);
        FontFace fromBytes = FontFaces.load(bytes);
        FontFace fromStream;
        try (ByteArrayInputStream in = new ByteArrayInputStream(bytes)) {
            fromStream = FontFaces.load(in);
        }
        for (FontFace face : List.of(fromPath, fromBytes, fromStream)) {
            assertThat(face.names()).isEqualTo(FONT.names());
            assertThat(face.glyphId('Ế')).isEqualTo(FONT.glyphId('Ế'));
            assertThat(face.metrics()).isEqualTo(FONT.metrics());
        }
        bytes[100] ^= 0x55; // later changes to the caller's array must not affect a loaded face
        assertThat(fromBytes.glyphId('A')).isEqualTo(FONT.glyphId('A'));
    }
}
