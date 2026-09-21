package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import vn.fisca.pdfmaker.api.DocumentRenderer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * F30: batch comparison on a directory of real documents that must not be
 * committed ({@code fisca.pdfmaker.corpusDir}), see
 * {@code docs/FIDELITY_MEASUREMENT.md}.
 *
 * <p>Everything goes to {@code fisca.pdfmaker.corpusWorkDir} (default
 * {@code target/corpus-comparison}): {@code inputs/} holds each file and its
 * highlighted/filled variants, ready for the Office and Gotenberg export
 * scripts, which write to {@code office/} and {@code gotenberg/};
 * {@code pdf-maker/} holds our PDFs and {@code report.md} the result. Fonts as
 * {@link OfficeReferenceReportTest}. The test only fails when there is nothing
 * to compare; render failures are reported, not thrown.</p>
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.corpusDir", matches = ".+")
class CorpusComparisonReportTest {

    @Test
    void reportsCorpusAgainstOfficeAndGotenberg() throws Exception {
        Path corpus = Path.of(System.getProperty("fisca.pdfmaker.corpusDir"));
        Path work = Path.of(System.getProperty("fisca.pdfmaker.corpusWorkDir",
                Path.of("target", "corpus-comparison").toString()));
        Path inputs = Files.createDirectories(work.resolve("inputs"));
        Path outputs = Files.createDirectories(work.resolve("pdf-maker"));
        boolean systemFonts = "system".equals(System.getProperty("fisca.pdfmaker.referenceFonts"));
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(systemFonts)
                .bundledFonts(true)
                .downloadFonts(false)
                .build();
        List<CorpusComparison.Row> rows = new ArrayList<>();

        try (Stream<Path> files = Files.list(corpus)) {
            for (Path file : files.sorted().toList()) {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);

                if (!(name.endsWith(".docx") || name.endsWith(".xlsx")) || name.startsWith("~$")) {
                    continue;
                }

                for (CorpusComparison.Input input : CorpusComparison.variants(file)) {
                    Files.write(inputs.resolve(input.fileName()), input.bytes());
                    rows.add(CorpusComparison.compare(input, renderer,
                            work.resolve("office"), work.resolve("gotenberg"), outputs));
                }
            }
        }

        String report = CorpusComparison.report(rows, PlaceholderGeometryE2eTest.TOLERANCE_POINTS,
                systemFonts ? "installed + bundled" : "bundled only");
        System.out.println(report);
        Files.writeString(work.resolve("report.md"), report);
        assertThat(rows).isNotEmpty();
    }
}
