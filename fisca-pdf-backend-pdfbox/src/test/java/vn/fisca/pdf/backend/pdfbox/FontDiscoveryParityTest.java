package vn.fisca.pdf.backend.pdfbox;

import org.junit.jupiter.api.Test;
import vn.fisca.font.discovery.InstalledFontFace;
import vn.fisca.font.discovery.InstalledFontScanners;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.PdfBackends;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The PDFBox-free scanners must index exactly what the legacy PDFBox discovery indexed, and the adapter must plug its
 * backend into the service registry.
 */
class FontDiscoveryParityTest {

    private static final Path BUNDLED = Path.of("..", "fisca-pdf-maker-core", "src", "main", "resources",
            "vn", "fisca", "pdfmaker", "core", "fonts");
    private static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts");
    private static final Path WINDOWS = Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"), "Fonts");

    @Test
    void adapterRegistersItsBackend() {
        assertThat(PdfBackends.create(PdfBackendType.PDFBOX)).isInstanceOf(PdfBoxBackend.class);
    }

    @Test
    void standaloneScannerMatchesLegacyDiscoveryOnRepositoryFonts() throws IOException {
        assertThat(mismatches(List.of(BUNDLED, NOTO), ".ttf", ".otf")).isEmpty();
    }

    @Test
    void standaloneScannerMatchesLegacyDiscoveryOnInstalledFonts() throws IOException {
        assumeTrue(Files.isDirectory(WINDOWS), "no Windows font directory on this machine");
        assertThat(mismatches(List.of(WINDOWS), ".ttf", ".otf")).isEmpty();
    }

    @Test
    void collectionScannerMatchesLegacyDiscoveryOnInstalledCollections() throws IOException {
        assumeTrue(Files.isDirectory(WINDOWS), "no Windows font directory on this machine");
        assertThat(mismatches(List.of(WINDOWS), ".ttc")).isEmpty();
    }

    private static List<String> mismatches(List<Path> directories, String... extensions) throws IOException {
        List<String> differences = new ArrayList<>();
        int compared = 0;
        for (Path directory : directories) {
            List<Path> files;
            try (Stream<Path> walk = Files.walk(directory, 3)) {
                files = walk.filter(Files::isRegularFile)
                        .filter(path -> {
                            String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                            return java.util.Arrays.stream(extensions).anyMatch(name::endsWith);
                        }).sorted().toList();
            }
            for (Path file : files) {
                compared++;
                List<InstalledFontFace> legacy = legacy(file);
                List<InstalledFontFace> current = current(file);
                if (!legacy.equals(current)) {
                    differences.add(file.getFileName() + ": legacy=" + legacy + " current=" + current);
                }
            }
        }
        assertThat(compared).as("fonts compared").isPositive();
        return differences;
    }

    /** The legacy result; PDFBox failing to parse a file means the old catalog skipped it (empty). */
    private static List<InstalledFontFace> legacy(Path file) {
        try {
            return InstalledFontDiscovery.scan(file).stream()
                    .map(face -> new InstalledFontFace(face.family(), face.bold(), face.italic(), face.weight(),
                            face.widthClass(), face.collectionName())).toList();
        } catch (IOException | RuntimeException unparsable) {
            return List.of();
        }
    }

    private static List<InstalledFontFace> current(Path file) {
        try {
            return InstalledFontScanners.scan(file);
        } catch (IOException | RuntimeException unparsable) {
            return List.of();
        }
    }
}
