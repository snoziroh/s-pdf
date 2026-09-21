package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D23 and D25: workflow-module shares one renderer between request threads,
 * and a signature slot placed on today's preview must still fit the document
 * rendered at signing time. Every template rendered concurrently from many
 * threads, over and over, must give exactly the placeholder boxes of a
 * single-threaded render, with fonts that never depend on the machine.
 */
class ConcurrentRenderingE2eTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    private static final String[] TEMPLATES = {
            "docx/DOCX-TPL-001/input.docx", "docx/DOCX-TPL-002/input.docx", "docx/DOCX-TPL-003/input.docx",
            "docx/DOCX-TPL-004/input.docx", "docx/DOCX-TPL-005/input.docx",
            "xlsx/XLSX-TPL-001/input.xlsx", "xlsx/XLSX-TPL-002/input.xlsx"
    };

    @Test
    @Timeout(value = 5, unit = TimeUnit.MINUTES)
    void sharedRendererGivesIdenticalPlaceholdersAcrossThreadsAndRuns() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();
        Map<String, byte[]> inputs = new LinkedHashMap<>();
        Map<String, List<PlaceholderBoxes.Box>> expected = new LinkedHashMap<>();

        for (String template : TEMPLATES) {
            byte[] content = Files.readAllBytes(CORPUS.resolve(template));
            inputs.put(template, content);
            expected.put(template, boxes(renderer, template, content));
        }

        ExecutorService pool = Executors.newFixedThreadPool(8);

        try {
            List<Future<Void>> runs = new ArrayList<>();

            for (int round = 0; round < 4; round++) {
                for (Map.Entry<String, byte[]> input : inputs.entrySet()) {
                    runs.add(pool.submit(() -> {
                        assertThat(boxes(renderer, input.getKey(), input.getValue()))
                                .as(input.getKey())
                                .isEqualTo(expected.get(input.getKey()));
                        return null;
                    }));
                }
            }

            for (Future<Void> run : runs) {
                run.get(4, TimeUnit.MINUTES);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static List<PlaceholderBoxes.Box> boxes(DocumentRenderer renderer, String name, byte[] content)
            throws Exception {
        byte[] pdf = renderer.render(RenderRequest.builder(
                InputDocument.of(content, Path.of(name).getFileName().toString())).build()).output();
        return PlaceholderBoxes.read(pdf);
    }
}
