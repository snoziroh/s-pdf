package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * D25: a signature slot placed on the preview of a template must land on the
 * same spot when the document is rendered again at signing time, on any
 * server. Production renders with the fonts packaged in the jar only, so
 * those bytes must never change silently, and every family a template names
 * must be drawn either by a bundled face or by a metric-compatible one.
 */
class FontDeterminismE2eTest {

    private static final String FONTS = "/vn/fisca/pdfmaker/core/fonts/";
    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /** SHA-256 recorded in fonts/README-metric-fonts.md and fixtures/corpus/fonts/README.md. */
    private static final Map<String, String> PINNED = Map.ofEntries(
            Map.entry("NotoSans-Regular.ttf", "478c558ea716033cd60c03438f628dfa75694dcf6b5f6d505a2f05fd2b4f3823"),
            Map.entry("NotoSans-Bold.ttf", "1df075a380fc7cb898acf64c1f7b3b4dd780de3caa860178bf929de35817a913"),
            Map.entry("NotoSans-Italic.ttf", "467e3f89eeca4108bb8710a2b9e0cf2281ac56d5b0609211a83776d0505eecb5"),
            Map.entry("NotoSans-BoldItalic.ttf", "1b602a9d6353be42c91df097a4857b69fa2696f26703d7a33b54a15d87c2622c"),
            Map.entry("DejaVuSans.ttf", "3fdf69cabf06049ea70a00b5919340e2ce1e6d02b0cc3c4b44fb6801bd1e0d22"),
            Map.entry("Carlito-Bold.ttf", "bb5d20f79b82599ec72983597437373a80f2d2085fa91fc144fd74e876a594db"),
            Map.entry("Carlito-BoldItalic.ttf", "b32928186c119599e03ca6a1ffc680fdcb7fac95772f4b95d989cf6cd3861517"),
            Map.entry("Carlito-Italic.ttf", "0b019225e58d702bfedcbd35c21696769f8ee115cb6343f84c2f240312450d1c"),
            Map.entry("Carlito-Regular.ttf", "f6418f708baede9789daef5d458c0f53d2a888af9820e8062934e504fedc6595"),
            Map.entry("LiberationMono-Bold.ttf", "bd62a0672d0b9b6710b01df434c80ad54fa5f0835207eb7b17b7a761463067bb"),
            Map.entry("LiberationMono-BoldItalic.ttf", "79451f3c09fe25116098853b7a2ca6e2436220ccc11af022979adbcf195be130"),
            Map.entry("LiberationMono-Italic.ttf", "605c01c711b44480a7508d349dfbf3264e81fa43d69e61cfa7d10b86e764c4d1"),
            Map.entry("LiberationMono-Regular.ttf", "f2b83c763e8afd21709333370bed4774337fae82267937e2b5aea7e2fbd922c1"),
            Map.entry("LiberationSans-Bold.ttf", "788abee4c806d660e8aee46689dd8540cd4bb98da03dcc9d171ce3efd99a9173"),
            Map.entry("LiberationSans-BoldItalic.ttf", "698da70fc191cc5f33ad4d6d3fe830fe4624b898ea2e3169955928b7c491f1ee"),
            Map.entry("LiberationSans-Italic.ttf", "e5bae5c4cde31f22142753855f4f8fb86da6ff39955ed3c0a11248b0d16948b0"),
            Map.entry("LiberationSans-Regular.ttf", "76d04c18ea243f426b7de1f3ad208e927008f961dc5945e5aad352d0dfde8ee8"),
            Map.entry("LiberationSerif-Bold.ttf", "d754ba427cfe0bca54ae052384baa8f842da5bd6550ad4da024ac441e7a7d5ce"),
            Map.entry("LiberationSerif-BoldItalic.ttf", "f17db8af71e24d2066b587546021d4f0b296be389512b658dec3c09affeb11a7"),
            Map.entry("LiberationSerif-Italic.ttf", "0e3dea9f8d613e006ccfa62201f33e265d19167bd0907725c3e145368b04fc2e"),
            Map.entry("LiberationSerif-Regular.ttf", "058ea80864aef09a23f45cbec2bb5400bc3dfbdea01c3f10538a21fcb497fb74"));

    @Test
    void packagedFontsAreThePinnedBytes() throws Exception {
        for (Map.Entry<String, String> font : PINNED.entrySet()) {
            try (InputStream stream = FontDeterminismE2eTest.class.getResourceAsStream(FONTS + font.getKey())) {
                assertThat(stream).as(font.getKey()).isNotNull();
                assertThat(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(stream.readAllBytes())))
                        .as(font.getKey())
                        .isEqualTo(font.getValue());
            }
        }
    }

    @Test
    void committedTemplatesNeedNoFontBeyondTheBundledOnes() throws Exception {
        FontLibrary bundledOnly = FontInventory.bundledOnlyLibrary();
        DocumentRenderer renderer = new DefaultDocumentRenderer(bundledOnly, OoxmlPackageGuard.DEFAULT_LIMITS);
        FontInventory inventory = new FontInventory(bundledOnly, null);
        List<Path> inputs;

        try (Stream<Path> files = Stream.concat(Files.list(CORPUS.resolve("docx")), Files.list(CORPUS.resolve("xlsx")))) {
            inputs = files.filter(Files::isDirectory)
                    .flatMap(FontDeterminismE2eTest::inputOf)
                    .sorted()
                    .toList();
        }

        for (Path input : inputs) {
            inventory.add(input.getParent().getFileName().toString(), renderer.render(RenderRequest.builder(
                    InputDocument.of(Files.readAllBytes(input), input.getFileName().toString())).build()).warnings());
        }

        assertThat(inputs).hasSizeGreaterThanOrEqualTo(13);
        assertThat(inventory.families())
                .as("Times New Roman is drawn with bundled Liberation Serif")
                .anySatisfy(family -> {
                    assertThat(family.requested()).isEqualTo("Times New Roman");
                    assertThat(family.drawnWith()).isEqualTo("Liberation Serif");
                    assertThat(family.metricCompatible()).isTrue();
                });
        assertThat(inventory.notMetricCompatible()).isEmpty();
    }

    @Test
    void familiesWithoutMetricCompatibleBundledFaceAreReported() throws Exception {
        FontLibrary bundledOnly = FontInventory.bundledOnlyLibrary();
        DocumentRenderer renderer = new DefaultDocumentRenderer(bundledOnly, OoxmlPackageGuard.DEFAULT_LIMITS);
        FontInventory inventory = new FontInventory(bundledOnly, null);

        inventory.add("code.docx", renderer.render(RenderRequest.builder(
                InputDocument.of(docx("Times New Roman", "Consolas", "Aptos"), "code.docx")).build()).warnings());

        assertThat(inventory.families())
                .extracting(FontInventory.Family::requested, FontInventory.Family::drawnWith,
                        FontInventory.Family::metricCompatible)
                .containsExactlyInAnyOrder(
                        org.assertj.core.groups.Tuple.tuple("Times New Roman", "Liberation Serif", true),
                        org.assertj.core.groups.Tuple.tuple("Consolas", "Liberation Mono", false),
                        org.assertj.core.groups.Tuple.tuple("Aptos", FontLibrary.DEFAULT_FAMILY, false));
    }

    private static Stream<Path> inputOf(Path fixture) {
        return Stream.of(fixture.resolve("input.docx"), fixture.resolve("input.xlsx")).filter(Files::isRegularFile);
    }

    private static byte[] docx(String... families) throws Exception {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            for (String family : families) {
                XWPFRun run = document.createParagraph().createRun();
                run.setFontFamily(family);
                run.setText("Nội dung " + family);
            }

            document.write(bytes);
            return bytes.toByteArray();
        }
    }
}
