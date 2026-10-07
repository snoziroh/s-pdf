package vn.fisca.pdf.reader;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/** Distinct documents are independent: many threads, each with its own PdfReadDocument, may read at once. */
class PdfReaderConcurrencyTest {

    @Test
    @Timeout(120)
    void manyThreadsReadDifferentDocumentsConcurrently(@TempDir Path dir) throws Exception {
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            TestPdf pdf = TestPdf.pages(5 + i);
            byte[] bytes = i % 2 == 0 ? pdf.classic("/Root 1 0 R") : pdf.xrefStream(1, true, 1, 2, 3);
            Path file = dir.resolve("doc" + i + ".pdf");
            Files.write(file, bytes);
            files.add(file);
        }
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            for (int thread = 0; thread < 16; thread++) {
                int seed = thread;
                Callable<Integer> task = () -> {
                    int checked = 0;
                    for (int round = 0; round < 60; round++) {
                        int which = (seed + round) % files.size();
                        try (PdfReadDocument document = PdfReader.open(files.get(which))) {
                            assertThat(document.pageCount()).isEqualTo(5 + which);
                            for (PdfPageView page : document.pages()) {
                                byte[] decoded = document.decode(page.contentStreams().get(0));
                                assertThat(new String(decoded, StandardCharsets.ISO_8859_1)).startsWith("0 0 m ");
                                assertThat(page.mediaBox().width()).isEqualTo(200);
                            }
                            checked++;
                        }
                    }
                    return checked;
                };
                results.add(pool.submit(task));
            }
            for (Future<Integer> result : results) {
                assertThat(result.get()).isEqualTo(60);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void sourceIsClosedEvenWhenOpeningFails(@TempDir Path dir) throws IOException {
        Path file = dir.resolve("broken.pdf");
        Files.writeString(file, "%PDF-1.7\nthis is broken\n");
        for (int i = 0; i < 50; i++) {
            try {
                PdfReader.open(file);
            } catch (PdfReadException expected) {
                // the file handle must have been released: deleting a file that is still open fails on Windows
            }
        }
        Files.delete(file);
        assertThat(file).doesNotExist();
    }
}
