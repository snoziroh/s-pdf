package vn.fisca.font;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Untrusted-input behaviour: every defect ends in {@link FontFormatException}, never another exception. */
class MalformedFontTest {

    private static final byte[] GOOD = TestFonts.bundled(TestFonts.LIBERATION_SANS);

    private static byte[] copy() {
        return GOOD.clone();
    }

    /** Position of the directory record for {@code tag}: tag, checksum, offset (+8), length (+12). */
    private static int record(byte[] font, String tag) {
        int numTables = u16(font, 4);
        for (int i = 0; i < numTables; i++) {
            int at = 12 + 16 * i;
            if (new String(font, at, 4, StandardCharsets.ISO_8859_1).equals(tag)) {
                return at;
            }
        }
        throw new AssertionError("no table " + tag);
    }

    private static int tableAt(byte[] font, String tag) {
        return (int) u32(font, record(font, tag) + 8);
    }

    private static int u16(byte[] d, int at) {
        return ((d[at] & 0xFF) << 8) | (d[at + 1] & 0xFF);
    }

    private static long u32(byte[] d, int at) {
        return ((long) u16(d, at) << 16) | u16(d, at + 2);
    }

    private static void put16(byte[] d, int at, int value) {
        d[at] = (byte) (value >> 8);
        d[at + 1] = (byte) value;
    }

    private static void put32(byte[] d, int at, long value) {
        put16(d, at, (int) (value >> 16));
        put16(d, at + 2, (int) value);
    }

    private static void assertRejected(byte[] font) {
        assertThatThrownBy(() -> FontFaces.load(font)).isInstanceOf(FontFormatException.class);
    }

    @Test
    void theUntouchedFontLoads() {
        assertThat(FontFaces.load(copy()).glyphCount()).isPositive();
    }

    @Test
    void emptyAndTinyInputs() {
        assertRejected(new byte[0]);
        assertRejected(new byte[11]);
        assertRejected(new byte[12]);
        assertRejected("this is not a font at all".getBytes(StandardCharsets.US_ASCII));
    }

    @Test
    void everyTruncationIsRejected() {
        for (int cut : List.of(1, 4, 11, 12, 13, 27, 28, 100, 200, 500, 5_000, 100_000, GOOD.length / 2,
                GOOD.length - 1000, GOOD.length - 1)) {
            assertRejected(java.util.Arrays.copyOf(GOOD, cut));
        }
        Random random = new Random(7);
        for (int i = 0; i < 100; i++) {
            assertRejected(java.util.Arrays.copyOf(GOOD, random.nextInt(GOOD.length)));
        }
    }

    @Test
    void unsupportedKindsAreReportedAsSuch() {
        // The scaler names the outline kind, but the tables decide: OTTO over 'glyf' outlines still loads.
        byte[] otto = copy();
        System.arraycopy("OTTO".getBytes(StandardCharsets.US_ASCII), 0, otto, 0, 4);
        assertThat(FontFaces.load(otto)).isInstanceOf(TrueTypeFontFace.class);
        byte[] collection = copy();
        System.arraycopy("ttcf".getBytes(StandardCharsets.US_ASCII), 0, collection, 0, 4);
        assertThatThrownBy(() -> FontFaces.load(collection)).isInstanceOf(UnsupportedFontFormatException.class);

        byte[] cff2Table = copy();
        System.arraycopy("CFF2".getBytes(StandardCharsets.US_ASCII), 0, cff2Table, record(cff2Table, "glyf"), 4);
        assertThatThrownBy(() -> FontFaces.load(cff2Table)).isInstanceOf(UnsupportedFontFormatException.class);

        // A 'CFF ' table that holds no CFF program is damaged, not unsupported.
        byte[] cffTable = copy();
        System.arraycopy("CFF ".getBytes(StandardCharsets.US_ASCII), 0, cffTable, record(cffTable, "glyf"), 4);
        assertThatThrownBy(() -> FontFaces.load(cffTable)).isInstanceOf(FontFormatException.class);

        byte[] unknown = copy();
        System.arraycopy("abcd".getBytes(StandardCharsets.US_ASCII), 0, unknown, 0, 4);
        assertThatThrownBy(() -> FontFaces.load(unknown)).isInstanceOf(FontFormatException.class)
                .isNotInstanceOf(UnsupportedFontFormatException.class);

        byte[] trueScaler = copy();
        System.arraycopy("true".getBytes(StandardCharsets.US_ASCII), 0, trueScaler, 0, 4);
        assertThat(FontFaces.load(trueScaler).glyphCount()).isPositive();
    }

    @Test
    void invalidDirectories() {
        byte[] none = copy();
        put16(none, 4, 0);
        assertRejected(none);

        byte[] huge = copy();
        put16(huge, 4, 0xFFFF);
        assertRejected(huge);

        byte[] duplicate = copy();
        System.arraycopy(duplicate, 12 + 16, duplicate, 12, 4);
        assertRejected(duplicate);

        byte[] pastEof = copy();
        put32(pastEof, record(pastEof, "cmap") + 8, 0xFFFFFFFFL);
        assertRejected(pastEof);

        byte[] overflow = copy();
        put32(overflow, record(overflow, "hmtx") + 12, 0xFFFFFFFFL);
        assertRejected(overflow);

        byte[] insideDirectory = copy();
        put32(insideDirectory, record(insideDirectory, "head") + 8, 0);
        assertRejected(insideDirectory);

        byte[] missing = copy();
        System.arraycopy("zzzz".getBytes(StandardCharsets.US_ASCII), 0, missing, record(missing, "hhea"), 4);
        assertRejected(missing);
    }

    @Test
    void invalidHeadTable() {
        for (int unitsPerEm : new int[]{0, 15, 16_385, 65_535}) {
            byte[] font = copy();
            put16(font, tableAt(font, "head") + 18, unitsPerEm);
            assertRejected(font);
        }
        byte[] magic = copy();
        put32(magic, tableAt(magic, "head") + 12, 0xDEADBEEFL);
        assertRejected(magic);
        byte[] locFormat = copy();
        put16(locFormat, tableAt(locFormat, "head") + 50, 2);
        assertRejected(locFormat);
        byte[] shortHead = copy();
        put32(shortHead, record(shortHead, "head") + 12, 20);
        assertRejected(shortHead);
    }

    @Test
    void invalidGlyphCounts() {
        byte[] zero = copy();
        put16(zero, tableAt(zero, "maxp") + 4, 0);
        assertRejected(zero);
        byte[] huge = copy();
        put16(huge, tableAt(huge, "maxp") + 4, 65_535);
        assertRejected(huge);
        byte[] noMetrics = copy();
        put16(noMetrics, tableAt(noMetrics, "hhea") + 34, 0);
        assertRejected(noMetrics);
        byte[] tooManyMetrics = copy();
        put16(tooManyMetrics, tableAt(tooManyMetrics, "hhea") + 34, 65_535);
        assertRejected(tooManyMetrics);
    }

    @Test
    void truncatedTables() {
        for (String tag : List.of("hmtx", "loca", "cmap", "hhea", "maxp", "head")) {
            byte[] font = copy();
            put32(font, record(font, tag) + 12, 3);
            assertRejected(font);
        }
    }

    @Test
    void malformedCmap() {
        byte[] count = copy();
        put16(count, tableAt(count, "cmap") + 2, 0xFFFF);
        assertRejected(count);
        byte[] noSubtables = copy();
        put16(noSubtables, tableAt(noSubtables, "cmap") + 2, 0);
        assertRejected(noSubtables);
        byte[] offsets = copy();
        int cmap = tableAt(offsets, "cmap");
        int records = u16(offsets, cmap + 2);
        for (int i = 0; i < records; i++) {
            put32(offsets, cmap + 4 + 8 * i + 4, 0xFFFFFF00L);
        }
        assertRejected(offsets);
    }

    @Test
    void malformedLoca() {
        byte[] decreasing = copy();
        int loca = tableAt(decreasing, "loca");
        put32(decreasing, loca + 4, 0x7FFFFFFFL);
        assertRejected(decreasing);
        byte[] shortGlyf = copy();
        put32(shortGlyf, record(shortGlyf, "glyf") + 12, 4);
        assertRejected(shortGlyf);
    }

    @Test
    void damagedNameAndOs2AreTolerated() {
        byte[] name = copy();
        int at = tableAt(name, "name");
        put16(name, at + 4, 0xFFFF); // string storage offset far outside the table: names are skipped, font stays usable
        FontFace face = FontFaces.load(name);
        assertThat(face.names()).isEqualTo(FontNames.EMPTY);

        byte[] shortOs2 = copy();
        put32(shortOs2, record(shortOs2, "OS/2") + 12, 10);
        FontFace noMetrics = FontFaces.load(shortOs2);
        assertThat(noMetrics.metrics().hasOs2Metrics()).isFalse();
        assertThat(noMetrics.metrics().weightClass()).isEqualTo(400);
        assertThat(noMetrics.metrics().typoAscender()).isZero();

        byte[] tinyOs2 = copy();
        put32(tinyOs2, record(tinyOs2, "OS/2") + 12, 4);
        assertRejected(tinyOs2);
    }

    @Test
    void randomCorruptionNeverEscapesAsAnotherExceptionOrHangs() {
        Random random = new Random(20_261_006L);
        List<String> tags = List.of("head", "maxp", "hhea", "hmtx", "cmap", "loca", "name", "OS/2", "glyf");
        int loaded = 0;
        for (int iteration = 0; iteration < 600; iteration++) {
            byte[] font = copy();
            int flips = 1 + random.nextInt(6);
            for (int i = 0; i < flips; i++) {
                if (random.nextInt(4) == 0) {
                    font[random.nextInt(12 + 16 * u16(font, 4))] = (byte) random.nextInt(256); // directory
                } else {
                    String tag = tags.get(random.nextInt(tags.size()));
                    int base = (int) u32(GOOD, record(GOOD, tag) + 8);
                    long length = u32(GOOD, record(GOOD, tag) + 12);
                    font[base + random.nextInt((int) Math.min(length, 96))] = (byte) random.nextInt(256);
                }
            }
            try {
                FontFace face = FontFaces.load(font);
                loaded++;
                exercise(face);
            } catch (FontFormatException expected) {
                // controlled rejection
            }
        }
        assertThat(loaded).as("some mutations are harmless, so the exerciser really ran").isPositive();
    }

    private static void exercise(FontFace face) {
        for (int cp = 0; cp <= 0x1FFFF; cp += 7) {
            face.glyphId(cp);
        }
        for (int glyph = 0; glyph < face.glyphCount(); glyph++) {
            face.glyphMetrics(glyph);
            try {
                face.glyphBounds(glyph);
            } catch (FontFormatException expected) {
                // a damaged glyph header is reported when asked for
            }
        }
        TextMeasurer.measure(face, "Xin chào Việt Nam 😀", 12);
    }
}
