package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D23 on the real-file corpus ({@code fisca.pdfmaker.corpusDir}, never
 * committed), written to {@code fisca.pdfmaker.corpusWorkDir}/{@code
 * long-run-performance.md} (default {@code target/corpus-comparison}):
 *
 * <ul>
 *     <li>soak — {@code fisca.pdfmaker.soakRounds} (default {@value #DEFAULT_SOAK_ROUNDS}) rounds of the
 *     whole corpus on one shared production renderer inside the production
 *     limits of DECISION-012 ({@value #THREADS} renders in flight, -Xmx{@value #HEAP_MB}m); the heap
 *     still in use after a full GC must not grow;</li>
 *     <li>latency — p50/p95 of one conversion, pdf-maker against the
 *     Gotenberg at {@code fisca.pdfmaker.gotenbergUrl} when given (for example
 *     {@code docker run --rm -p 3003:3000 gotenberg/gotenberg:8}).</li>
 * </ul>
 */
@EnabledIfSystemProperty(named = "fisca.pdfmaker.corpusDir", matches = ".+")
class LongRunPerformanceReportTest {

    private static final int HEAP_MB = 512;
    private static final int THREADS = 4;
    private static final int DEFAULT_SOAK_ROUNDS = 150;
    private static final int WINDOW = 10;
    /** Retained heap growth over the soak that counts as a leak. */
    private static final double LEAK_MB = 16;
    private static final int LATENCY_ROUNDS = 3;
    private static final int[] PARALLELISM = {1, THREADS};

    @Test
    void reportsRetainedHeapOverALongRunAndLatencyAgainstGotenberg() throws Exception {
        Path corpus = Path.of(System.getProperty("fisca.pdfmaker.corpusDir"));
        Path work = Files.createDirectories(Path.of(System.getProperty("fisca.pdfmaker.corpusWorkDir",
                Path.of("target", "corpus-comparison").toString())));
        int soakRounds = Integer.getInteger("fisca.pdfmaker.soakRounds", DEFAULT_SOAK_ROUNDS);
        String gotenberg = System.getProperty("fisca.pdfmaker.gotenbergUrl", "");
        List<Path> files;

        try (Stream<Path> listing = Files.list(corpus)) {
            files = listing.filter(file -> {
                String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
                return (name.endsWith(".docx") || name.endsWith(".xlsx")) && !name.startsWith("~$");
            }).sorted().toList();
        }

        RenderResourceProfile.Soak soak = RenderResourceProfile.soak(HEAP_MB, files, THREADS, soakRounds);
        double growth = soak.growthMb(WINDOW);
        StringBuilder report = new StringBuilder("# Long-run performance\n\n")
                .append(files.size()).append(" documents, production renderer (bundled fonts only), Java ")
                .append(Runtime.version()).append(", ").append(Runtime.getRuntime().availableProcessors())
                .append(" logical CPUs, default GC.\n\n")
                .append("## Soak\n\n")
                .append(soakRounds).append(" rounds of the whole corpus (").append(soak.renders().renders())
                .append(" renders) on one shared renderer, ").append(THREADS).append(" renders in flight, -Xmx")
                .append(HEAP_MB).append("m (DECISION-012), after one sequential warm-up render of every file. ")
                .append("Retained heap is the heap in use after a full GC at the end of a round.\n\n")
                .append(String.format(Locale.ROOT,
                        "Wall %.0f s, %.1f renders/s, p50 %d ms, p95 %d ms, max %d ms.%n%n",
                        soak.renders().millis() / 1000.0, soak.renders().rendersPerSecond(),
                        soak.renders().p50Ms(), soak.renders().p95Ms(), soak.renders().maxMs()))
                .append(String.format(Locale.ROOT,
                        "Retained heap: median of the first %d rounds %.1f MB, of the last %d rounds %.1f MB, "
                                + "growth %+.1f MB (leak limit %.0f MB); min %.1f MB, max %.1f MB.%n%n",
                        WINDOW, soak.medianRetainedMb(0, WINDOW), WINDOW,
                        soak.medianRetainedMb(soak.retainedMb().size() - WINDOW, WINDOW), growth, LEAK_MB,
                        soak.retainedMb().stream().mapToDouble(Double::doubleValue).min().orElse(0),
                        soak.retainedMb().stream().mapToDouble(Double::doubleValue).max().orElse(0)))
                .append("| Rounds | Retained heap MB (median) |\n|---|---|\n");
        int step = Math.max(WINDOW, soakRounds / 10);

        for (int from = 0; from + WINDOW <= soakRounds; from += step) {
            report.append(String.format(Locale.ROOT, "| %d-%d | %.1f |%n", from + 1, from + WINDOW,
                    soak.medianRetainedMb(from, WINDOW)));
        }

        report.append("\n## Latency against Gotenberg\n\n")
                .append("Every document ").append(LATENCY_ROUNDS).append(" times after one untimed conversion of ")
                .append("every file. pdf-maker: child JVM at -Xmx").append(HEAP_MB)
                .append("m, latency of one render in the JVM. Gotenberg")
                .append(gotenberg.isBlank() ? " (not measured: no fisca.pdfmaker.gotenbergUrl)"
                        : " " + GotenbergBenchmark.version(URI.create(gotenberg)) + " at " + gotenberg)
                .append(": POST /forms/libreoffice/convert without option as workflow-module, latency of one ")
                .append("request including upload and download.\n\n")
                .append("| Converter | In flight | p50 ms | p95 ms | Max ms | Conversions/s |\n")
                .append("|---|---|---|---|---|---|\n");

        for (int parallelism : PARALLELISM) {
            appendLatency(report, "pdf-maker", parallelism,
                    RenderResourceProfile.fits(HEAP_MB, files, parallelism, LATENCY_ROUNDS));

            if (!gotenberg.isBlank()) {
                appendLatency(report, "Gotenberg", parallelism,
                        GotenbergBenchmark.measure(URI.create(gotenberg), files, parallelism, LATENCY_ROUNDS));
            }
        }

        System.out.println(report);
        Files.writeString(work.resolve("long-run-performance.md"), report);
        assertThat(soak.retainedMb()).hasSize(soakRounds);
        assertThat(growth).as("retained heap growth over %d rounds, MB", soakRounds).isLessThan(LEAK_MB);
    }

    private static void appendLatency(StringBuilder report, String converter, int parallelism,
                                      RenderResourceProfile.Child result) {
        report.append(String.format(Locale.ROOT, "| %s | %d | %d | %d | %d | %.1f |%n", converter, parallelism,
                result.p50Ms(), result.p95Ms(), result.maxMs(), result.rendersPerSecond()));
    }
}
