package vn.fisca.pdfmaker.pdfboxconsumer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.fisca.pdf.backend.PdfBackendProvider;
import vn.fisca.pdf.backend.PdfBackendType;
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
import java.util.List;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;

/** A consumer that adds fisca-pdf-backend-pdfbox gets the PDFBOX backend on request and keeps FISCA as the default. */
class PdfBoxOptInConsumerTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx, report.docx, 3",
            "xlsx/XLSX-BASE-001/input.xlsx, workbook.xlsx, 3",
            "pptx/PPTX-BASE-001/input.pptx, slides.pptx, 3"
    })
    void explicitlySelectedPdfboxBackendConvertsEveryFormat(String fixture, String fileName, int pages) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(PdfBackendType.PDFBOX).systemFonts(false)
                .downloadFonts(false).build();

        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(fixture)), fileName)).build());

        assertThat(result.metadata().pageCount()).isEqualTo(pages);
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(pages);
        }
    }

    @Test
    void serviceLoaderOffersEachBackendExactlyOnce() {
        List<PdfBackendType> types = new ArrayList<>();

        ServiceLoader.load(PdfBackendProvider.class).forEach(provider -> types.add(provider.type()));

        assertThat(types).containsExactlyInAnyOrder(PdfBackendType.FISCA, PdfBackendType.PDFBOX);
    }

    /** The adapter being present must not make a default-backend application load PDFBox, FontBox or the adapter. */
    @Test
    void defaultBackendNeverLoadsPdfboxClassesEvenWhenTheAdapterIsPresent() throws Exception {
        Path java = Path.of(System.getProperty("java.home"), "bin",
                System.getProperty("os.name").toLowerCase().contains("win") ? "java.exe" : "java");
        Process process = new ProcessBuilder(java.toString(), "-verbose:class",
                "-Dfisca.pdfmaker.fonts.download=false", "-cp", System.getProperty("java.class.path"),
                DefaultBackendMain.class.getName(), CORPUS.resolve("docx/DOCX-BASE-001/input.docx").toString())
                .redirectErrorStream(true).start();
        List<String> loaded = new ArrayList<>();
        List<String> lines = new ArrayList<>();

        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            for (String line = reader.readLine(); line != null; line = reader.readLine()) {
                lines.add(line);
                // The adapter's service provider is listed by ServiceLoader but touches no PDFBox class until asked to create.
                if (line.contains("org.apache.pdfbox") || line.contains("org.apache.fontbox")
                        || (line.contains("vn.fisca.pdf.backend.pdfbox.")
                        && !line.contains("vn.fisca.pdf.backend.pdfbox.PdfBoxBackendProvider "))) {
                    loaded.add(line);
                }
            }
        }

        assertThat(process.waitFor()).as(String.join("\n", lines.subList(Math.max(0, lines.size() - 15), lines.size())))
                .isZero();
        assertThat(lines).contains("PAGES=3");
        assertThat(loaded).isEmpty();
    }
}
