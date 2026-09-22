package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import vn.fisca.pdfmaker.api.DocumentRenderer;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D21: cost of rendering the real-file corpus ({@code fisca.pdfmaker.corpusDir},
 * never committed) with the production renderer, written to
 * {@code fisca.pdfmaker.corpusWorkDir}/{@code resource-profile.md} (default
 * {@code target/corpus-comparison}). Takes several minutes: every minimum
 * heap is a binary search over child JVMs.
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.corpusDir", matches = ".+")
class RenderResourceProfileReportTest {

    private static final int LOW_MB = 16;
    private static final int HIGH_MB = 1024;
    private static final int STEP_MB = 8;
    private static final int HEAVIEST = 6;
    private static final int[] PARALLELISM = {1, 2, 4, 8};

    @Test
    void reportsHeapAndCpuOfTheCorpus() throws Exception {
        Path corpus = Path.of(System.getProperty("fisca.pdfmaker.corpusDir"));
        Path work = Files.createDirectories(Path.of(System.getProperty("fisca.pdfmaker.corpusWorkDir",
                Path.of("target", "corpus-comparison").toString())));
        List<Path> files;

        try (Stream<Path> listing = Files.list(corpus)) {
            files = listing.filter(file -> {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                return (name.endsWith(".docx") || name.endsWith(".xlsx")) && !name.startsWith("~$");
            }).sorted().toList();
        }

        DocumentRenderer renderer = RenderResourceProfile.productionRenderer();
        List<RenderResourceProfile.Cost> costs = new ArrayList<>();

        for (Path file : files) {
            costs.add(RenderResourceProfile.measure(renderer, file.getFileName().toString(),
                    Files.readAllBytes(file), 2, 5));
        }

        costs.sort(Comparator.comparingDouble(RenderResourceProfile.Cost::allocatedMb).reversed());
        StringBuilder report = new StringBuilder("# Render resource profile\n\n")
                .append(files.size()).append(" documents, production renderer (bundled fonts only), Java ")
                .append(Runtime.version()).append(", ").append(Runtime.getRuntime().availableProcessors())
                .append(" logical CPUs, default GC. Cost is the median of 5 renders after 2 warm-ups; ")
                .append("allocation counts all bytes the rendering thread allocated, mostly short-lived. ")
                .append("Minimum heap is the smallest -Xmx (step ").append(STEP_MB)
                .append(" MB) at which a child JVM finishes without OutOfMemoryError.\n\n")
                .append("## Per document\n\n")
                .append("| Document | Input KB | Pages | Output KB | Wall ms | CPU ms | Allocated MB | Minimum heap MB |\n")
                .append("|---|---|---|---|---|---|---|---|\n");
        int totalPages = 0;
        double totalCpu = 0;

        for (int index = 0; index < costs.size(); index++) {
            RenderResourceProfile.Cost cost = costs.get(index);
            String heap = "";

            if (index < HEAVIEST) {
                int minimum = RenderResourceProfile.minimumHeapMb(
                        List.of(corpus.resolve(cost.name())), 1, 2, LOW_MB, HIGH_MB, STEP_MB);
                heap = minimum < 0 ? "> " + HIGH_MB : Integer.toString(minimum);
            }

            totalPages += cost.pages();
            totalCpu += cost.cpuMs();
            report.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %.0f | %.0f | %.1f | %s |%n",
                    cost.name(), cost.inputBytes() / 1024, cost.pages(), cost.outputBytes() / 1024,
                    cost.wallMs(), cost.cpuMs(), cost.allocatedMb(), heap));
        }

        report.append(String.format(Locale.ROOT, "%nWhole corpus: %d pages, %.1f s CPU single-threaded.%n",
                totalPages, totalCpu / 1000));

        report.append("\n## Concurrent renders\n\n")
                .append("Each row renders every document once per round with a pool of N threads on a shared ")
                .append("renderer. Throughput and latency are measured at -Xmx").append(HIGH_MB)
                .append("m after one sequential warm-up render of every file; latency is one render, ")
                .append("queueing excluded. Minimum heaps vary by about one G1 sizing step between runs.\n\n")
                .append("| Workload | Threads | Minimum heap MB | Renders/s at ").append(HIGH_MB)
                .append(" MB | p95 ms | Max ms |\n")
                .append("|---|---|---|---|---|---|\n");

        for (int parallelism : PARALLELISM) {
            int minimum = RenderResourceProfile.minimumHeapMb(files, parallelism, 1, LOW_MB, HIGH_MB, STEP_MB);
            RenderResourceProfile.Child throughput = RenderResourceProfile.fits(HIGH_MB, files, parallelism, 3);
            report.append(String.format(Locale.ROOT, "| whole corpus | %d | %s | %.1f | %d | %d |%n", parallelism,
                    minimum < 0 ? "> " + HIGH_MB : Integer.toString(minimum), throughput.rendersPerSecond(),
                    throughput.p95Ms(), throughput.maxMs()));
        }

        Path heaviest = corpus.resolve(costs.get(0).name());

        for (int parallelism : PARALLELISM) {
            int minimum = RenderResourceProfile.minimumHeapMb(
                    List.of(heaviest), parallelism, parallelism * 2, LOW_MB, HIGH_MB, STEP_MB);
            RenderResourceProfile.Child throughput =
                    RenderResourceProfile.fits(HIGH_MB, List.of(heaviest), parallelism, parallelism * 4);
            report.append(String.format(Locale.ROOT, "| %s only | %d | %s | %.1f | %d | %d |%n",
                    costs.get(0).name(), parallelism, minimum < 0 ? "> " + HIGH_MB : Integer.toString(minimum),
                    throughput.rendersPerSecond(), throughput.p95Ms(), throughput.maxMs()));
        }

        System.out.println(report);
        Files.writeString(work.resolve("resource-profile.md"), report);
        assertThat(costs).isNotEmpty();
    }
}
