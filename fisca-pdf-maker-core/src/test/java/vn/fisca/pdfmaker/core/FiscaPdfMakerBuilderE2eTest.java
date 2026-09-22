package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatNullPointerException;

/**
 * A server renderer configured in code: no installed fonts, no network, only
 * the fonts packaged with the library or given as directories.
 */
class FiscaPdfMakerBuilderE2eTest {

    private static final String VIETNAMESE = "Hợp đồng dịch vụ chữ ký số";

    @TempDir
    Path temp;

    @Test
    void offlineServerDrawsOfficeFamiliesWithPackagedMetricCompatibleFonts() throws Exception {
        DocumentRenderer renderer = offline()
                .bundledFonts(true)
                .build();

        RenderResult result = render(renderer,
                docx("Times New Roman", "Arial", "Courier New", "Calibri"));

        assertThat(fontNames(result)).anySatisfy(name -> assertThat(name).endsWith("LiberationSerif"))
                .anySatisfy(name -> assertThat(name).endsWith("LiberationSerif-Bold"))
                .anySatisfy(name -> assertThat(name).endsWith("LiberationSans"))
                .anySatisfy(name -> assertThat(name).endsWith("LiberationMono"))
                .anySatisfy(name -> assertThat(name).endsWith("Carlito-Regular"))
                .anySatisfy(name -> assertThat(name).endsWith("Carlito-Bold"))
                .noneSatisfy(name -> assertThat(name).contains("NotoSans"));
        assertThat(extractText(result)).contains(VIETNAMESE);
        assertThat(result.warnings()).extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("Times New Roman -> Liberation Serif"))
                .anyMatch(message -> message.contains("Arial -> Liberation Sans"))
                .anyMatch(message -> message.contains("Courier New -> Liberation Mono"))
                .anyMatch(message -> message.contains("Calibri -> Carlito"))
                .noneMatch(message -> message.contains("not found"));
        // Same metrics as the Office family: reported apart from real substitutions.
        assertThat(result.warnings()).extracting(RenderWarning::code)
                .containsOnly(DefaultDocumentRenderer.METRIC_COMPATIBLE_FONT_WARNING_CODE);
        assertThat(temp.resolve("cache")).doesNotExist();
    }

    @Test
    void withoutPackagedFontsOfficeFamiliesFallBackToNotoSansWithoutDownloading() throws Exception {
        RenderResult result = render(offline().bundledFonts(false).build(), docx("Times New Roman"));

        assertThat(fontNames(result)).allSatisfy(name -> assertThat(name).contains("NotoSans"));
        assertThat(result.warnings()).extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("Times New Roman -> Noto Sans"))
                // Neither installed fonts nor Google Fonts were searched, so the message names neither.
                .anyMatch(message -> message.contains("not found in the library;"))
                .noneMatch(message -> message.contains("Google Fonts") || message.contains("this machine"));
        assertThat(result.warnings()).extracting(RenderWarning::code)
                .containsOnly(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(extractText(result)).contains(VIETNAMESE);
        assertThat(temp.resolve("cache")).doesNotExist();
    }

    @Test
    void configuredFontDirectoryProvidesFamiliesByName() throws Exception {
        Path fonts = Files.createDirectories(temp.resolve("fonts"));
        Files.write(fonts.resolve("LiberationSans-Regular.ttf"), pdfboxLiberationSans());

        RenderResult result = render(
                offline().bundledFonts(false).fontDirectories(List.of(fonts)).build(),
                docx("Liberation Sans"));

        assertThat(fontNames(result)).anySatisfy(name -> assertThat(name).endsWith("LiberationSans"));
        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
    }

    @Test
    void rejectsMissingSettings() {
        assertThatNullPointerException().isThrownBy(() -> FiscaPdfMaker.builder().fontDirectories(null));
        assertThatNullPointerException().isThrownBy(() -> FiscaPdfMaker.builder().fontDirectories(
                java.util.Arrays.asList(Path.of("fonts"), null)));
        assertThatNullPointerException().isThrownBy(() -> FiscaPdfMaker.builder().fontCacheDirectory(null));
    }

    private FiscaPdfMaker.Builder offline() {
        return FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .fontDirectories(List.of())
                .fontCacheDirectory(temp.resolve("cache"));
    }

    private static RenderResult render(DocumentRenderer renderer, byte[] docx) throws Exception {
        return renderer.render(RenderRequest.builder(InputDocument.of(docx, "fonts.docx")).build());
    }

    /** One paragraph per family, each with a regular and a bold run. */
    private static byte[] docx(String... families) throws IOException {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            for (String family : families) {
                var paragraph = document.createParagraph();
                XWPFRun regular = paragraph.createRun();
                regular.setFontFamily(family);
                regular.setText(VIETNAMESE + " ");
                XWPFRun bold = paragraph.createRun();
                bold.setFontFamily(family);
                bold.setBold(true);
                bold.setText(family);
            }

            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static byte[] pdfboxLiberationSans() throws IOException {
        try (InputStream stream = PDDocument.class.getResourceAsStream(
                "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
            assertThat(stream).isNotNull();
            return stream.readAllBytes();
        }
    }

    private static String extractText(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
        }
    }

    private static Set<String> fontNames(RenderResult result) throws IOException {
        Set<String> names = new HashSet<>();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            for (PDPage page : pdf.getPages()) {
                PDResources resources = page.getResources();

                for (COSName name : resources.getFontNames()) {
                    names.add(resources.getFont(name).getName());
                }
            }
        }

        return names;
    }
}
