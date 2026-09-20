package vn.fisca.pdfmaker.core;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.DocumentSecurityException;
import vn.fisca.pdfmaker.api.exception.ImportException;
import vn.fisca.pdfmaker.api.exception.RenderException;
import vn.fisca.pdfmaker.api.exception.UnsupportedFormatException;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OoxmlInputFailureE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rejectsBytesThatAreNotAnOfficeDocument() {
        byte[] noise = "không phải tài liệu Office"
                .getBytes(StandardCharsets.UTF_8);

        assertThatThrownBy(() -> render(renderer(), noise))
                .isInstanceOf(UnsupportedFormatException.class)
                .hasMessageContaining("UNKNOWN");
    }

    @Test
    void rejectsZipThatIsNotAnOoxmlPackage() throws Exception {
        byte[] zip = zip(Map.of(
                "notes.txt",
                "chỉ là một tệp nén".getBytes(StandardCharsets.UTF_8)
        ));

        assertThatThrownBy(() -> render(renderer(), zip))
                .isInstanceOf(UnsupportedFormatException.class);
    }

    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx",
            "xlsx/XLSX-BASE-001/input.xlsx",
            "pptx/PPTX-BASE-001/input.pptx"
    })
    void reportsTruncatedPackageAsImportFailure(String fixture)
            throws Exception {
        byte[] source = fixture(fixture);
        byte[] truncated = Arrays.copyOf(source, source.length / 2);

        assertThatThrownBy(() -> render(renderer(), truncated))
                .isInstanceOf(ImportException.class)
                .hasMessageContaining("ZIP");
    }

    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx, word/document.xml, DOCX",
            "xlsx/XLSX-BASE-001/input.xlsx, xl/workbook.xml, XLSX",
            "pptx/PPTX-BASE-001/input.pptx, ppt/presentation.xml, PPTX"
    })
    void reportsMalformedMainPartAsImportFailure(
            String fixture,
            String mainPart,
            String format
    ) throws Exception {
        byte[] broken = replaceEntry(
                fixture(fixture),
                mainPart,
                "<root><unclosed>".getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> render(renderer(), broken))
                .isInstanceOf(ImportException.class)
                .hasMessageContaining(format);
    }

    @Test
    void rejectsXmlPartDeclaringDoctype() throws Exception {
        String bomb = "<?xml version=\"1.0\"?>\n"
                + "<!DOCTYPE lolz [<!ENTITY lol \"lol\">"
                + "<!ENTITY lol2 \"&lol;&lol;&lol;&lol;\">]>\n"
                + "<lolz>&lol2;</lolz>";
        byte[] hostile = replaceEntry(
                fixture("docx/DOCX-BASE-001/input.docx"),
                "docProps/core.xml",
                bomb.getBytes(StandardCharsets.UTF_8)
        );

        assertThatThrownBy(() -> render(renderer(), hostile))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("DOCTYPE")
                .hasMessageContaining("docProps/core.xml");
    }

    @Test
    void rejectsHighlyCompressedEntryWithDefaultLimits() throws Exception {
        byte[] bomb = addEntry(
                fixture("xlsx/XLSX-BASE-001/input.xlsx"),
                "xl/media/padding.bin",
                new byte[20 * 1024 * 1024]
        );

        assertThatThrownBy(() -> render(renderer(), bomb))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("times its compressed size");
    }

    /**
     * A solid-colour image deflates far below POI's minimum inflate ratio, so
     * POI refuses the package although this library's own limits let it
     * through and both Word and LibreOffice convert it. The neighbouring test
     * marks the other side of the line: a package that really does expand out
     * of proportion is still rejected.
     */
    @ParameterizedTest
    @CsvSource({
            "docx/DOCX-BASE-001/input.docx, word/media/solid.bmp",
            "xlsx/XLSX-BASE-001/input.xlsx, xl/media/solid.bmp",
            "pptx/PPTX-BASE-001/input.pptx, ppt/media/solid.bmp"
    })
    void rendersPackageHoldingAnImageThatDeflatesBelowPoisRatio(
            String fixture,
            String entry
    ) throws Exception {
        byte[] withImage = addBitmapPart(
                fixture(fixture),
                entry,
                new byte[4 * 1024 * 1024]
        );

        RenderResult result = renderer().render(RenderRequest.builder(
                InputDocument.of(withImage, "input.bin")
        ).build());

        assertThat(result.metadata().pageCount()).isPositive();
    }

    @Test
    void enforcesEntryCountAndSizeLimits() throws Exception {
        byte[] pptx = fixture("pptx/PPTX-BASE-001/input.pptx");
        OoxmlPackageGuard.Limits defaults = OoxmlPackageGuard.DEFAULT_LIMITS;

        DocumentRenderer fewEntries = renderer(new OoxmlPackageGuard.Limits(
                5,
                defaults.maxEntryBytes(),
                defaults.maxTotalBytes(),
                defaults.maxExpansionRatio(),
                defaults.ratioCheckThresholdBytes()
        ));
        assertThatThrownBy(() -> render(fewEntries, pptx))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("more than 5 entries");

        DocumentRenderer smallEntries = renderer(new OoxmlPackageGuard.Limits(
                defaults.maxEntries(),
                1_000,
                defaults.maxTotalBytes(),
                defaults.maxExpansionRatio(),
                defaults.ratioCheckThresholdBytes()
        ));
        assertThatThrownBy(() -> render(smallEntries, pptx))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("expands beyond 1000 bytes");

        DocumentRenderer smallTotal = renderer(new OoxmlPackageGuard.Limits(
                defaults.maxEntries(),
                defaults.maxEntryBytes(),
                50_000,
                defaults.maxExpansionRatio(),
                defaults.ratioCheckThresholdBytes()
        ));
        assertThatThrownBy(() -> render(smallTotal, pptx))
                .isInstanceOf(DocumentSecurityException.class)
                .hasMessageContaining("Package expands beyond 50000 bytes");
    }

    @Test
    void acceptsBaselineFixturesWithDefaultLimits() throws Exception {
        DocumentRenderer renderer = renderer();

        for (String fixture : List.of(
                "docx/DOCX-BASE-001/input.docx",
                "xlsx/XLSX-BASE-001/input.xlsx",
                "pptx/PPTX-BASE-001/input.pptx"
        )) {
            assertThatCode(() -> render(renderer, fixture(fixture)))
                    .doesNotThrowAnyException();
        }
    }

    @Test
    void neverReturnsIncompletePdf() {
        List<RenderWarning> none = List.of();
        byte[] complete = "%PDF-1.7\n1 0 obj\n%%EOF\n"
                .getBytes(StandardCharsets.ISO_8859_1);

        assertThatCode(() -> DefaultDocumentRenderer.requireCompletePdf(
                new RenderedPdf(complete, 1, none),
                DocumentFormat.DOCX
        )).doesNotThrowAnyException();

        assertThatThrownBy(() -> DefaultDocumentRenderer.requireCompletePdf(
                new RenderedPdf(
                        Arrays.copyOf(complete, complete.length - 7),
                        1,
                        none
                ),
                DocumentFormat.XLSX
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining("XLSX")
                .hasMessageContaining("end-of-file");

        assertThatThrownBy(() -> DefaultDocumentRenderer.requireCompletePdf(
                new RenderedPdf(complete, 0, none),
                DocumentFormat.PPTX
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining("no page");

        assertThatThrownBy(() -> DefaultDocumentRenderer.requireCompletePdf(
                new RenderedPdf(
                        "<html>%%EOF</html>".getBytes(StandardCharsets.UTF_8),
                        1,
                        none
                ),
                DocumentFormat.DOCX
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining("header");
    }

    private static DocumentRenderer renderer() throws IOException {
        return renderer(OoxmlPackageGuard.DEFAULT_LIMITS);
    }

    private static DocumentRenderer renderer(OoxmlPackageGuard.Limits limits)
            throws IOException {
        return new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts")),
                limits
        );
    }

    private static void render(DocumentRenderer renderer, byte[] content)
            throws Exception {
        renderer.render(RenderRequest.builder(
                InputDocument.of(content, "input.bin")
        ).build());
    }

    private static byte[] fixture(String path) throws IOException {
        return Files.readAllBytes(CORPUS.resolve(path));
    }

    private static byte[] replaceEntry(byte[] zip, String name, byte[] data)
            throws IOException {
        Map<String, byte[]> entries = entries(zip);

        if (entries.put(name, data) == null) {
            throw new IllegalArgumentException("Missing entry " + name);
        }

        return zip(entries);
    }

    private static byte[] addEntry(byte[] zip, String name, byte[] data)
            throws IOException {
        Map<String, byte[]> entries = entries(zip);
        entries.put(name, data);
        return zip(entries);
    }

    /**
     * Adds an image part and the content type OOXML requires for its
     * extension, so POI reads the package the way Office wrote it.
     */
    private static byte[] addBitmapPart(byte[] zip, String name, byte[] data)
            throws IOException {
        Map<String, byte[]> entries = entries(zip);
        String contentTypes = "[Content_Types].xml";
        String declarations = new String(
                entries.get(contentTypes), StandardCharsets.UTF_8
        ).replace(
                "</Types>",
                "<Default Extension=\"bmp\" ContentType=\"image/bmp\"/>"
                        + "</Types>"
        );

        entries.put(contentTypes, declarations.getBytes(StandardCharsets.UTF_8));
        entries.put(name, data);

        return zip(entries);
    }

    private static Map<String, byte[]> entries(byte[] zip) throws IOException {
        Map<String, byte[]> entries = new LinkedHashMap<>();

        try (ZipInputStream input = new ZipInputStream(
                new ByteArrayInputStream(zip)
        )) {
            ZipEntry entry;

            while ((entry = input.getNextEntry()) != null) {
                entries.put(entry.getName(), input.readAllBytes());
            }
        }

        return entries;
    }

    private static byte[] zip(Map<String, byte[]> entries) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();

        try (ZipOutputStream output = new ZipOutputStream(bytes)) {
            for (Map.Entry<String, byte[]> entry : entries.entrySet()) {
                output.putNextEntry(new ZipEntry(entry.getKey()));
                output.write(entry.getValue());
                output.closeEntry();
            }
        }

        return bytes.toByteArray();
    }
}
