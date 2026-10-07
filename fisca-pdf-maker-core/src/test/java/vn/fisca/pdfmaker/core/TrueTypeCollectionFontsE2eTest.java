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
 * Faces inside TrueType collections are discovered but cannot be rendered. A request for one must be recognised and
 * answered with the fallback font and a FONT_SUBSTITUTED warning, never with a sibling style of the same family that
 * happens to be a standalone file (the Cambria case: Regular in cambria.ttc, Bold and Italic as .ttf).
 */
class TrueTypeCollectionFontsE2eTest {

    private static final Path BUNDLED = Path.of("src", "main", "resources", "vn", "fisca", "pdfmaker", "core", "fonts");
    private static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts");

    @TempDir
    Path temp;

    @Test
    void collectionFacesAreIndexedAsUnrenderableAndStandaloneFacesStayRenderable() throws Exception {
        FontCatalog catalog = FontCatalog.scan(List.of(splitFamilyDirectory()));

        FontFamilyFaces serif = catalog.family("Liberation Serif");

        assertThat(serif.regular().renderable()).isFalse();
        assertThat(serif.italic().renderable()).isTrue();
        assertThat(serif.bold().renderable()).isTrue();
    }

    @Test
    void aStandaloneFaceBeatsACollectionFaceForTheSameStyle() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("both"));
        Files.write(directory.resolve("a.ttc"), collection(bundled("LiberationSerif-Regular.ttf")));
        Files.write(directory.resolve("b.ttf"), bundled("LiberationSerif-Regular.ttf"));

        assertThat(FontCatalog.scan(List.of(directory)).family("Liberation Serif").regular().renderable()).isTrue();
    }

    @Test
    void splitFamilyIsSubstitutedAsAWholeInsteadOfFallingBackToItsItalic() throws Exception {
        FontLibrary library = library(FontCatalog.scan(List.of(splitFamilyDirectory())));

        FontLibrary.Resolution resolution = library.resolve("Liberation Serif");

        assertThat(resolution.substituted()).isTrue();
        assertThat(resolution.family()).isEqualTo(FontLibrary.DEFAULT_FAMILY);
        assertThat(library.available("Liberation Serif")).isFalse();
    }

    @Test
    void documentUsingASplitFamilyIsRenderedWithTheDefaultFontAndReported() throws Exception {
        RenderResult result = render(library(FontCatalog.scan(List.of(splitFamilyDirectory()))),
                docx("Liberation Serif"));

        assertThat(result.warnings()).anySatisfy(warning -> {
            assertThat(warning.code()).isEqualTo(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
            assertThat(warning.message()).contains("Liberation Serif -> " + FontLibrary.DEFAULT_FAMILY);
        });
        assertThat(fontNames(result)).noneMatch(name -> name.contains("LiberationSerif"));
        assertThat(fontNames(result)).anyMatch(name -> name.contains("NotoSans"));
    }

    @Test
    void familyThatExistsOnlyInACollectionIsSubstitutedWithAWarning() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("ttc-only"));
        Files.write(directory.resolve("carlito.ttc"),
                collection(bundled("Carlito-Regular.ttf"), bundled("Carlito-Bold.ttf")));
        FontLibrary library = library(FontCatalog.scan(List.of(directory)));

        assertThat(FontCatalog.scan(List.of(directory)).family("Carlito")).isNotNull();

        RenderResult result = render(library, docx("Carlito"));

        assertThat(result.warnings()).anySatisfy(warning -> {
            assertThat(warning.code()).isEqualTo(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
            assertThat(warning.message()).contains("Carlito -> " + FontLibrary.DEFAULT_FAMILY);
        });
        assertThat(fontNames(result)).noneMatch(name -> name.contains("Carlito"));
    }

    @Test
    void aStandaloneRegularWithACollectionBoldDrawsBoldWithTheDefaultFontAndReports() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("bold-in-ttc"));
        Files.write(directory.resolve("LiberationSerif-Regular.ttf"), bundled("LiberationSerif-Regular.ttf"));
        Files.write(directory.resolve("bold.ttc"), collection(bundled("LiberationSerif-Bold.ttf")));

        RenderResult result = render(library(FontCatalog.scan(List.of(directory))), docx("Liberation Serif", true));

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .contains(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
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
