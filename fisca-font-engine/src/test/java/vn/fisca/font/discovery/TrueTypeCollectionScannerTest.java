package vn.fisca.font.discovery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.TestCollections;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrueTypeCollectionScannerTest {

    private static final Path FONTS = Path.of(System.getProperty("fisca.notofonts.dir"));
    private static final Path BUNDLED = Path.of(System.getProperty("fisca.fonts.dir"));
    private final TrueTypeCollectionScanner scanner = new TrueTypeCollectionScanner();

    @Test
    void acceptsOnlyCollections() {
        assertThat(scanner.accepts(Path.of("C:", "Fonts", "cambria.TTC"))).isTrue();
        assertThat(scanner.accepts(Path.of("NotoSans-Regular.ttf"))).isFalse();
    }

    @Test
    void indexesEveryMemberAsDiscoverableButNotRenderable(@TempDir Path directory) throws IOException {
        Path file = write(directory, "family.ttc", TestCollections.collection(
                read(FONTS, "NotoSans-Regular.ttf"), read(FONTS, "NotoSans-BoldItalic.ttf")));

        List<InstalledFontFace> faces = scanner.scan(file);

        assertThat(faces).hasSize(2).allSatisfy(face -> {
            assertThat(face.family()).isEqualTo("Noto Sans");
            assertThat(face.renderable()).isFalse();
        });
        assertThat(faces.get(0).collectionName()).isEqualTo("NotoSans-Regular");
        assertThat(faces.get(0).bold()).isFalse();
        assertThat(faces.get(1).collectionName()).isEqualTo("NotoSans-BoldItalic");
        assertThat(faces.get(1).bold()).isTrue();
        assertThat(faces.get(1).italic()).isTrue();
    }

    @Test
    void standaloneFacesAreRenderable() throws IOException {
        assertThat(new TrueTypeInstalledFontScanner().scan(FONTS.resolve("NotoSans-Regular.ttf")))
                .singleElement().satisfies(face -> assertThat(face.renderable()).isTrue());
    }

    @Test
    void registryIndexesCollectionsAndAnswersCoverage(@TempDir Path directory) throws IOException {
        byte[] collection = TestCollections.collection(read(FONTS, "NotoSans-Regular.ttf"));
        Path file = write(directory, "noto.ttc", collection);

        assertThat(InstalledFontScanners.scan(file)).hasSize(1);
        assertThat(InstalledFontScanners.collectionCovers(collection, "NotoSans-Regular", "Tiếng Việt")).isTrue();
        assertThat(InstalledFontScanners.collectionCovers(collection, "NotoSans-Regular", "中")).isFalse();
        assertThat(InstalledFontScanners.collectionCovers(collection, "Unknown", "a")).isFalse();
        assertThat(InstalledFontScanners.collectionCovers(new byte[0], "NotoSans", "a")).isFalse();
    }

    @Test
    void membersCanBeAddressedByIndexName() throws IOException {
        byte[] collection = TestCollections.collection(read(BUNDLED, "LiberationSans-Regular.ttf"));

        assertThat(InstalledFontScanners.collectionCovers(collection, "#0", "abc")).isTrue();
        assertThat(InstalledFontScanners.collectionCovers(collection, "#7", "abc")).isFalse();
        assertThat(InstalledFontScanners.collectionCovers(collection, "#x", "abc")).isFalse();
    }

    @Test
    void aDamagedMemberIsSkippedAndTheOthersAreStillIndexed(@TempDir Path directory) throws IOException {
        byte[] good = TestCollections.collection(read(FONTS, "NotoSans-Regular.ttf"), read(FONTS, "NotoSans-Bold.ttf"));
        int second = ByteBuffer.wrap(good).getInt(16);
        byte[] zeroTables = good.clone();
        ByteBuffer.wrap(zeroTables).putShort(second + 4, (short) 0);
        byte[] truncatedTables = good.clone();
        ByteBuffer.wrap(truncatedTables).putInt(recordOffset(good, second, "name") + 8, good.length - 4);

        assertThat(scanner.scan(write(directory, "zero.ttc", zeroTables))).hasSize(1);
        assertThat(scanner.scan(write(directory, "cut.ttc", truncatedTables))).hasSize(1);
    }

    @Test
    void malformedCollectionsFailWithoutOverflowOrHugeAllocation(@TempDir Path directory) throws IOException {
        byte[] good = TestCollections.collection(read(FONTS, "NotoSans-Regular.ttf"), read(FONTS, "NotoSans-Bold.ttf"));
        List<byte[]> bad = List.of(
                patched(good, 0, 0),
                Arrays.copyOf(good, 5),
                Arrays.copyOf(good, 14),
                patched(good, 8, 0xFFFFFFFF),
                patched(good, 8, 100_000),
                patched(good, 12, good.length + 1),
                patched(good, 12, 0xFFFFFFF0),
                patched(good, 16, ByteBuffer.wrap(good).getInt(12)),
                new byte[0]);
        int n = 0;
        for (byte[] data : bad) {
            Path file = write(directory, "bad" + n++ + ".ttc", data);
            assertThatThrownBy(() -> scanner.scan(file)).isInstanceOf(FontFormatException.class);
        }
        assertThatThrownBy(() -> scanner.scan(directory.resolve("missing.ttc"))).isInstanceOf(NoSuchFileException.class);
    }

    /** Position of the directory record of {@code tag} in the member starting at {@code member}. */
    private static int recordOffset(byte[] data, int member, String tag) {
        ByteBuffer buffer = ByteBuffer.wrap(data);
        int tables = buffer.getShort(member + 4) & 0xFFFF;
        for (int i = 0; i < tables; i++) {
            int at = member + 12 + i * 16;
            if (new String(data, at, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals(tag)) {
                return at;
            }
        }
        throw new IllegalStateException(tag);
    }

    private static byte[] read(Path directory, String name) throws IOException {
        return Files.readAllBytes(directory.resolve(name));
    }

    private static Path write(Path directory, String name, byte[] data) throws IOException {
        return Files.write(directory.resolve(name), data);
    }

    private static byte[] patched(byte[] data, int at, int value) {
        byte[] copy = data.clone();
        ByteBuffer.wrap(copy).putInt(at, value);
        return copy;
    }
}
