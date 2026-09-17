package vn.fisca.pdfmaker.consumer;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.FiscaPdfMakerException;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderLimitExceededException;
import vn.fisca.pdfmaker.api.exception.RenderTimeoutException;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Uses the library the way an application does: the facade plus the public
 * API. PDFBox appears only as an independent verifier of the output.
 */
class OfficeToPdfConsumerTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx, report.docx, DOCX, 3, "
                    + "Báo cáo thử nghiệm bố cục",
            "xlsx/XLSX-BASE-001/input.xlsx, workbook.xlsx, XLSX, 3, "
                    + "Bảng dữ liệu cơ sở",
            "pptx/PPTX-BASE-001/input.pptx, slides.pptx, PPTX, 3, "
                    + "Bản trình bày cơ sở"
    })
    void convertsOfficeDocumentToSearchablePdf(
            String fixture,
            String fileName,
            DocumentFormat format,
            int pages,
            String vietnameseText
    ) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
        byte[] source = Files.readAllBytes(CORPUS.resolve(fixture));

        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(source, fileName)
        ).build());

        assertThat(result.metadata().inputFormat()).isEqualTo(format);
        assertThat(result.metadata().pageCount()).isEqualTo(pages);
        // Fonts missing on this machine are substituted with a warning; nothing else may warn.
        assertThat(result.warnings())
                .allSatisfy(warning -> assertThat(warning.code()).endsWith("_FONT_SUBSTITUTED"));

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(pages);
            assertThat(new PDFTextStripper().getText(pdf)
                    .replaceAll("\\s+", " "))
                    .contains(vietnameseText);
        }
    }

    @Test
    void oneRendererServesAllFormatsConcurrently() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
        List<String> fixtures = List.of(
                "docx/DOCX-BASE-001/input.docx",
                "xlsx/XLSX-BASE-001/input.xlsx",
                "pptx/PPTX-BASE-001/input.pptx"
        );

        List<Integer> pageCounts = fixtures.parallelStream()
                .map(fixture -> {
                    try {
                        return renderer.render(RenderRequest.builder(
                                InputDocument.of(Files.readAllBytes(
                                        CORPUS.resolve(fixture)
                                ))
                        ).build()).metadata().pageCount();
                    } catch (Exception exception) {
                        throw new IllegalStateException(exception);
                    }
                })
                .toList();

        assertThat(pageCounts).containsExactly(3, 3, 3);
    }

    @Test
    void offlineServerRendererDrawsCalibriWithPackagedCarlito() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .build();
        byte[] source = withFontRenamed(
                Files.readAllBytes(CORPUS.resolve("docx/DOCX-BASE-001/input.docx")),
                "Noto Sans",
                "Calibri"
        );

        RenderResult result = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "report.docx")
        ).build());

        assertThat(result.metadata().pageCount()).isPositive();
        assertThat(result.warnings())
                .anySatisfy(warning -> assertThat(warning.message()).contains("Calibri -> Carlito"))
                .allSatisfy(warning -> assertThat(warning.code()).endsWith("_FONT_SUBSTITUTED"));

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<String> fonts = new java.util.ArrayList<>();

            for (var page : pdf.getPages()) {
                for (var name : page.getResources().getFontNames()) {
                    fonts.add(page.getResources().getFont(name).getName());
                }
            }

            assertThat(fonts).anyMatch(font -> font.contains("Carlito"));
            assertThat(new PDFTextStripper().getText(pdf)
                    .replaceAll("\\s+", " "))
                    .contains("Báo cáo thử nghiệm bố cục");
        }
    }

    /** Rewrites every XML part of an OOXML package, replacing one font family name. */
    private static byte[] withFontRenamed(byte[] ooxml, String from, String to) throws Exception {
        var output = new java.io.ByteArrayOutputStream();

        try (var in = new java.util.zip.ZipInputStream(new java.io.ByteArrayInputStream(ooxml));
             var out = new java.util.zip.ZipOutputStream(output)) {
            for (var entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                byte[] content = in.readAllBytes();

                if (entry.getName().endsWith(".xml")) {
                    content = new String(content, StandardCharsets.UTF_8)
                            .replace("\"" + from + "\"", "\"" + to + "\"")
                            .getBytes(StandardCharsets.UTF_8);
                }

                out.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                out.write(content);
                out.closeEntry();
            }
        }

        return output.toByteArray();
    }

    @Test
    void reportsDamagedInputThroughCheckedApiException() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
        byte[] source = Files.readAllBytes(CORPUS.resolve(
                "docx/DOCX-BASE-001/input.docx"
        ));
        byte[] damaged = Arrays.copyOf(source, source.length / 2);

        assertThatThrownBy(() -> renderer.render(RenderRequest.builder(
                InputDocument.of(damaged, "damaged.docx")
        ).build()))
                .isInstanceOf(FiscaPdfMakerException.class)
                .isInstanceOf(ImportException.class);
    }

    @Test
    void enforcesHostSafetyLimitsThroughRenderOptions() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.createRenderer();
        byte[] source = Files.readAllBytes(CORPUS.resolve(
                "xlsx/XLSX-BASE-001/input.xlsx"
        ));

        assertThatThrownBy(() -> renderer.render(RenderRequest.builder(
                InputDocument.of(source, "workbook.xlsx")
        ).options(RenderOptions.builder()
                .maxPages(1)
                .build()).build()))
                .isInstanceOfSatisfying(RenderLimitExceededException.class, exception ->
                        assertThat(exception.limit())
                                .isEqualTo(RenderLimitExceededException.Limit.PAGES));

        assertThatThrownBy(() -> renderer.render(RenderRequest.builder(
                InputDocument.of(source, "workbook.xlsx")
        ).options(RenderOptions.builder()
                .timeout(Duration.ofNanos(1))
                .build()).build()))
                .isInstanceOf(RenderTimeoutException.class);

        RenderResult bounded = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "workbook.xlsx")
        ).options(RenderOptions.builder()
                .timeout(Duration.ofSeconds(30))
                .maxInputBytes(source.length)
                .maxPages(3)
                .maxOutputBytes(10L * 1024 * 1024)
                .build()).build());

        assertThat(bounded.metadata().pageCount()).isEqualTo(3);
    }

    @Test
    void consumerCodeImportsOnlyPublicLibraryTypes() throws Exception {
        Path sources = Path.of("src", "test", "java");

        try (Stream<Path> files = Files.walk(sources)) {
            List<String> libraryImports = files
                    .filter(file -> file.toString().endsWith(".java"))
                    .flatMap(OfficeToPdfConsumerTest::lines)
                    .filter(line -> line.startsWith("import vn.fisca."))
                    .toList();

            assertThat(libraryImports).isNotEmpty().allSatisfy(line ->
                    assertThat(line).matches(
                            "import vn\\.fisca\\.pdfmaker\\.api\\.[\\w.]+;"
                                    + "|import vn\\.fisca\\.pdfmaker\\.core"
                                    + "\\.FiscaPdfMaker;"
                    )
            );
        }
    }

    private static Stream<String> lines(Path file) {
        try {
            return Files.readAllLines(file, StandardCharsets.UTF_8).stream()
                    .map(String::trim);
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }
}
