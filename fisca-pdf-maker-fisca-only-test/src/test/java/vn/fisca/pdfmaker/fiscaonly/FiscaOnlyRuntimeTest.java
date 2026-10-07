package vn.fisca.pdfmaker.fiscaonly;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.PdfBackendUnavailableException;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Runs on a classpath where the PDFBox adapter, PDFBox, FontBox and PDFBox-IO are excluded by the POM. Output is
 * checked structurally and through the library's own metadata, never with PDFBox.
 */
class FiscaOnlyRuntimeTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    private static final Pattern PAGE_OBJECT = Pattern.compile("/Type\\s*/Page(?![a-zA-Z])");

    @ParameterizedTest
    @ValueSource(strings = {
            "org.apache.pdfbox.pdmodel.PDDocument",
            "org.apache.pdfbox.io.RandomAccessReadBuffer",
            "org.apache.fontbox.ttf.TTFParser",
            "vn.fisca.pdf.backend.pdfbox.PdfBoxBackend",
            "vn.fisca.pdf.backend.pdfbox.InstalledFontDiscovery"
    })
    void pdfboxAndItsAdapterAreAbsentFromTheRuntimeClasspath(String className) {
        assertThatThrownBy(() -> Class.forName(className)).isInstanceOf(ClassNotFoundException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx, report.docx, 3",
            "xlsx/XLSX-BASE-001/input.xlsx, workbook.xlsx, 3",
            "pptx/PPTX-BASE-001/input.pptx, slides.pptx, 3"
    })
    void convertsEveryFormatWithoutPdfbox(String fixture, String fileName, int pages) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(false)
                .downloadFonts(false).build();

        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(fixture)), fileName)).build());

        assertThat(result.metadata().pageCount()).isEqualTo(pages);
        assertWellFormedPdf(result.output(), pages);
        assertThat(result.warnings()).allSatisfy(warning -> assertThat(warning.code()).endsWith("_FONT_SUBSTITUTED"));
    }

    /** Startup scans the installed fonts too: that path must not need PDFBox either. */
    @Test
    void installedFontScanningNeedsNoPdfbox() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(true)
                .downloadFonts(false).build();

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(
                Files.readAllBytes(CORPUS.resolve("docx/DOCX-BASE-001/input.docx")), "report.docx")).build());

        assertWellFormedPdf(result.output(), result.metadata().pageCount());
    }

    /**
     * A family that exists only inside TrueType collections (Microsoft YaHei) is not indexed without the adapter: the
     * document still renders and the missing family is reported as a substitution. A family split between
     * collections and standalone files (Cambria) is NOT reported: its regular face silently falls back to a sibling
     * style, which is why Phase 5 needs collection-aware discovery (see docs/PHASE4_PDFBOX_REMOVAL_AUDIT.md).
     */
    @Test
    void collectionOnlyFamilyIsSubstitutedWithAWarning() throws Exception {
        assumeTrue(Files.isRegularFile(Path.of(System.getenv().getOrDefault("SystemRoot", "C:\\Windows"),
                "Fonts", "msyh.ttc")), "no msyh.ttc on this machine");
        DocumentRenderer renderer = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(true)
                .downloadFonts(false).build();
        byte[] source = withFontRenamed(Files.readAllBytes(CORPUS.resolve("docx/DOCX-BASE-001/input.docx")),
                "Noto Sans", "Microsoft YaHei");

        RenderResult result = renderer.render(RenderRequest.builder(InputDocument.of(source, "report.docx")).build());

        assertWellFormedPdf(result.output(), result.metadata().pageCount());
        assertThat(result.warnings())
                .anySatisfy(warning -> assertThat(warning.message()).contains("Microsoft YaHei ->"))
                .allSatisfy(warning -> assertThat(warning.code()).endsWith("_FONT_SUBSTITUTED"));
    }

    @Test
    void pdfboxBackendFailsWithAClearMessageNotALinkageError() {
        assertThatThrownBy(() -> FiscaPdfMaker.builder().backend(PdfBackendType.PDFBOX).systemFonts(false)
                .downloadFonts(false).build())
                .isInstanceOf(PdfBackendUnavailableException.class)
                .hasMessageContaining("PDFBox backend is not available on the runtime classpath");
    }

    /** Documents today's default: it still selects PDFBOX, which this classpath cannot provide. */
    @Test
    void theCurrentDefaultBackendIsUnavailableHere() {
        assertThat(PdfBackendType.valueOf("PDFBOX")).isEqualTo(vn.fisca.pdfmaker.core.PdfBackendFactory.DEFAULT_TYPE);
        assertThatThrownBy(FiscaPdfMaker::createRenderer).isInstanceOf(PdfBackendUnavailableException.class);
    }

    private static void assertWellFormedPdf(byte[] pdf, int pages) {
        String text = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(text).startsWith("%PDF-").contains("%%EOF");
        assertThat(PAGE_OBJECT.matcher(text).results().count()).isEqualTo(pages);
    }

    private static byte[] withFontRenamed(byte[] ooxml, String from, String to) throws Exception {
        var output = new ByteArrayOutputStream();
        try (var in = new ZipInputStream(new ByteArrayInputStream(ooxml)); var out = new ZipOutputStream(output)) {
            for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                byte[] content = in.readAllBytes();
                if (entry.getName().endsWith(".xml")) {
                    content = new String(content, StandardCharsets.UTF_8)
                            .replace("\"" + from + "\"", "\"" + to + "\"").getBytes(StandardCharsets.UTF_8);
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(content);
                out.closeEntry();
            }
        }
        return output.toByteArray();
    }
}
