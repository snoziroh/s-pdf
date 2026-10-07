package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PdfManipulationScaleTest {

    @Test
    void fiftyDocumentsOfTwentyPagesMergeIntoOneThousand() {
        List<PdfReadDocument> documents = new ArrayList<>();
        try {
            for (int d = 0; d < 50; d++) {
                documents.add(PdfReader.open(Pdfs.pages(20, d + 1)));
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            PdfManipulationReport report = PdfManipulation.merge(documents, out);
            assertThat(report.pageCount()).isEqualTo(1000);
            List<String> contents = Pdfs.contents(out.toByteArray());
            assertThat(contents).hasSize(1000);
            assertThat(contents.get(0)).isEqualTo("0 0 m 1 10 l S");
            assertThat(contents.get(20)).isEqualTo("0 0 m 2 10 l S");
            assertThat(contents.get(999)).isEqualTo("0 0 m 50 29 l S");
        } finally {
            documents.forEach(PdfReadDocument::close);
        }
    }

    @Test
    void mergingInAChildJvmWithASmallHeapNeedsNoWholeFileBuffering(@TempDir Path directory) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-Xmx256m", "-cp", System.getProperty("java.class.path"),
                MemoryProbe.class.getName(), directory.toString()).redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
        System.out.println("[memory] " + output.trim());
        assertThat(output).contains("pages=1000");
    }
}
