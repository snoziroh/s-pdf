package vn.fisca.pdfmaker.fiscaonly;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Durability of the default (FISCA) backend: repeated conversions, mixed-format concurrency on one shared renderer, and
 * a bounded-heap child JVM. Sizes are a smoke load that fits CI; raise them for a soak run with
 * {@code -Dfisca.load.iterations=N} (see docs/ENGINEERING_NOTES.md).
 */
class FiscaLoadTest {

    static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    static final List<String> WORKLOAD = List.of(
            "docx/DOCX-BASE-001/input.docx",
            "xlsx/XLSX-BASE-001/input.xlsx",
            "pptx/PPTX-BASE-001/input.pptx",
            "docx/DOCX-TPL-001/input.docx",
            "xlsx/XLSX-TPL-001/input.xlsx");

    private static final int ITERATIONS = Integer.getInteger("fisca.load.iterations", 20);

    private static DocumentRenderer renderer;
    /** Page count and output of each workload file from one conversion made before any load. */
    private static final Map<String, RenderResult> REFERENCE = new ConcurrentHashMap<>();

    @BeforeAll
    static void convertEveryFileOnce() throws Exception {
        renderer = FiscaPdfMaker.builder().systemFonts(false).downloadFonts(false).build();
        for (String file : WORKLOAD) {
            REFERENCE.put(file, convert(renderer, file));
        }
    }

    @Test
    void repeatedConversionIsStableAndDeterministic() throws Exception {
        for (int round = 0; round < ITERATIONS; round++) {
            for (String file : WORKLOAD) {
                assertSameAsReference(file, convert(renderer, file));
            }
        }
    }

    @Test
    void mixedFormatsConvertConcurrentlyOnOneSharedRenderer() throws Exception {
        int threads = 8;
        int jobs = threads * Math.max(ITERATIONS, 8);
        ExecutorService pool = Executors.newFixedThreadPool(threads);

        try {
            List<Future<?>> results = new ArrayList<>();
            for (int job = 0; job < jobs; job++) {
                String file = WORKLOAD.get(job % WORKLOAD.size());
                results.add(pool.submit(() -> {
                    assertSameAsReference(file, convert(renderer, file));
                    return null;
                }));
            }
            for (Future<?> result : results) {
                result.get(5, TimeUnit.MINUTES);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** A leak or unbounded cache shows as an OutOfMemoryError in a heap far smaller than the workload would need. */
    @Test
    void repeatedConversionRunsInABoundedHeapWithoutRetainingDocuments() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java");
        Process process = new ProcessBuilder(java.toString(), "-Xmx192m", "-Dfisca.pdfmaker.fonts.download=false",
                "-cp", System.getProperty("java.class.path"), LoadMain.class.getName(),
                String.valueOf(Math.max(ITERATIONS * 4, 60)))
                .redirectErrorStream(true).start();
        List<String> lines = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                lines.add(line);
            }
        }

        assertThat(process.waitFor()).as(String.join("\n", lines)).isZero();
        String summary = lines.stream().filter(line -> line.startsWith("HEAP ")).findFirst().orElseThrow();
        long[] heap = Arrays.stream(summary.substring(5).split(" ")).mapToLong(Long::parseLong).toArray();
        long early = heap[0];
        long late = heap[1];

        // Live heap after a full GC early in the run versus at its end: documents must not accumulate.
        assertThat(late).as("live heap bytes after GC, early=" + early + " late=" + late)
                .isLessThan(early + 48L * 1024 * 1024);
    }

    static RenderResult convert(DocumentRenderer renderer, String file) throws Exception {
        Path path = CORPUS.resolve(file);

        return renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(path), path.getFileName().toString())).build());
    }

    private static void assertSameAsReference(String file, RenderResult result) {
        RenderResult reference = REFERENCE.get(file);

        assertThat(result.metadata().pageCount()).as(file).isEqualTo(reference.metadata().pageCount());
        assertThat(result.warnings().size()).as(file + " warnings").isEqualTo(reference.warnings().size());
        assertThat(withoutTrailerId(result.output())).as(file + " output").isEqualTo(withoutTrailerId(reference.output()));
    }

    /** The trailer /ID may differ between saves; everything else must match. */
    private static String withoutTrailerId(byte[] pdf) {
        return new String(pdf, StandardCharsets.ISO_8859_1).replaceAll("/ID\\s*\\[[^\\]]*\\]", "/ID[]");
    }
}
