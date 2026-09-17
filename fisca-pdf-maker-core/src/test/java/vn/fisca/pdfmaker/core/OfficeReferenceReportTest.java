package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Local report on a directory of real documents that must not be committed.
 *
 * <p>Each {@code name.docx}/{@code name.xlsx} is compared with
 * {@code name.docx.reference.pdf} exported by {@code tools/export-office-reference.ps1},
 * looked up next to the input or in {@code fisca.pdfmaker.referencePdfDir}.
 * Fonts: {@code fisca.pdfmaker.referenceFonts=bundled} (default, like an
 * offline server) or {@code system} (fonts installed on this machine). The
 * report is printed and written to {@code target/office-reference-report.md};
 * the test only fails when a document cannot be rendered.</p>
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.referenceDir", matches = ".+")
class OfficeReferenceReportTest {

    private static final double TOLERANCE = PlaceholderGeometryE2eTest.TOLERANCE_POINTS;

    @Test
    void reportsPlaceholderGeometryAgainstOfficeReferences() throws Exception {
        Path inputs = Path.of(System.getProperty("fisca.pdfmaker.referenceDir"));
        Path references = Path.of(System.getProperty("fisca.pdfmaker.referencePdfDir", inputs.toString()));
        boolean systemFonts = "system".equals(System.getProperty("fisca.pdfmaker.referenceFonts"));
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(systemFonts)
                .bundledFonts(true)
                .downloadFonts(false)
                .build();
        List<String> report = new ArrayList<>();
        report.add("Fonts: " + (systemFonts ? "installed + bundled" : "bundled only") + "\n");
        report.add(OfficeReferenceComparison.header(TOLERANCE));

        try (Stream<Path> files = Files.list(inputs)) {
            for (Path input : files.sorted().toList()) {
                String name = input.getFileName().toString();
                Path reference = references.resolve(name + ".reference.pdf");

                if (!(name.endsWith(".docx") || name.endsWith(".xlsx")) || !Files.isRegularFile(reference)) {
                    continue;
                }

                byte[] rendered = renderer.render(RenderRequest.builder(
                        InputDocument.of(Files.readAllBytes(input), name)).build()).output();
                Files.write(Files.createDirectories(Path.of("target", "office-reference")).resolve(name + ".pdf"),
                        rendered);
                OfficeReferenceComparison comparison =
                        OfficeReferenceComparison.compare(rendered, Files.readAllBytes(reference));

                report.add(comparison.summary(name, TOLERANCE));
                comparison.placeholders().stream()
                        .filter(delta -> !delta.samePage() || delta.distance() > TOLERANCE)
                        .forEach(delta -> report.add(String.format(java.util.Locale.ROOT,
                                "|   ↳ %s | page %d / %d | | | | | dx=%.1f dy=%.1f | | |",
                                delta.key(), delta.page(), delta.referencePage(), delta.dx(), delta.dy())));
                comparison.missing().forEach(key -> report.add("|   ↳ missing " + key + " | | | | | | | | |"));
                comparison.unexpected().forEach(key -> report.add("|   ↳ extra " + key + " | | | | | | | | |"));
            }
        }

        String text = String.join("\n", report) + "\n";
        System.out.println(text);
        Files.writeString(Path.of("target", "office-reference-report.md"), text);
        assertThat(report).hasSizeGreaterThan(2);
    }
}
