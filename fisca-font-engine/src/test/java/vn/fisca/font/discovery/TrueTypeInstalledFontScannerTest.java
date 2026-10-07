package vn.fisca.font.discovery;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TrueTypeInstalledFontScannerTest {

    private static final Path FONTS = Path.of(System.getProperty("fisca.notofonts.dir"));
    private final TrueTypeInstalledFontScanner scanner = new TrueTypeInstalledFontScanner();

    @Test
    void readsFamilyAndStyleOfStandaloneFonts() throws IOException {
        assertThat(scanner.scan(FONTS.resolve("NotoSans-Regular.ttf"))).singleElement().satisfies(face -> {
            assertThat(face.family()).isEqualTo("Noto Sans");
            assertThat(face.bold()).isFalse();
            assertThat(face.italic()).isFalse();
            assertThat(face.weight()).isEqualTo(400);
            assertThat(face.collectionName()).isNull();
        });
        assertThat(scanner.scan(FONTS.resolve("NotoSans-BoldItalic.ttf"))).allSatisfy(face -> {
            assertThat(face.bold()).isTrue();
            assertThat(face.italic()).isTrue();
        });
    }

    @Test
    void collectionsAreNotAcceptedAndNeedAProvider() {
        assertThat(scanner.accepts(Path.of("C:", "Fonts", "cambria.TTC"))).isFalse();
        assertThat(scanner.accepts(Path.of("NotoSans-Regular.ttf"))).isTrue();
    }

    @Test
    void restrictedLicenseFontsYieldNoFaces(@TempDir Path directory) throws IOException {
        byte[] font = Files.readAllBytes(FONTS.resolve("NotoSans-Regular.ttf"));
        int os2 = tableOffset(font, "OS/2");
        font[os2 + 8] = 0;
        font[os2 + 9] = 0x02; // fsType 2: restricted license embedding
        Path restricted = directory.resolve("restricted.ttf");
        Files.write(restricted, font);

        assertThat(scanner.scan(restricted)).isEmpty();
    }

    @Test
    void cffAndForeignDataYieldNoFacesAndTruncatedFontsFailAsIo(@TempDir Path directory) throws IOException {
        Path cff = directory.resolve("cff.otf");
        Files.write(cff, new byte[] {'O', 'T', 'T', 'O', 0, 0, 0, 0, 0, 0, 0, 0});
        Path notAFont = directory.resolve("readme.ttf");
        Files.writeString(notAFont, "this is not a font file at all");
        byte[] font = Files.readAllBytes(FONTS.resolve("NotoSans-Regular.ttf"));
        Path truncated = directory.resolve("truncated.ttf");
        Files.write(truncated, Arrays.copyOf(font, tableOffset(font, "name") + 4));

        assertThat(scanner.scan(cff)).isEmpty();
        assertThat(scanner.scan(notAFont)).isEmpty();
        assertThatThrownBy(() -> scanner.scan(truncated)).isInstanceOf(IOException.class);
    }

    @Test
    void registryUsesTheBuiltInScannerAndIgnoresCollectionsWithoutProvider() throws IOException {
        assertThat(InstalledFontScanners.scan(FONTS.resolve("NotoSans-Regular.ttf"))).hasSize(1);
        assertThat(InstalledFontScanners.scan(Path.of("missing", "cambria.ttc"))).isEqualTo(List.of());
        assertThat(InstalledFontScanners.collectionCovers(new byte[0], "Member", "a")).isFalse();
    }

    private static int tableOffset(byte[] font, String tag) {
        ByteBuffer buffer = ByteBuffer.wrap(font);
        int count = buffer.getShort(4) & 0xFFFF;
        for (int i = 0; i < count; i++) {
            int at = 12 + i * 16;
            if (new String(font, at, 4, java.nio.charset.StandardCharsets.ISO_8859_1).equals(tag)) {
                return buffer.getInt(at + 8);
            }
        }
        throw new IllegalStateException(tag);
    }
}
