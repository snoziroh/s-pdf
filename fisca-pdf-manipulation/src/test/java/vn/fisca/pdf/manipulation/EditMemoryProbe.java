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

/**
 * Run in a child JVM with a small heap: 50 files x 20 pages (4 KiB of content per page) are merged to one file, which is
 * then opened for editing and gets a Unicode page number and a transparent watermark on all 1000 pages.
 */
public final class EditMemoryProbe {

    private EditMemoryProbe() {
    }

    public static void main(String[] args) throws Exception {
        Path directory = Path.of(args[0]);
        byte[] fontBytes = Files.readAllBytes(Path.of(args[1]));
        Random random = new Random(7);
        List<PdfReadDocument> documents = new ArrayList<>();
        for (int f = 0; f < 50; f++) {
            TestPdf pdf = TestPdf.create();
            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < 20; i++) {
                int page = 3 + 2 * i;
                kids.append(page).append(" 0 R ");
                pdf.obj(page, "<< /Type /Page /Parent 2 0 R /Contents " + (page + 1) + " 0 R >>");
                byte[] content = new byte[4096];
                random.nextBytes(content);
                pdf.stream(page + 1, "", content);
            }
            pdf.obj(1, "<< /Type /Catalog /Pages 2 0 R >>");
            pdf.obj(2, "<< /Type /Pages /Kids [" + kids + "] /Count 20 /MediaBox [0 0 595 842] >>");
            documents.add(PdfReader.open(pdf.classic("/Root 1 0 R")));
        }
        Path merged = directory.resolve("merged.pdf");
        try (var out = Files.newOutputStream(merged)) {
            PdfManipulation.merge(documents, out);
        }
        documents.forEach(PdfReadDocument::close);

        long start = System.nanoTime();
        Path edited = directory.resolve("edited.pdf");
        PdfManipulationReport report;
        try (PdfReadDocument document = PdfReader.open(merged); var out = Files.newOutputStream(edited)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfOverlayFont font = PdfOverlayFont.trueType(fontBytes);
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(font, 10))
                    .withFormat(PdfPageNumberFormat.pattern("Trang {page} / {total}", 1)));
            PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(font, 60), 0.2));
            report = output.write(out);
        }
        long peak = 0;
        for (MemoryPoolMXBean pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() == MemoryType.HEAP) {
                peak += pool.getPeakUsage().getUsed();
            }
        }
        System.out.println("pages=" + report.pageCount() + " bytes=" + Files.size(edited) + " editMs="
                + (System.nanoTime() - start) / 1_000_000 + " peakHeapMB=" + (peak >> 20) + " maxHeapMB="
                + (Runtime.getRuntime().maxMemory() >> 20));
    }
}
