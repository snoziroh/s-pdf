package vn.fisca.pdfmaker.core;

import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.ResourceException;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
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
    private static final long CHILD_TIMEOUT_SECONDS = 300;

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
        List<String> command = new ArrayList<>(List.of(
                Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Xmx" + heapMb + "m",
                "-XX:+ExitOnOutOfMemoryError",
                "-cp", System.getProperty("java.class.path"),
                RenderResourceProfile.class.getName(),
                Integer.toString(parallelism),
                Integer.toString(rounds)));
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
                return Child.parse(output);
            }

            if (process.exitValue() == EXIT_OUT_OF_MEMORY || output.contains("OutOfMemoryError")) {
                return Child.OUT_OF_MEMORY;
            }

            throw new IllegalStateException("Render profile child failed at -Xmx" + heapMb + "m:\n" + output);
        } finally {
            Files.deleteIfExists(log);
            Files.deleteIfExists(list);
        }
    }

    /**
     * Child JVM: {@code <parallelism> <rounds> <list>}, where the list file
     * names one document per line (UTF-8). After one untimed sequential
     * warm-up render of every file (JIT, font loading), every file is
     * rendered {@code rounds} times by a pool of {@code parallelism} threads,
     * so that many renders are in flight at once; prints
     * {@code renders=<n> millis=<wall> p95=<ms> max=<ms>} (latency of one
     * render, queueing excluded) and exits 0, or
     * {@value #EXIT_OUT_OF_MEMORY} on the first OutOfMemoryError.
     */
    public static void main(String[] args) throws Exception {
        int parallelism = Integer.parseInt(args[0]);
        int rounds = Integer.parseInt(args[1]);
        List<Path> files = Files.readAllLines(Path.of(args[2])).stream()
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
            }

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
        } finally {
            pool.shutdownNow();
        }

        long millis = (System.nanoTime() - start) / 1_000_000;
        latencies.sort(null);
        System.out.println("renders=" + renders + " millis=" + millis
                + " p95=" + Math.round(latencies.get((int) Math.ceil(latencies.size() * 0.95) - 1))
                + " max=" + Math.round(latencies.get(latencies.size() - 1)));
        System.exit(0);
    }

    private static RenderResult render(DocumentRenderer renderer, String name, byte[] content) throws Exception {
        return renderer.render(RenderRequest.builder(InputDocument.of(content, name)).build());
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
     * renders, their wall time, and the p95 and maximum latency of one render.
     */
    record Child(boolean fits, int renders, long millis, long p95Ms, long maxMs) {

        static final Child OUT_OF_MEMORY = new Child(false, 0, 0, 0, 0);

        static Child parse(String output) {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("renders=(\\d+) millis=(\\d+) p95=(\\d+) max=(\\d+)").matcher(output);

            if (!matcher.find()) {
                throw new IllegalStateException("Unexpected render profile output:\n" + output);
            }

            return new Child(true, Integer.parseInt(matcher.group(1)), Long.parseLong(matcher.group(2)),
                    Long.parseLong(matcher.group(3)), Long.parseLong(matcher.group(4)));
        }

        double rendersPerSecond() {
            return millis == 0 ? 0 : renders * 1000.0 / millis;
        }
    }
}
