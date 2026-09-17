package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.OutputFormat;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.ResourceException;
import vn.fisca.pdfmaker.api.exception.UnsupportedFormatException;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regression suite rendering every baseline fixture through the facade.
 */
class OoxmlBaselineRegressionE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    private static DocumentRenderer renderer;

    @BeforeAll
    static void createRenderer() throws Exception {
        renderer = FiscaPdfMaker.createRenderer();
    }

    static Stream<Baseline> baselines() {
        return Stream.of(
                new Baseline(
                        "docx/DOCX-BASE-001/input.docx",
                        DocumentFormat.DOCX,
                        3,
                        List.of(
                                List.of(
                                        "Báo cáo thử nghiệm bố cục",
                                        "dấu tiếng Việt: ăn, ắt, ầm, ẫu, ợ, "
                                                + "ự, ỹ."
                                ),
                                List.of(
                                        "Phần ngang",
                                        "Trang ngang đầu tiên của phần hai."
                                ),
                                List.of(
                                        "Trang ngang thứ hai sau ngắt trang "
                                                + "tường minh."
                                )
                        )
                ),
                new Baseline(
                        "xlsx/XLSX-BASE-001/input.xlsx",
                        DocumentFormat.XLSX,
                        3,
                        List.of(
                                List.of(
                                        "Bảng dữ liệu cơ sở",
                                        "Mẫu thử một",
                                        "Mẫu thử ba"
                                ),
                                List.of(
                                        "Bảng dữ liệu cơ sở",
                                        "Mẫu thử bốn",
                                        "Mẫu thử năm"
                                ),
                                List.of("Cot01", "R4C10")
                        )
                ),
                new Baseline(
                        "pptx/PPTX-BASE-001/input.pptx",
                        DocumentFormat.PPTX,
                        3,
                        List.of(
                                List.of(
                                        "Bản trình bày cơ sở",
                                        "Fisca corpus PPTX-BASE-001"
                                ),
                                List.of(
                                        "Danh sách dấu đầu dòng",
                                        "Mục con hai một"
                                ),
                                List.of("Lớp trên cùng")
                        )
                )
        );
    }

    @ParameterizedTest
    @MethodSource("baselines")
    void rendersEveryPageAndVietnameseTextWithoutWarnings(Baseline baseline)
            throws Exception {
        RenderResult result = render(baseline, DocumentFormat.AUTO);

        assertThat(result.outputFormat()).isEqualTo(OutputFormat.PDF);
        assertThat(result.metadata().inputFormat())
                .isEqualTo(baseline.format());
        assertThat(result.metadata().pageCount())
                .isEqualTo(baseline.pages());
        assertThat(result.warnings()).isEmpty();
        assertThat(result.output()).startsWith("%PDF-".getBytes());

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(baseline.pages());

            for (int page = 0; page < baseline.pages(); page++) {
                assertThat(pageText(pdf, page + 1))
                        .as("page %d of %s", page + 1, baseline.path())
                        .contains(baseline.textByPage().get(page));
            }
        }
    }

    @ParameterizedTest
    @MethodSource("baselines")
    void producesStableOutputForExplicitAndDetectedFormat(Baseline baseline)
            throws Exception {
        RenderResult detected = render(baseline, DocumentFormat.AUTO);
        RenderResult explicit = render(baseline, baseline.format());

        assertThat(explicit.metadata()).isEqualTo(detected.metadata());
        assertThat(explicit.warnings()).isEqualTo(detected.warnings());
        assertThat(allPageTexts(explicit)).isEqualTo(allPageTexts(detected));
    }

    @ParameterizedTest
    @MethodSource("baselines")
    void rejectsMismatchedExplicitFormat(Baseline baseline) {
        DocumentFormat other = baseline.format() == DocumentFormat.DOCX
                ? DocumentFormat.PPTX
                : DocumentFormat.DOCX;

        assertThatThrownBy(() -> render(baseline, other))
                .isInstanceOf(UnsupportedFormatException.class)
                .hasMessageContaining(baseline.format().name());
    }

    @Test
    void facadeLoadsFontsFromDirectory() throws Exception {
        DocumentRenderer fromDirectory =
                FiscaPdfMaker.createRenderer(CORPUS.resolve("fonts"));
        Baseline docx = baselines().findFirst().orElseThrow();

        RenderResult result = fromDirectory.render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(CORPUS.resolve(docx.path())))
        ).build());

        assertThat(result.metadata().pageCount()).isEqualTo(docx.pages());
        assertThat(allPageTexts(result))
                .isEqualTo(allPageTexts(render(docx, DocumentFormat.AUTO)));
    }

    @Test
    void facadeReportsMissingFontDirectoryAsResourceFailure() {
        assertThatThrownBy(() -> FiscaPdfMaker.createRenderer(
                CORPUS.resolve("no-such-font-directory")
        ))
                .isInstanceOf(ResourceException.class)
                .hasMessageContaining("no-such-font-directory");
    }

    private static RenderResult render(
            Baseline baseline,
            DocumentFormat format
    ) throws Exception {
        byte[] source = Files.readAllBytes(CORPUS.resolve(baseline.path()));

        return renderer.render(RenderRequest.builder(
                InputDocument.of(source, "input-without-extension.bin")
        ).documentFormat(format).build());
    }

    private static List<String> allPageTexts(RenderResult result)
            throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            List<String> pages = new ArrayList<>();

            for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
                pages.add(pageText(pdf, page));
            }

            return pages;
        }
    }

    private static String pageText(PDDocument pdf, int page)
            throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();
        stripper.setStartPage(page);
        stripper.setEndPage(page);
        return stripper.getText(pdf).replaceAll("\\s+", " ");
    }

    record Baseline(
            String path,
            DocumentFormat format,
            int pages,
            List<List<String>> textByPage
    ) {
        @Override
        public String toString() {
            return path;
        }
    }
}
