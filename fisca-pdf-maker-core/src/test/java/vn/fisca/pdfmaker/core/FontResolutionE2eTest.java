package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFTextBox;
import org.apache.poi.xslf.usermodel.XSLFTextRun;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.awt.geom.Rectangle2D;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Font families named by documents are looked up in the library, then on the
 * machine, then on Google Fonts, and only then replaced by the nearest
 * family. Google Fonts is simulated so the test never uses the network; the
 * "remote" and "installed" font is PDFBox's bundled Liberation Sans.
 */
class FontResolutionE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");
    private static final String VIETNAMESE = "Tiếng Việt có dấu đầy đủ";
    private static final String GSTATIC = "https://fonts.gstatic.com/s/";

    @TempDir
    Path temp;

    @Test
    void docxUsesInstalledFontWithoutDownloading() throws Exception {
        FakeGoogle google = new FakeGoogle();
        FontLibrary library = library(
                FontCatalog.empty(),
                scanInstalledFonts(),
                google
        );

        RenderResult result = render(library, docx("Liberation Sans"), "installed.docx");

        assertEmbedsLiberationWithVietnameseText(result);
        assertThat(codes(result)).doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(google.requests).isEmpty();
    }

    @Test
    void libraryFontsAreSearchedBeforeInstalledFonts() throws Exception {
        AtomicInteger systemScans = new AtomicInteger();
        FontLibrary library = library(
                FontCatalog.scan(List.of(installedFonts())),
                () -> {
                    systemScans.incrementAndGet();
                    return FontCatalog.empty();
                },
                new FakeGoogle()
        );

        RenderResult result = render(library, docx("Liberation Sans"), "library.docx");

        assertEmbedsLiberationWithVietnameseText(result);
        assertThat(systemScans).hasValue(0);
    }

    @Test
    void downloadsMissingFamilyFromGoogleFontsOnceAndReusesDiskCache() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Remote Sans", GSTATIC + "remotesans/v1/regular.ttf");

        RenderResult first = render(
                library(FontCatalog.empty(), FontCatalog::empty, google),
                docx("Remote Sans"),
                "download.docx"
        );

        assertEmbedsLiberationWithVietnameseText(first);
        assertThat(codes(first)).doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(google.requests).anyMatch(uri -> uri.startsWith(GSTATIC));
        assertThat(temp.resolve("cache/google/remote-sans/regular.ttf")).isRegularFile();

        FakeGoogle offline = new FakeGoogle();
        offline.failAll = true;
        RenderResult second = render(
                library(FontCatalog.empty(), FontCatalog::empty, offline),
                docx("Remote Sans"),
                "cached.docx"
        );

        assertEmbedsLiberationWithVietnameseText(second);
        assertThat(offline.requests).isEmpty();
    }

    @Test
    void usesNearestOpenFamilyAndWarnsWhenFamilyIsNowhere() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Carlito", GSTATIC + "carlito/v4/regular.ttf");

        RenderResult result = render(
                library(FontCatalog.empty(), FontCatalog::empty, google),
                docx("Calibri"),
                "nearest.docx"
        );

        assertEmbedsLiberationWithVietnameseText(result);
        // Carlito has Calibri's metrics, so this is not reported as a real substitution.
        assertThat(codes(result)).doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(result.warnings())
                .filteredOn(warning -> warning.code().equals(
                        DefaultDocumentRenderer.METRIC_COMPATIBLE_FONT_WARNING_CODE))
                .singleElement()
                .extracting(RenderWarning::message)
                .asString()
                .contains("Calibri -> Carlito");
        assertThat(temp.resolve("cache/google/calibri.missing")).isRegularFile();
    }

    @Test
    void ignoresFontsGoogleServesOnlyForItsOwnProducts() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Calibri", "https://fonts.gstatic.com/l/font?kit=restricted");

        RenderResult result = render(
                library(FontCatalog.empty(), FontCatalog::empty, google),
                docx("Calibri"),
                "restricted.docx"
        );

        assertThat(google.requests).noneMatch(uri -> uri.contains("kit=restricted"));
        assertThat(result.warnings())
                .extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("Calibri -> Noto Sans"));
        assertThat(extractText(result)).contains(VIETNAMESE);
    }

    @Test
    void fallsBackToDefaultFamilyWhenGoogleFontsIsUnreachable() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.failAll = true;

        RenderResult result = render(
                library(FontCatalog.empty(), FontCatalog::empty, google),
                docx("Remote Sans"),
                "offline.docx"
        );

        assertThat(fontNames(result)).allMatch(name -> name.contains("NotoSans"));
        assertThat(result.warnings())
                .extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("Remote Sans -> Noto Sans"))
                .anyMatch(message -> message.contains(
                        "not found in the library, on this machine or on Google Fonts;"));
        assertThat(extractText(result)).contains(VIETNAMESE);
        assertThat(temp.resolve("cache/google/remote-sans.missing")).doesNotExist();
    }

    @Test
    void xlsxAndPptxUseResolvedFamiliesThroughTheSameRenderer() throws Exception {
        FontLibrary library = library(
                FontCatalog.empty(),
                scanInstalledFonts(),
                new FakeGoogle()
        );

        RenderResult workbook = render(library, xlsx("Liberation Sans"), "fonts.xlsx");
        RenderResult slides = render(library, pptx("Liberation Sans"), "fonts.pptx");

        assertEmbedsLiberationWithVietnameseText(workbook);
        assertEmbedsLiberationWithVietnameseText(slides);
        // The workbook default font (Calibri) is absent here and may be substituted; the cell font is not.
        assertThat(workbook.warnings()).extracting(RenderWarning::message)
                .noneMatch(message -> message.contains("Liberation Sans"));
        assertThat(slides.warnings()).extracting(RenderWarning::message)
                .noneMatch(message -> message.contains("Liberation Sans"));
    }

    @Test
    void installedMetricCompatibleSubstituteIsUsedBeforeDownloadingOne() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Arimo", GSTATIC + "arimo/v1/regular.ttf");

        RenderResult result = render(
                library(FontCatalog.empty(), scanInstalledFonts(), google),
                docx("Arial"),
                "arial.docx"
        );

        assertEmbedsLiberationWithVietnameseText(result);
        assertThat(result.warnings())
                .extracting(RenderWarning::message)
                .anyMatch(message -> message.contains("Arial -> Liberation Sans"));
        assertThat(google.requests).noneMatch(uri -> uri.contains("Arimo") || uri.contains("arimo"));
    }

    @Test
    void readsExtraFontDirectoriesFromSystemProperty() {
        String previous = System.getProperty(FiscaPdfMaker.FONT_DIRECTORIES_PROPERTY);

        try {
            System.setProperty(
                    FiscaPdfMaker.FONT_DIRECTORIES_PROPERTY,
                    " /opt/fonts" + java.io.File.pathSeparator + java.io.File.pathSeparator + "/srv/fonts "
            );

            assertThat(FiscaPdfMaker.configuredFontDirectories())
                    .containsExactly(Path.of("/opt/fonts"), Path.of("/srv/fonts"));
        } finally {
            if (previous == null) {
                System.clearProperty(FiscaPdfMaker.FONT_DIRECTORIES_PROPERTY);
            } else {
                System.setProperty(FiscaPdfMaker.FONT_DIRECTORIES_PROPERTY, previous);
            }
        }
    }

    @Test
    void vietnameseFoundryFontFallsBackToTheFamilyWithoutItsPrefix() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Poppins", GSTATIC + "poppins/v1/regular.ttf");
        FontLibrary library = library(FontCatalog.empty(), FontCatalog::empty, google);

        assertThat(library.resolve("SVN-Poppins").family()).isEqualTo("Poppins");
        assertThat(library.resolve("UTM Poppins").family()).isEqualTo("Poppins");
        assertThat(library.resolve("SVN-Nowhere").family()).isEqualTo(FontLibrary.DEFAULT_FAMILY);
        assertThat(library(FontCatalog.empty().addBundledFonts(), FontCatalog::empty, new FakeGoogle())
                .resolve("UTM Times").family()).isEqualTo("Liberation Serif");
    }

    @Test
    void downloadsAFontForCharactersNoInstalledFontHas() throws Exception {
        FakeGoogle google = new FakeGoogle();
        google.serve("Noto Sans Symbols 2", GSTATIC + "notosanssymbols2/v1/regular.ttf");
        FontLibrary library = library(FontCatalog.empty(), FontCatalog::empty, google);

        RenderResult result = render(library, docx("Noto Sans", "Mặt cười ☺"), "symbols.docx");

        assertThat(extractText(result)).contains("Mặt cười ☺");
        assertThat(google.requests).anyMatch(uri -> uri.contains("Noto+Sans+Symbols+2"));
        assertThat(library.downloadGlyphFallback('\u05D0')).as("Hebrew needs right-to-left layout").isNull();
    }

    @Test
    void suggestsGenericNearestFamiliesByName() {
        assertThat(FontLibrary.nearestCandidates("Times New Roman")).startsWith("Liberation Serif", "Tinos");
        assertThat(FontLibrary.nearestCandidates("Arial")).startsWith("Liberation Sans", "Arimo");
        assertThat(FontLibrary.nearestCandidates("Some Mono Font")).contains("Cousine");
        assertThat(FontLibrary.nearestCandidates("Unknown Serif Display")).contains("Noto Serif");
        assertThat(FontLibrary.nearestCandidates("Unknown Sans Serif")).containsExactly("Noto Sans");
        assertThat(FontLibrary.nearestCandidates("SimSun")).contains("Liberation Serif");
        assertThat(FontLibrary.nearestCandidates("Arial Unicode MS")).startsWith("Liberation Sans");
    }

    private FontLibrary library(
            FontCatalog libraryFonts,
            Supplier<FontCatalog> system,
            FakeGoogle google
    ) throws IOException {
        return FontLibrary.chain(
                NotoSansFontSet.fromDirectory(FONTS),
                libraryFonts,
                system,
                new GoogleFontsDownloader(temp.resolve("cache"), google, Clock.systemUTC()),
                Clock.systemUTC()
        );
    }

    private Supplier<FontCatalog> scanInstalledFonts() throws IOException {
        Path directory = installedFonts();
        return () -> FontCatalog.scan(List.of(directory));
    }

    private Path installedFonts() throws IOException {
        Path directory = Files.createDirectories(temp.resolve("installed"));
        Files.write(directory.resolve("LiberationSans-Regular.ttf"), liberationSans());
        return directory;
    }

    private static byte[] liberationSans() throws IOException {
        try (InputStream stream = PDDocument.class.getResourceAsStream(
                "/org/apache/pdfbox/resources/ttf/LiberationSans-Regular.ttf")) {
            assertThat(stream).isNotNull();
            return stream.readAllBytes();
        }
    }

    private static RenderResult render(FontLibrary library, byte[] source, String name) throws Exception {
        return new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS)
                .render(RenderRequest.builder(InputDocument.of(source, name)).build());
    }

    private static void assertEmbedsLiberationWithVietnameseText(RenderResult result) throws IOException {
        assertThat(fontNames(result)).anyMatch(name -> name.contains("LiberationSans"));
        assertThat(extractText(result)).contains(VIETNAMESE);
    }

    private static List<String> codes(RenderResult result) {
        return result.warnings().stream().map(RenderWarning::code).toList();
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

    private static byte[] docx(String family) throws IOException {
        return docx(family, VIETNAMESE);
    }

    private static byte[] docx(String family, String text) throws IOException {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XWPFRun run = document.createParagraph().createRun();
            run.setFontFamily(family);
            run.setText(text);
            document.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static byte[] xlsx(String family) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XSSFFont font = workbook.createFont();
            font.setFontName(family);
            XSSFCellStyle style = workbook.createCellStyle();
            style.setFont(font);
            XSSFCell cell = workbook.createSheet("Dữ liệu").createRow(0).createCell(0);
            cell.setCellValue(VIETNAMESE);
            cell.setCellStyle(style);
            workbook.getSheetAt(0).setColumnWidth(0, 12_000);
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static byte[] pptx(String family) throws IOException {
        try (XMLSlideShow slides = new XMLSlideShow();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            XSLFTextBox box = slides.createSlide().createTextBox();
            box.setAnchor(new Rectangle2D.Double(40, 40, 600, 80));
            XSLFTextRun run = box.addNewTextParagraph().addNewTextRun();
            run.setText(VIETNAMESE);
            run.setFontFamily(family);
            slides.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** Google Fonts CSS API and static file host, answering like the real service. */
    private static final class FakeGoogle implements GoogleFontsDownloader.Http {

        private final Map<String, String> css = new HashMap<>();
        private final List<String> requests = new ArrayList<>();
        private boolean failAll;

        void serve(String family, String url) {
            css.put(family, """
                    @font-face {
                      font-family: '%s';
                      font-style: normal;
                      font-weight: 400;
                      src: url(%s) format('truetype');
                    }
                    """.formatted(family, url));
        }

        @Override
        public GoogleFontsDownloader.Response get(URI uri, int maxBytes) throws IOException {
            requests.add(uri.toString());

            if (failAll) {
                throw new IOException("network is down");
            }

            String value = uri.toString();

            if (value.startsWith("https://fonts.googleapis.com/css2?family=")) {
                String family = java.net.URLDecoder.decode(
                        value.substring(value.indexOf('=') + 1).split(":")[0], StandardCharsets.UTF_8);
                String body = css.get(family);

                return body == null
                        ? new GoogleFontsDownloader.Response(400, new byte[0])
                        : new GoogleFontsDownloader.Response(200, body.getBytes(StandardCharsets.UTF_8));
            }

            if (value.startsWith(GSTATIC)) {
                return new GoogleFontsDownloader.Response(200, liberationSans());
            }

            return new GoogleFontsDownloader.Response(404, new byte[0]);
        }
    }
}
