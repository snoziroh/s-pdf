package vn.fisca.font;

import org.apache.fontbox.ttf.TrueTypeFont;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrueTypeCollectionTest {

    private static final byte[] SANS = TestFonts.bundled("LiberationSans-Regular.ttf");
    private static final byte[] SERIF_ITALIC = TestFonts.bundled("LiberationSerif-Italic.ttf");
    private static final byte[] NOTO = TestFonts.noto("NotoSans-Bold.ttf");

    @Test
    void readsMemberDirectoryNamesAndCoverage() {
        TrueTypeCollection collection = TrueTypeCollection.parse(TestCollections.collection(SANS, SERIF_ITALIC, NOTO));

        assertThat(collection.header().memberCount()).isEqualTo(3);
        assertThat(collection.header().majorVersion()).isEqualTo(1);
        assertThat(collection.postScriptName(0)).isEqualTo("LiberationSans");
        assertThat(collection.postScriptName(1)).isEqualTo("LiberationSerif-Italic");
        assertThat(collection.indexOf("NotoSans-Bold")).isEqualTo(2);
        assertThat(collection.indexOf("Missing")).isEqualTo(-1);
        assertThat(collection.supportsText(0, "Hello")).isTrue();
        assertThat(collection.supportsText(0, "中")).isFalse();
    }

    @Test
    void extractsEachMemberAsAStandaloneFontThatLoadsAndMeasuresLikeTheOriginal() throws IOException {
        byte[][] originals = {SANS, SERIF_ITALIC, NOTO};
        TrueTypeCollection collection = TrueTypeCollection.parse(TestCollections.collection(originals));

        for (int i = 0; i < originals.length; i++) {
            byte[] extracted = collection.extract(i);
            FontFace ours = FontFaces.load(extracted);
            FontFace original = FontFaces.load(originals[i]);
            assertThat(extracted.length % 4).isZero();
            assertThat(ours.supportsText("Tiếng Việt có dấu")).as("member " + i).isTrue();
            for (int codePoint : "Hello ạ ế ữ".codePoints().toArray()) {
                assertThat(ours.glyphId(codePoint)).isEqualTo(original.glyphId(codePoint));
                assertThat(ours.glyphMetrics(ours.glyphId(codePoint)))
                        .isEqualTo(original.glyphMetrics(original.glyphId(codePoint)));
            }
            try (TrueTypeFont reference = new org.apache.fontbox.ttf.TTFParser()
                    .parse(new org.apache.pdfbox.io.RandomAccessReadBuffer(extracted))) {
                assertThat(reference.getName()).isEqualTo(collection.postScriptName(i));
                assertThat(reference.getNumberOfGlyphs()).isEqualTo(ours.glyphCount());
            }
        }
        assertThat(collection.memberIndex("LiberationSerif-Italic")).isEqualTo(1);
        assertThat(collection.memberIndex("#2")).isEqualTo(2);
        assertThat(collection.memberIndex("#3")).isEqualTo(-1);
        assertThat(collection.memberIndex("#x")).isEqualTo(-1);
    }

    @Test
    void acceptsVersionTwoAndRejectsOtherVersions() {
        assertThat(TrueTypeCollection.parse(TestCollections.collection(0x00020000, SANS)).header().majorVersion())
                .isEqualTo(2);
        assertThatThrownBy(() -> TrueTypeCollection.parse(TestCollections.collection(0x00030000, SANS)))
                .isInstanceOf(FontFormatException.class).hasMessageContaining("version");
        assertThatThrownBy(() -> TrueTypeCollection.parse(TestCollections.collection(0x00010001, SANS)))
                .isInstanceOf(FontFormatException.class);
    }

    @Test
    void agreesWithFontBoxOnEveryMember() throws IOException {
        byte[] data = TestCollections.collection(SANS, SERIF_ITALIC, NOTO);
        TrueTypeCollection ours = TrueTypeCollection.parse(data);
        List<TrueTypeFont> reference = new ArrayList<>();
        try (org.apache.fontbox.ttf.TrueTypeCollection collection =
                     new org.apache.fontbox.ttf.TrueTypeCollection(new ByteArrayInputStream(data))) {
            collection.processAllFonts(reference::add);
            assertThat(reference).hasSize(ours.header().memberCount());
            for (int i = 0; i < reference.size(); i++) {
                TrueTypeFont font = reference.get(i);
                assertThat(ours.postScriptName(i)).as("member " + i).isEqualTo(font.getName());
                assertThat(ours.member(i).hasTable("glyf")).isEqualTo(font.getTableMap().containsKey("glyf"));
                var lookup = font.getUnicodeCmapLookup(false);
                for (String probe : List.of("Hello", "ạ ế ữ", "中", "→")) {
                    boolean expected = probe.codePoints().allMatch(cp -> lookup.getGlyphId(cp) != 0);
                    assertThat(ours.supportsText(i, probe)).as("member " + i + " covers " + probe).isEqualTo(expected);
                }
            }
        }
    }

    @Test
    void rejectsMalformedHeaders() {
        byte[] good = TestCollections.collection(SANS, NOTO);

        assertMalformed(patched(good, 0, 0x74746366 ^ 1), "ttcf");
        assertMalformed(new byte[] {0x74, 0x74, 0x63, 0x66}, "Truncated");
        assertMalformed(Arrays.copyOf(good, 14), "Truncated");
        assertMalformed(patched(good, 8, 0), "member count");
        assertMalformed(patched(good, 8, 257), "member count");
        assertMalformed(patched(good, 8, 0xFFFFFFFF), "member count");
        assertMalformed(patched(good, 8, 200), "outside");
        assertMalformed(patched(good, 12, good.length + 100), "outside");
        assertMalformed(patched(good, 12, 0xFFFFFFFF), "outside");
        assertMalformed(patched(good, 12, 8), "outside");
        assertMalformed(patched(good, 16, ByteBuffer.wrap(good).getInt(12)), "share offset");
    }

    @Test
    void damagedMembersFailAsFormatErrorsWithoutAffectingOthers() {
        byte[] good = TestCollections.collection(SANS, NOTO);
        int second = ByteBuffer.wrap(good).getInt(16);

        List<TrueTypeCollection> damagedCollections = List.of(
                TrueTypeCollection.parse(patchedShort(good, second + 4, 0)),
                TrueTypeCollection.parse(patchedShort(good, second + 4, 0xFFFF)),
                TrueTypeCollection.parse(patched(good, second + 12 + 8, 0x7FFFFFF0)),
                TrueTypeCollection.parse(patched(good, second, 0x74746366)));

        for (TrueTypeCollection damaged : damagedCollections) {
            assertThatThrownBy(() -> damaged.member(1)).isInstanceOf(FontFormatException.class);
            assertThat(damaged.postScriptName(0)).isEqualTo("LiberationSans");
            assertThat(damaged.indexOf("NotoSans-Bold")).isEqualTo(-1);
        }
    }

    @Test
    void rejectsACollectionBeyondTheFontSizeLimit() {
        assertThatThrownBy(() -> TrueTypeCollection.parse(new byte[SfntFont.MAX_FONT_BYTES + 1]))
                .isInstanceOf(FontFormatException.class).hasMessageContaining("limit");
    }

    @Test
    void collectionsStayUnsupportedForRendering() {
        assertThatThrownBy(() -> FontFaces.load(TestCollections.collection(SANS)))
                .isInstanceOf(UnsupportedFontFormatException.class);
    }

    private static void assertMalformed(byte[] data, String message) {
        assertThatThrownBy(() -> TrueTypeCollection.parse(data))
                .isInstanceOf(FontFormatException.class).hasMessageContaining(message);
    }

    private static byte[] patched(byte[] data, int at, int value) {
        byte[] copy = data.clone();
        ByteBuffer.wrap(copy).putInt(at, value);
        return copy;
    }

    private static byte[] patchedShort(byte[] data, int at, int value) {
        byte[] copy = data.clone();
        ByteBuffer.wrap(copy).putShort(at, (short) value);
        return copy;
    }
}
