package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.RenderException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException.Limit;
import vn.fisca.pdfmaker.api.exception.RenderTimeoutException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Limits and the timeout in RenderOptions let a host application render
 * untrusted documents in its own JVM: each violation aborts with a typed
 * exception and never returns a partial PDF.
 */
class RenderSafetyLimitsE2eTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    private static final String DOCX = "docx/DOCX-BASE-001/input.docx";
    private static final String XLSX = "xlsx/XLSX-BASE-001/input.xlsx";
    private static final String PPTX = "pptx/PPTX-BASE-001/input.pptx";

    private final DocumentRenderer renderer = newRenderer();

    @AfterEach
    void clearInterrupt() {
        Thread.interrupted();
    }

    @ParameterizedTest
    @ValueSource(strings = {DOCX, XLSX, PPTX})
    void stopsAsSoonAsPageLimitIsExceeded(String fixture) throws Exception {
        assertLimit(fixture, RenderOptions.builder().maxPages(2), Limit.PAGES)
                .hasMessageContaining("more than 2 pages");

        RenderResult allowed = render(fixture, RenderOptions.builder().maxPages(3));
        assertThat(allowed.metadata().pageCount()).isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {DOCX, XLSX, PPTX})
    void rejectsOutputLargerThanLimit(String fixture) throws Exception {
        long size = render(fixture, RenderOptions.builder()).outputSize();

        assertLimit(fixture, RenderOptions.builder().maxOutputBytes(size / 2), Limit.OUTPUT_BYTES);

        RenderResult exact = render(fixture, RenderOptions.builder().maxOutputBytes(size));
        try (PDDocument pdf = Loader.loadPDF(exact.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);
        }
    }

    @Test
    void enforcesInputAndPackageLimitsBeforeParsing() throws Exception {
        long inputSize = Files.size(CORPUS.resolve(DOCX));

        assertLimit(DOCX, RenderOptions.builder().maxInputBytes(inputSize - 1), Limit.INPUT_BYTES);
        assertLimit(DOCX, RenderOptions.builder().maxPackageEntries(3), Limit.PACKAGE_ENTRIES);
        assertLimit(DOCX, RenderOptions.builder().maxUncompressedBytes(1_000), Limit.UNCOMPRESSED_BYTES);

        assertThat(render(DOCX, RenderOptions.builder().maxInputBytes(inputSize)).metadata().pageCount())
                .isEqualTo(3);
    }

    @ParameterizedTest
    @ValueSource(strings = {DOCX, XLSX, PPTX})
    void timesOutWithoutReturningOutput(String fixture) {
        assertThatThrownBy(() -> render(fixture, RenderOptions.builder().timeout(Duration.ofNanos(1))))
                .isInstanceOf(RenderTimeoutException.class)
                .hasMessageContaining("timeout");
    }

    @Test
    void interruptedThreadStopsRenderingAndKeepsInterruptStatus() {
        Thread.currentThread().interrupt();

        assertThatThrownBy(() -> render(DOCX, RenderOptions.builder()))
                .isExactlyInstanceOf(RenderException.class)
                .hasMessageContaining("interrupted");
        assertThat(Thread.currentThread().isInterrupted()).isTrue();
    }

    @Test
    void cancellingFutureStopsLongRender() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        CountDownLatch started = new CountDownLatch(1);

        try {
            Future<Throwable> running = executor.submit(() -> {
                started.countDown();

                try {
                    for (int attempt = 0; attempt < 10_000; attempt++) {
                        render(DOCX, RenderOptions.builder());
                    }
                    return null;
                } catch (Exception failure) {
                    return failure;
                }
            });

            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            executor.shutdownNow();

            assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
            assertThat(running.get())
                    .isExactlyInstanceOf(RenderException.class)
                    .hasMessageContaining("interrupted");
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void failedRenderDoesNotLeakLimitsIntoNextRenderOnSameThread() throws Exception {
        assertLimit(DOCX, RenderOptions.builder().maxPages(1), Limit.PAGES);

        assertThat(render(DOCX, RenderOptions.builder()).metadata().pageCount()).isEqualTo(3);
    }

    @Test
    void rejectsNonPositiveOptionValues() {
        assertThatThrownBy(() -> RenderOptions.builder().timeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RenderOptions.builder().maxPages(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> RenderOptions.builder().maxOutputBytes(-1))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private org.assertj.core.api.AbstractThrowableAssert<?, ? extends Throwable> assertLimit(
            String fixture,
            RenderOptions.Builder options,
            Limit limit
    ) {
        return assertThatThrownBy(() -> render(fixture, options))
                .isInstanceOfSatisfying(
                        RenderLimitExceededException.class,
                        exception -> assertThat(exception.limit()).isEqualTo(limit)
                );
    }

    private RenderResult render(String fixture, RenderOptions.Builder options) throws Exception {
        byte[] source = Files.readAllBytes(CORPUS.resolve(fixture));

        return renderer.render(RenderRequest.builder(InputDocument.of(source, fixture))
                .options(options.build())
                .build());
    }

    private static DocumentRenderer newRenderer() {
        try {
            return new DefaultDocumentRenderer(
                    NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts")),
                    OoxmlPackageGuard.DEFAULT_LIMITS
            );
        } catch (java.io.IOException exception) {
            throw new IllegalStateException(exception);
        }
    }
}
