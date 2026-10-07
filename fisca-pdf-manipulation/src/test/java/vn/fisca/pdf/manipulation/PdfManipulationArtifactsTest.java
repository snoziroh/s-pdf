package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Writes representative outputs under target/generated-pdf-manipulation for manual inspection (never committed). */
class PdfManipulationArtifactsTest {

    private static final Path DIRECTORY = Path.of("target", "generated-pdf-manipulation");

    private static void write(String name, byte[] bytes) throws Exception {
        Files.createDirectories(DIRECTORY);
        Files.write(DIRECTORY.resolve(name), bytes);
    }

    @Test
    void writesRepresentativeOutputs() throws Exception {
        byte[] docx = Fixtures.office(PdfBackendType.FISCA, "docx/DOCX-BASE-001/input.docx", "a.docx");
        byte[] xlsx = Fixtures.office(PdfBackendType.FISCA, "xlsx/XLSX-BASE-001/input.xlsx", "a.xlsx");
        byte[] pptx = Fixtures.office(PdfBackendType.FISCA, "pptx/PPTX-BASE-001/input.pptx", "a.pptx");
        try (PdfReadDocument a = PdfReader.open(docx); PdfReadDocument b = PdfReader.open(xlsx);
             PdfReadDocument c = PdfReader.open(pptx)) {
            int last = b.pageCount() - 1;
            write("extract.pdf", Pdfs.run(o -> PdfManipulation.extract(b, List.of(last, 0), o)));
            List<Integer> reversed = new ArrayList<>();
            for (int i = b.pageCount() - 1; i >= 0; i--) {
                reversed.add(i);
            }
            write("reordered.pdf", Pdfs.run(o -> PdfManipulation.reorder(b, reversed, o)));
            write("duplicated.pdf", Pdfs.run(o -> PdfManipulation.duplicate(a, 0, 2, o)));
            write("merged.pdf", Pdfs.run(o -> PdfManipulation.merge(List.of(a, b, c), o)));
            PdfManipulation.splitEvery(b, 1, PdfSplitTarget.toDirectory(DIRECTORY.resolve("split")));
        }
        byte[] features = Fixtures.pdfboxFeatures(true);
        try (PdfReadDocument classic = PdfReader.open(PdfManipulationCorpusTest.classicLines());
             PdfReadDocument xrefStream = PdfReader.open(PdfManipulationCorpusTest.xrefStream());
             PdfReadDocument hybrid = PdfReader.open(PdfManipulationCorpusTest.hybrid());
             PdfReadDocument pdfbox = PdfReader.open(features)) {
            write("merge-modern.pdf",
                    Pdfs.run(o -> PdfManipulation.merge(List.of(classic, xrefStream, hybrid, pdfbox), o)));
        }
        try (PdfReadDocument incremental = PdfReader.open(PdfManipulationCorpusTest.incremental());
             PdfReadDocument classic = PdfReader.open(PdfManipulationCorpusTest.classicLines())) {
            write("merge-incremental.pdf", Pdfs.run(o -> PdfManipulation.merge(List.of(classic, incremental), o)));
        }
        assertThat(DIRECTORY.resolve("split").resolve("part-001.pdf")).exists();
        assertThat(DIRECTORY.resolve("merge-modern.pdf")).exists();
        assertThat(DIRECTORY.resolve("merge-incremental.pdf")).exists();
    }
}
