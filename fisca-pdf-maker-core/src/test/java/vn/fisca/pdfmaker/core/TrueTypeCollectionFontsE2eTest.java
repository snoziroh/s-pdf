package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Faces inside TrueType collections (Cambria in cambria.ttc, the Chinese, Japanese and Korean system fonts) are
 * extracted and embedded like standalone fonts, including a family split between a collection and loose files (the
 * Cambria case: Regular in cambria.ttc, Bold and Italic as .ttf).
 */
class TrueTypeCollectionFontsE2eTest {

    private static final Path BUNDLED = Path.of("src", "main", "resources", "vn", "fisca", "pdfmaker", "core", "fonts");
    private static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts");

    @TempDir
    Path temp;

    @Test
    void collectionFacesAreIndexedAndRenderable() throws Exception {
        FontCatalog catalog = FontCatalog.scan(List.of(splitFamilyDirectory()));

        FontFamilyFaces serif = catalog.family("Liberation Serif");

        assertThat(serif.regular().standalone()).isFalse();
        assertThat(serif.regular().renderable()).isTrue();
        assertThat(serif.regular().face().supportsText("Tiếng Việt")).isTrue();
        assertThat(serif.italic().standalone()).isTrue();
        assertThat(serif.bold().standalone()).isTrue();
    }

    @Test
    void aStandaloneFaceBeatsACollectionFaceForTheSameStyle() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("both"));
        Files.write(directory.resolve("a.ttc"), collection(bundled("LiberationSerif-Regular.ttf")));
        Files.write(directory.resolve("b.ttf"), bundled("LiberationSerif-Regular.ttf"));

        assertThat(FontCatalog.scan(List.of(directory)).family("Liberation Serif").regular().standalone()).isTrue();
    }

    @Test
    void splitFamilyIsUsedAsInstalled() throws Exception {
        FontLibrary library = library(FontCatalog.scan(List.of(splitFamilyDirectory())));

        FontLibrary.Resolution resolution = library.resolve("Liberation Serif");

        assertThat(resolution.substituted()).isFalse();
        assertThat(resolution.family()).isEqualTo("Liberation Serif");
        assertThat(library.available("Liberation Serif")).isTrue();
    }

    @Test
    void documentUsingASplitFamilyIsRenderedWithItsOwnFaces() throws Exception {
        RenderResult result = render(library(FontCatalog.scan(List.of(splitFamilyDirectory()))),
                docx("Liberation Serif"));

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(fontNames(result)).anyMatch(name -> name.contains("LiberationSerif"));
        assertThat(text(result)).contains("Tiếng Việt có dấu");
    }

    @Test
    void familyThatExistsOnlyInACollectionIsEmbedded() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("ttc-only"));
        Files.write(directory.resolve("carlito.ttc"),
                collection(bundled("Carlito-Regular.ttf"), bundled("Carlito-Bold.ttf")));
        FontLibrary library = library(FontCatalog.scan(List.of(directory)));

        RenderResult regular = render(library, docx("Carlito"));
        RenderResult bold = render(library, docx("Carlito", true));

        assertThat(regular.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(fontNames(regular)).anyMatch(name -> name.contains("Carlito") && !name.contains("Bold"));
        assertThat(fontNames(bold)).anyMatch(name -> name.contains("Carlito-Bold"));
        assertThat(text(bold)).contains("Tiếng Việt có dấu");
    }

    @Test
    void aStandaloneRegularWithACollectionBoldDrawsBoldFromTheCollection() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("bold-in-ttc"));
        Files.write(directory.resolve("LiberationSerif-Regular.ttf"), bundled("LiberationSerif-Regular.ttf"));
        Files.write(directory.resolve("bold.ttc"), collection(bundled("LiberationSerif-Bold.ttf")));

        RenderResult result = render(library(FontCatalog.scan(List.of(directory))), docx("Liberation Serif", true));

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(fontNames(result)).anyMatch(name -> name.contains("LiberationSerif-Bold"));
    }

    private static String text(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
        }
    }

    private Path splitFamilyDirectory() throws IOException {
        Path directory = Files.createDirectories(temp.resolve("split"));
        Files.write(directory.resolve("serif.ttc"), collection(bundled("LiberationSerif-Regular.ttf")));
        Files.write(directory.resolve("LiberationSerif-Italic.ttf"), bundled("LiberationSerif-Italic.ttf"));
        Files.write(directory.resolve("LiberationSerif-Bold.ttf"), bundled("LiberationSerif-Bold.ttf"));
        return directory;
    }

    private static FontLibrary library(FontCatalog installed) throws IOException {
        return FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO), FontCatalog.empty(), () -> installed, null,
                Clock.systemUTC());
    }

    private static RenderResult render(FontLibrary library, byte[] source) throws Exception {
        return new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS)
                .render(RenderRequest.builder(InputDocument.of(source, "fonts.docx")).build());
    }

    private static byte[] docx(String family) throws IOException {
        return docx(family, false);
    }

    private static byte[] docx(String family, boolean bold) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            XWPFRun run = document.createParagraph().createRun();
            run.setFontFamily(family);
            run.setBold(bold);
            run.setText("Tiếng Việt có dấu");
            document.write(output);
            return output.toByteArray();
        }
    }

    private static Set<String> fontNames(RenderResult result) throws IOException {
        Set<String> names = new HashSet<>();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            for (PDPage page : pdf.getPages()) {
                for (var name : page.getResources().getFontNames()) {
                    names.add(page.getResources().getFont(name).getName());
                }
            }
        }

        return names;
    }

    private static byte[] bundled(String name) throws IOException {
        return Files.readAllBytes(BUNDLED.resolve(name));
    }

    /** A collection whose members are the given fonts, each placed whole with its table offsets shifted. */
    private static byte[] collection(byte[]... fonts) {
        int[] starts = new int[fonts.length];
        int total = 12 + 4 * fonts.length;

        for (int i = 0; i < fonts.length; i++) {
            total = (total + 3) & ~3;
            starts[i] = total;
            total += fonts[i].length;
        }

        ByteBuffer out = ByteBuffer.allocate(total);
        out.putInt(0x74746366).putInt(0x00010000).putInt(fonts.length);

        for (int start : starts) {
            out.putInt(start);
        }

        for (int i = 0; i < fonts.length; i++) {
            byte[] font = fonts[i].clone();
            ByteBuffer view = ByteBuffer.wrap(font);

            for (int table = 0; table < (view.getShort(4) & 0xFFFF); table++) {
                int at = 12 + table * 16 + 8;
                view.putInt(at, view.getInt(at) + starts[i]);
            }

            out.position(starts[i]);
            out.put(font);
        }

        return out.array();
    }
}
