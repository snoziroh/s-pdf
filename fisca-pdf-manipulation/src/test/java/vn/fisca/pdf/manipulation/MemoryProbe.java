package vn.fisca.pdf.manipulation;

import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryPoolMXBean;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/** Run in a child JVM with a small heap: merges 50 files of 20 pages (about 64 MiB of page content) into one file. */
public final class MemoryProbe {

    private MemoryProbe() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]);
        int files = 50;
        int pages = 20;
        Random random = new Random(42);
        List<Path> inputs = new ArrayList<>();
        for (int f = 0; f < files; f++) {
            TestPdf pdf = TestPdf.create();
            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < pages; i++) {
                int page = 3 + 2 * i;
                kids.append(page).append(" 0 R ");
                pdf.obj(page, "<< /Type /Page /Parent 2 0 R /Contents " + (page + 1) + " 0 R >>");
                byte[] content = new byte[64 * 1024];
                random.nextBytes(content);
                pdf.stream(page + 1, "", content);
            }
            pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
            pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count " + pages + " /MediaBox [0 0 200 300] >>");
            Path file = directory.resolve("in-" + f + ".pdf");
            Files.write(file, pdf.classic("/Root 1 0 R"));
            inputs.add(file);
        }
        List<PdfReadDocument> documents = new ArrayList<>();
        for (Path input : inputs) {
            documents.add(PdfReader.open(input));
        }
        Path output = directory.resolve("merged.pdf");
        PdfManipulationReport report;
        try (var out = Files.newOutputStream(output)) {
            report = PdfManipulation.merge(documents, out);
        }
        documents.forEach(PdfReadDocument::close);
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                peak += pool.getPeakUsage().getUsed();
            }
        }
        System.out.println("pages=" + report.pageCount() + " bytes=" + Files.size(output)
                + " peakHeapMB=" + (peak >> 20) + " maxHeapMB=" + (Runtime.getRuntime().maxMemory() >> 20));
    }
}
