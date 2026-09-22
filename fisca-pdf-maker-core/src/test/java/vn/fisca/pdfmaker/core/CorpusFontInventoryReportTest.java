package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D25: font families of the real-file corpus ({@code fisca.pdfmaker.corpusDir},
 * never committed) that the bundled fonts do not provide, written to
 * {@code fisca.pdfmaker.corpusWorkDir}/{@code font-inventory.md} (default
 * {@code target/corpus-comparison}). Highlighted and filled variants use the
 * fonts of their source, so only the files themselves are rendered.
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.corpusDir", matches = ".+")
class CorpusFontInventoryReportTest {

    @Test
    void reportsFontFamiliesTheBundledFontsLack() throws Exception {
        Path corpus = Path.of(System.getProperty("fisca.pdfmaker.corpusDir"));
        Path work = Files.createDirectories(Path.of(System.getProperty("fisca.pdfmaker.corpusWorkDir",
                Path.of("target", "corpus-comparison").toString())));
        FontLibrary bundledOnly = FontInventory.bundledOnlyLibrary();
        DocumentRenderer renderer = new DefaultDocumentRenderer(bundledOnly, OoxmlPackageGuard.DEFAULT_LIMITS);
        FontInventory inventory = new FontInventory(bundledOnly, FontInventory.installedLibrary());
        int documents = 0;

        try (Stream<Path> files = Files.list(corpus)) {
            for (Path file : files.sorted().toList()) {
                String name = file.getFileName().toString();
                String lower = name.toLowerCase(Locale.ROOT);

                if (!(lower.endsWith(".docx") || lower.endsWith(".xlsx")) || lower.startsWith("~$")) {
                    continue;
                }

                inventory.add(name, renderer.render(RenderRequest.builder(
                        InputDocument.of(Files.readAllBytes(file), name)).build()).warnings());
                documents++;
            }
        }

        String report = inventory.report(documents);
        System.out.println(report);
        Files.writeString(work.resolve("font-inventory.md"), report);
        assertThat(documents).isPositive();
    }
}
