package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.FiscaPdfMakerException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;
import vn.fisca.pdfmaker.api.exception.ResourceException;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * D21: what one render costs, to size the heap and the number of renders a
 * workflow node runs at once.
 *
 * <p>{@link #measure} runs in the calling JVM and reports wall time, CPU time
 * and bytes allocated by the rendering thread. Allocation is not the heap a
 * render needs — most of it is short-lived garbage — so {@link #minimumHeapMb}
 * finds the smallest {@code -Xmx} at which renders still succeed, by starting
 * a child JVM ({@link #main}) per candidate size that exits on the first
 * {@link OutOfMemoryError}. Both use the production renderer of
 * DECISION-011 (bundled fonts only).</p>
 */
final class RenderResourceProfile {

    static final int EXIT_OUT_OF_MEMORY = 3;
    static final int EXIT_FAILED = 4;
    private static final long CHILD_TIMEOUT_SECONDS = 1800;
    private static final String SOAK = "soak";
    private static final String OUTCOMES = "outcomes";

    private RenderResourceProfile() {
    }

    /** The renderer workflow-module runs in production (DECISION-011). */
    static DocumentRenderer productionRenderer() throws ResourceException {
        return FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();
    }

    /** The RenderOptions workflow-module passes on every render in production (DECISION-012..014). */
    static RenderOptions productionOptions() {
        return RenderOptions.builder()
                .timeout(Duration.ofSeconds(60))
                .maxInputBytes(15L * 1024 * 1024)
                .maxXmlBytes(2L * 1024 * 1024)
                .maxPages(300)
                .maxOutputBytes(100L * 1024 * 1024)
                .build();
    }

    /**
     * Median cost of rendering one document, after warm-up renders.
     */
    static Cost measure(DocumentRenderer renderer, String name, byte[] content, int warmups, int runs)
            throws Exception {
        com.sun.management.ThreadMXBean threads =
                (com.sun.management.ThreadMXBean) ManagementFactory.getThreadMXBean();
        long thread = Thread.currentThread().threadId();
        double[] wall = new double[runs];
        double[] cpu = new double[runs];
        double[] allocated = new double[runs];
        RenderResult result = null;

        for (int run = -warmups; run < runs; run++) {
            long allocatedBefore = threads.getThreadAllocatedBytes(thread);
            long cpuBefore = threads.getCurrentThreadCpuTime();
            long wallBefore = System.nanoTime();
            result = render(renderer, name, content);

            if (run >= 0) {
                wall[run] = (System.nanoTime() - wallBefore) / 1e6;
                cpu[run] = (threads.getCurrentThreadCpuTime() - cpuBefore) / 1e6;
                allocated[run] = (threads.getThreadAllocatedBytes(thread) - allocatedBefore) / 1048576.0;
            }
        }

        return new Cost(name, content.length, result.metadata().pageCount(), result.output().length,
                median(wall), median(cpu), median(allocated));
    }

    /**
     * Smallest heap, in steps of {@code stepMb} between {@code lowMb} and
     * {@code highMb}, at which {@code parallelism} threads render the files
     * {@code rounds} times each without running out of memory; -1 when even
     * {@code highMb} is not enough.
     */
    static int minimumHeapMb(List<Path> files, int parallelism, int rounds, int lowMb, int highMb, int stepMb)
            throws IOException, InterruptedException {
        if (!fits(highMb, files, parallelism, rounds).fits()) {
            return -1;
        }

        int low = lowMb;
        int high = highMb;

        // Invariant: high fits; low - stepMb is not known to fit.
        while (high - low >= stepMb) {
            int middle = low + ((high - low) / stepMb / 2) * stepMb;

            if (fits(middle, files, parallelism, rounds).fits()) {
                high = middle;
            } else {
                low = middle + stepMb;
            }
        }

        return high;
    }

    /** Runs the renders in a child JVM limited to {@code heapMb}. */
    static Child fits(int heapMb, List<Path> files, int parallelism, int rounds)
            throws IOException, InterruptedException {
        String output = runChild(heapMb, files, List.of(Integer.toString(parallelism), Integer.toString(rounds)));

        return output == null ? Child.OUT_OF_MEMORY : Child.parse(output);
    }

    /**
     * D23: renders the files {@code rounds} times on one shared renderer in a
     * child JVM limited to {@code heapMb}, with {@code parallelism} renders in
     * flight, and records the heap still in use after a full GC at the end of
     * every round. A renderer that keeps something per render grows that
     * retained heap round after round, and runs out of memory in the end.
     *
     * @throws IllegalStateException when the child runs out of memory
     */
    static Soak soak(int heapMb, List<Path> files, int parallelism, int rounds)
            throws IOException, InterruptedException {
        String output = runChild(heapMb, files,
                List.of(SOAK, Integer.toString(parallelism), Integer.toString(rounds)));

        if (output == null) {
            throw new IllegalStateException("Soak of " + rounds + " rounds ran out of memory at -Xmx" + heapMb + "m");
        }

        return Soak.parse(output);
    }

    /**
     * D22: renders every file with {@link #productionOptions()} in a child
     * JVM limited to {@code heapMb}, {@code parallelism} copies of the same
     * file at once and one file after another, and reports how each ended:
     * page count, or the library exception the workflow would map to an HTTP
     * status. Anything else - an Error, a RuntimeException that is not the
     * library's - fails the child.
     *
     * @throws IllegalStateException when the child runs out of memory or a render fails outside the library contract
     */
    static List<Outcome> outcomes(int heapMb, List<Path> files, int parallelism)
            throws IOException, InterruptedException {
        ChildRun run = startChild(heapMb, files, List.of(OUTCOMES, Integer.toString(parallelism)));

        if (run.outOfMemory()) {
            throw new IllegalStateException("Production renders ran out of memory at -Xmx" + heapMb + "m:\n"
                    + run.output());
        }

        return Outcome.parse(run.output());
    }

    /** Output of the child JVM, or null when it ran out of memory. */
    private static String runChild(int heapMb, List<Path> files, List<String> arguments)
            throws IOException, InterruptedException {
        ChildRun run = startChild(heapMb, files, arguments);

        return run.outOfMemory() ? null : run.output();
    }

    private record ChildRun(String output, boolean outOfMemory) {
    }

    private static ChildRun startChild(int heapMb, List<Path> files, List<String> arguments)
            throws IOException, InterruptedException {
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx" + heapMb + "m",
                "-XX:+ExitOnOutOfMemoryError",
                "-cp", System.getProperty("java.class.path"),
                RenderResourceProfile.class.getName()));
        command.addAll(arguments);
        // Windows mangles non-ASCII command-line arguments, so the file list goes through a UTF-8 file.
        Path list = Files.createTempFile("render-profile", ".files");
        Files.write(list, files.stream().map(file -> file.toAbsolutePath().toString()).toList());
        command.add(list.toString());
        Path log = Files.createTempFile("render-profile", ".log");

        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).redirectOutput(log.toFile()).start();

            if (!process.waitFor(CHILD_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                process.destroyForcibly().waitFor();
                throw new IllegalStateException("Render profile child timed out at -Xmx" + heapMb + "m");
            }

            String output = Files.readString(log);

            if (process.exitValue() == 0) {
                return new ChildRun(output, false);
            }

            if (process.exitValue() == EXIT_OUT_OF_MEMORY || output.contains("OutOfMemoryError")) {
                return new ChildRun(output, true);
            }

            throw new IllegalStateException("Render profile child failed at -Xmx" + heapMb + "m:\n" + output);
        } finally {
            Files.deleteIfExists(log);
            Files.deleteIfExists(list);
        }
    }

    /**
     * Child JVM: {@code [soak] <parallelism> <rounds> <list>}, where the list
     * file names one document per line (UTF-8). After one untimed sequential
     * warm-up render of every file (JIT, font loading), every file is
     * rendered {@code rounds} times by a pool of {@code parallelism} threads,
     * so that many renders are in flight at once; prints
     * {@code renders=<n> millis=<wall> p50=<ms> p95=<ms> max=<ms>} (latency of
     * one render, queueing excluded) and exits 0, or
     * {@value #EXIT_OUT_OF_MEMORY} on the first OutOfMemoryError. With
     * {@code soak}, rounds run one after another and each ends with a full GC
     * and a {@code round=<r> retainedKb=<kb>} line.
     */
    public static void main(String[] args) throws Exception {
        if (args[0].equals(OUTCOMES)) {
            outcomesChild(Integer.parseInt(args[1]), Path.of(args[2]));
            return;
        }

        boolean soak = args[0].equals(SOAK);
        int argument = soak ? 1 : 0;
        int parallelism = Integer.parseInt(args[argument]);
        int rounds = Integer.parseInt(args[argument + 1]);
        List<Path> files = Files.readAllLines(Path.of(args[argument + 2])).stream()
                .filter(line -> !line.isBlank())
                .map(Path::of)
                .toList();
        List<byte[]> contents = new ArrayList<>();

        for (Path file : files) {
            contents.add(Files.readAllBytes(file));
        }

        DocumentRenderer renderer = productionRenderer();

        try {
            for (int index = 0; index < files.size(); index++) {
                render(renderer, files.get(index).getFileName().toString(), contents.get(index));
            }
        } catch (OutOfMemoryError failure) {
            System.out.println("OutOfMemoryError");
            System.exit(EXIT_OUT_OF_MEMORY);
        }

        ExecutorService pool = Executors.newFixedThreadPool(parallelism);
        long start = System.nanoTime();
        int renders = 0;
        List<Double> latencies = new ArrayList<>();

        try {
            List<Future<Double>> running = new ArrayList<>();

            for (int round = 0; round < rounds; round++) {
                for (int index = 0; index < files.size(); index++) {
                    String name = files.get(index).getFileName().toString();
                    byte[] content = contents.get(index);
                    running.add(pool.submit(() -> {
                        long before = System.nanoTime();
                        render(renderer, name, content);
                        return (System.nanoTime() - before) / 1e6;
                    }));
                    renders++;
                }

                if (soak) {
                    collect(running, latencies);
                    running.clear();
                    System.out.println("round=" + round + " retainedKb=" + retainedHeapBytes() / 1024);
                }
            }

            collect(running, latencies);
        } finally {
            pool.shutdownNow();
        }

        long millis = (System.nanoTime() - start) / 1_000_000;
        latencies.sort(null);
        System.out.println("renders=" + renders + " millis=" + millis
                + " p50=" + Math.round(percentile(latencies, 0.50))
                + " p95=" + Math.round(percentile(latencies, 0.95))
                + " max=" + Math.round(latencies.get(latencies.size() - 1)));
        System.exit(0);
    }

    /**
     * Child JVM of {@link #outcomes}: prints
     * {@code file=<index> outcome=<outcome> maxMs=<ms> retainedKb=<kb>} per
     * file, the outcome being {@code pages:<n>} or the exception's simple
     * class name (with {@code :<limit>} for a limit), distinct outcomes of
     * the concurrent copies joined by {@code |}.
     */
    private static void outcomesChild(int parallelism, Path list) throws Exception {
        List<Path> files = Files.readAllLines(list).stream().filter(line -> !line.isBlank()).map(Path::of).toList();
        DocumentRenderer renderer = productionRenderer();
        ExecutorService pool = Executors.newFixedThreadPool(parallelism);

        try {
            for (int index = 0; index < files.size(); index++) {
                String name = files.get(index).getFileName().toString();
                byte[] content = Files.readAllBytes(files.get(index));
                List<Future<String[]>> running = new ArrayList<>();
                System.out.println("file=" + index + " started " + name);

                for (int copy = 0; copy < parallelism; copy++) {
                    running.add(pool.submit(() -> {
                        long before = System.nanoTime();
                        String outcome = outcome(renderer, name, content);
                        return new String[]{outcome, Long.toString((System.nanoTime() - before) / 1_000_000)};
                    }));
                }

                java.util.Set<String> seen = new java.util.TreeSet<>();
                long maxMs = 0;

                for (Future<String[]> render : running) {
                    try {
                        String[] result = render.get();
                        seen.add(result[0]);
                        maxMs = Math.max(maxMs, Long.parseLong(result[1]));
                    } catch (java.util.concurrent.ExecutionException failure) {
                        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                            if (cause instanceof OutOfMemoryError) {
                                System.out.println("OutOfMemoryError");
                                System.exit(EXIT_OUT_OF_MEMORY);
                            }
                        }

                        System.out.println("file=" + index + " failed:");
                        failure.printStackTrace(System.out);
                        System.exit(EXIT_FAILED);
                    }
                }

                System.out.println("file=" + index + " outcome=" + String.join("|", seen) + " maxMs=" + maxMs
                        + " retainedKb=" + retainedHeapBytes() / 1024);
            }
        } finally {
            pool.shutdownNow();
        }

        System.exit(0);
    }

    /** Page count, or the library exception a render ended with; anything else propagates. */
    private static String outcome(DocumentRenderer renderer, String name, byte[] content) throws Exception {
        try {
            RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(content, name))
                    .options(productionOptions())
                    .build());
            return "pages:" + result.metadata().pageCount();
        } catch (RenderLimitExceededException exceeded) {
            return exceeded.getClass().getSimpleName() + ":" + exceeded.limit();
        } catch (FiscaPdfMakerException failure) {
            return failure.getClass().getSimpleName();
        }
    }

    /** Waits for the renders; exits the child on the first failure. */
    private static void collect(List<Future<Double>> running, List<Double> latencies) throws InterruptedException {
        for (Future<Double> render : running) {
            try {
                latencies.add(render.get());
            } catch (java.util.concurrent.ExecutionException failure) {
                for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
                    if (cause instanceof OutOfMemoryError) {
                        System.out.println("OutOfMemoryError");
                        System.exit(EXIT_OUT_OF_MEMORY);
                    }
                }

                failure.printStackTrace(System.out);
                System.exit(EXIT_FAILED);
            }
        }
    }

    /** Heap in use after a full collection; the second GC catches what the first one only queued for cleaning. */
    private static long retainedHeapBytes() {
        System.gc();
        System.gc();

        return ManagementFactory.getMemoryMXBean().getHeapMemoryUsage().getUsed();
    }

    private static RenderResult render(DocumentRenderer renderer, String name, byte[] content) throws Exception {
        return renderer.render(RenderRequest.builder(InputDocument.of(content, name)).build());
    }

    /** Nearest-rank percentile of sorted values. */
    static double percentile(List<Double> sorted, double fraction) {
        return sorted.get(Math.max(0, (int) Math.ceil(sorted.size() * fraction) - 1));
    }

    private static double median(double[] values) {
        double[] sorted = values.clone();
        Arrays.sort(sorted);

        return sorted.length % 2 == 1
                ? sorted[sorted.length / 2]
                : (sorted[sorted.length / 2 - 1] + sorted[sorted.length / 2]) / 2;
    }

    /**
     * @param wallMs median wall time of one render
     * @param cpuMs median CPU time of the rendering thread
     * @param allocatedMb median bytes allocated by the rendering thread
     */
    record Cost(String name, long inputBytes, int pages, long outputBytes, double wallMs, double cpuMs,
                double allocatedMb) {
    }

    /**
     * Result of one child JVM: whether it fit and, when it did, its timed
     * renders, their wall time, and the p50, p95 and maximum latency of one render.
     */
    record Child(boolean fits, int renders, long millis, long p50Ms, long p95Ms, long maxMs) {

        static final Child OUT_OF_MEMORY = new Child(false, 0, 0, 0, 0, 0);

        static Child parse(String output) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("renders=(\\d+) millis=(\\d+) p50=(\\d+) p95=(\\d+) max=(\\d+)").matcher(output);

            if (!matcher.find()) {
                throw new IllegalStateException("Unexpected render profile output:\n" + output);
            }

            return new Child(true, Integer.parseInt(matcher.group(1)), Long.parseLong(matcher.group(2)),
                    Long.parseLong(matcher.group(3)), Long.parseLong(matcher.group(4)),
                    Long.parseLong(matcher.group(5)));
        }

        double rendersPerSecond() {
            return millis == 0 ? 0 : renders * 1000.0 / millis;
        }
    }

    /**
     * How one file of {@link #outcomes} ended: {@code pages:<n>} or the
     * library exception, the slowest of its concurrent renders, and the heap
     * still in use after a full GC once they finished.
     */
    record Outcome(String outcome, long maxMs, double retainedMb) {

        static List<Outcome> parse(String output) {
            List<Outcome> outcomes = new ArrayList<>();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("file=\\d+ outcome=(\\S+) maxMs=(\\d+) retainedKb=(\\d+)").matcher(output);

            while (matcher.find()) {
                outcomes.add(new Outcome(matcher.group(1), Long.parseLong(matcher.group(2)),
                        Long.parseLong(matcher.group(3)) / 1024.0));
            }

            return outcomes;
        }
    }

    /**
     * Result of a {@link #soak}: the renders and their latency, and the heap
     * still in use after a full GC at the end of every round.
     */
    record Soak(Child renders, List<Double> retainedMb) {

        static Soak parse(String output) {
            List<Double> retained = new ArrayList<>();
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("round=\\d+ retainedKb=(\\d+)").matcher(output);

            while (matcher.find()) {
                retained.add(Long.parseLong(matcher.group(1)) / 1024.0);
            }

            return new Soak(Child.parse(output), retained);
        }

        /** Median retained heap of {@code count} rounds starting at {@code from}. */
        double medianRetainedMb(int from, int count) {
            return median(retainedMb.subList(from, from + count).stream().mapToDouble(Double::doubleValue).toArray());
        }

        /**
         * Growth of the retained heap over the run: median of the last
         * {@code window} rounds minus median of the first {@code window}.
         */
        double growthMb(int window) {
            return medianRetainedMb(retainedMb.size() - window, window) - medianRetainedMb(0, window);
        }
    }
}
