package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D22: generated files as large as the production limits of DECISION-012
 * allow - 20 MB in, 1000 pages - rendered one at a time and four at once in
 * a child JVM with the 512 MB render heap, written to
 * {@code target/large-input-profile.md}. Enabled with
 * {@code -Dfisca.pdfmaker.largeInputProfile=true}; a measurement, it
 * records out-of-memory results instead of failing on them.
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.largeInputProfile", matches = "true")
class LargeInputProfileReportTest {

    private static final int HEAP_MB = 512;
    private static final int[] PARALLELISM = {1, 4};

    @TempDir
    Path directory;

    @Test
    void reportsLargeInputsAgainstTheProductionHeap() throws Exception {
        Random random = new Random(22);
        List<byte[]> photos = new ArrayList<>();

        for (int index = 0; index < 4; index++) {
            photos.add(LargeHostileInputE2eTest.noisePng(1500, 1000, index == 0, random));
        }

        Map<String, byte[]> files = new LinkedHashMap<>();
        files.put("2 scanned photos (DOCX)", LargeHostileInputE2eTest.docxWithPictures(photos.subList(0, 2)));
        files.put("3 scanned photos (DOCX)", LargeHostileInputE2eTest.docxWithPictures(photos.subList(0, 3)));
        files.put("4 scanned photos (DOCX)", LargeHostileInputE2eTest.docxWithPictures(photos));
        files.put("60,000 paragraphs (DOCX)", LargeHostileInputE2eTest.longDocument(60_000));
        files.put("20,000 paragraphs (DOCX)", LargeHostileInputE2eTest.longDocument(20_000));
        files.put("2 MB of numbers (XLSX)", LargeHostileInputE2eTest.streamedWorkbookOfSize(2L * 1024 * 1024));
        files.put("19 MB of numbers (XLSX)", LargeHostileInputE2eTest.streamedWorkbookOfSize(19L * 1024 * 1024));

        StringBuilder report = new StringBuilder("# Large inputs against the production heap\n\n")
                .append("Production renderer and RenderOptions (DECISION-011, DECISION-012), child JVM -Xmx")
                .append(HEAP_MB).append("m, the same file rendered by N threads at once. Java ")
                .append(Runtime.version()).append(", ").append(Runtime.getRuntime().availableProcessors())
                .append(" logical CPUs.\n\n| File | Input bytes | N | Outcome | Slowest ms |\n|---|---|---|---|---|\n");
        int index = 0;

        for (Map.Entry<String, byte[]> file : files.entrySet()) {
            Path path = Files.write(directory.resolve("input-" + index++ + ".bin"), file.getValue());

            for (int parallelism : PARALLELISM) {
                String outcome;
                String slowest;

                try {
                    RenderResourceProfile.Outcome result =
                            RenderResourceProfile.outcomes(HEAP_MB, List.of(path), parallelism).get(0);
                    outcome = result.outcome();
                    slowest = Long.toString(result.maxMs());
                } catch (IllegalStateException failure) {
                    if (!failure.getMessage().contains("out of memory")) {
                        throw failure;
                    }

                    outcome = "OutOfMemoryError";
                    slowest = "-";
                }

                report.append(String.format(Locale.ROOT, "| %s | %,d | %d | %s | %s |%n",
                        file.getKey(), file.getValue().length, parallelism, outcome, slowest));
            }
        }

        Path output = Path.of("target", "large-input-profile.md");
        Files.writeString(output, report);
        System.out.println(report);

        assertThat(output).exists();
    }
}
