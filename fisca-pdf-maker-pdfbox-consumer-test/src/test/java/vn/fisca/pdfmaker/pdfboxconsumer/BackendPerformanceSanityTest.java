package vn.fisca.pdfmaker.pdfboxconsumer;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sanity, not a benchmark: the default FISCA backend against the PDFBOX backend on the same files. It only catches a
 * catastrophic regression (several times slower or larger) and prints the figures for the phase report.
 */
class BackendPerformanceSanityTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    private static final List<String> WORKLOAD = List.of(
            "docx/DOCX-BASE-001/input.docx",
            "xlsx/XLSX-BASE-001/input.xlsx",
            "pptx/PPTX-BASE-001/input.pptx",
            "docx/DOCX-TPL-001/input.docx",
            "xlsx/XLSX-TPL-001/input.xlsx");
    private static final int ROUNDS = 8;

    @Test
    void fiscaIsNotCatastrophicallySlowerOrLargerThanPdfbox() throws Exception {
        Result pdfbox = measure(PdfBackendType.PDFBOX);
        Result fisca = measure(PdfBackendType.FISCA);

        System.out.printf("PERF pdfbox: %d ms, %d bytes | fisca: %d ms, %d bytes (%d conversions each)%n",
                pdfbox.millis, pdfbox.bytes, fisca.millis, fisca.bytes, ROUNDS * WORKLOAD.size());
        assertThat(fisca.millis).isLessThan(pdfbox.millis * 5 + 2000);
        assertThat(fisca.bytes).isLessThan(pdfbox.bytes * 4);
    }

    private static Result measure(PdfBackendType backend) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(backend).systemFonts(false).downloadFonts(false)
                .build();
        long bytes = 0;

        for (String file : WORKLOAD) {
            bytes += convert(renderer, file); // warm-up, and the output size of one pass
        }

        long start = System.nanoTime();
        for (int round = 0; round < ROUNDS; round++) {
            for (String file : WORKLOAD) {
                convert(renderer, file);
            }
        }

        return new Result((System.nanoTime() - start) / 1_000_000, bytes);
    }

    private static int convert(DocumentRenderer renderer, String file) throws Exception {
        Path path = CORPUS.resolve(file);

        return renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(path), path.getFileName().toString())).build()).output().length;
    }

    private record Result(long millis, long bytes) {
    }
}
