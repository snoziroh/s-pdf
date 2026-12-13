package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.util.Matrix;
import org.apache.poi.sl.usermodel.ShapeType;
import org.apache.poi.xslf.usermodel.XMLSlideShow;
import org.apache.poi.xslf.usermodel.XSLFAutoShape;
import org.apache.poi.xslf.usermodel.XSLFSlide;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdf.backend.TransformMatrix;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.awt.Color;
import java.awt.geom.AffineTransform;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

/** PPTX-specific checks of the backend bridge: transforms, alpha, graphics state, caches, determinism, ownership. */
class PptxBackendBridgeTest {

    private static final Path BASELINE = Path.of("..", "fixtures", "backend-baseline", "pptx");

    private static RenderResult render(byte[] source, PdfBackendType type) throws Exception {
        var renderer = FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false)
                .backend(type).build();
        return renderer.render(RenderRequest.builder(InputDocument.of(source, "input.pptx")).build());
    }

    private static byte[] fixture(String name) throws Exception {
        return Files.readAllBytes(BASELINE.resolve(name + ".pptx"));
    }

    private static String latin1(byte[] pdf) {
        return new String(pdf, StandardCharsets.ISO_8859_1);
    }

    /**
     * The renderer composes transforms with {@link TransformMatrix#multiply}; the PDFBox renderer used
     * {@code Matrix.translate/scale/rotate}, which put the new transform first. A swapped order is a different
     * picture, so every combination PowerPoint output needs is compared with PDFBox's own composition.
     */
    @Test
    void transformCompositionMatchesPdfboxMatrixOrder() {
        double[] angles = {0, 15, 45, 90, 180, 270, 333};
        int checked = 0;

        for (double angle : angles) {
            for (boolean flipH : new boolean[]{false, true}) {
                for (boolean flipV : new boolean[]{false, true}) {
                    float cx = 250.5f;
                    float cy = 120.25f;
                    Matrix legacy = Matrix.getTranslateInstance(cx, cy);
                    legacy.rotate(Math.toRadians(angle));
                    legacy.scale(flipH ? -1 : 1, flipV ? -1 : 1);
                    legacy.translate(-cx, -cy);
                    TransformMatrix actual = TransformMatrix.translation(cx, cy)
                            .multiply(TransformMatrix.rotation(Math.toRadians(angle)))
                            .multiply(TransformMatrix.scale(flipH ? -1 : 1, flipV ? -1 : 1))
                            .multiply(TransformMatrix.translation(-cx, -cy));
                    assertSame(actual, legacy.createAffineTransform(), "rotate " + angle + " " + flipH + flipV);
                    checked++;
                }
            }
        }

        // Group: interior origin to zero, scale, then to the anchor.
        Matrix group = Matrix.getTranslateInstance(60f, 40f);
        group.scale(2f, 0.5f);
        group.translate(-10f, -20f);
        assertSame(TransformMatrix.translation(60, 40).multiply(TransformMatrix.scale(2, 0.5))
                .multiply(TransformMatrix.translation(-10, -20)), group.createAffineTransform(), "group");

        // Slide, group A, group B, shape: later cm operators apply first to a point.
        AffineTransform chain = new AffineTransform(1, 0, 0, -1, 0, 540);
        TransformMatrix a = TransformMatrix.translation(100, 50).multiply(TransformMatrix.scale(2, 2));
        TransformMatrix b = TransformMatrix.translation(10, 20).multiply(TransformMatrix.rotation(Math.PI / 6));
        TransformMatrix shape = TransformMatrix.translation(5, 7);
        chain.concatenate(toAffine(a));
        chain.concatenate(toAffine(b));
        chain.concatenate(toAffine(shape));
        assertSame(new TransformMatrix(1, 0, 0, -1, 0, 540).multiply(a).multiply(b).multiply(shape), chain, "chain");
        assertThat(checked).isEqualTo(28);

        // The two orders differ: this is what the test guards.
        TransformMatrix ab = a.multiply(b);
        TransformMatrix ba = b.multiply(a);
        assertThat(ab.e()).isNotCloseTo(ba.e(), within(1e-6));
    }

    private static AffineTransform toAffine(TransformMatrix m) {
        return new AffineTransform(m.a(), m.b(), m.c(), m.d(), m.e(), m.f());
    }

    private static void assertSame(TransformMatrix actual, AffineTransform expected, String name) {
        assertThat(actual.a()).as(name + " a").isCloseTo(expected.getScaleX(), within(1e-5));
        assertThat(actual.b()).as(name + " b").isCloseTo(expected.getShearY(), within(1e-5));
        assertThat(actual.c()).as(name + " c").isCloseTo(expected.getShearX(), within(1e-5));
        assertThat(actual.d()).as(name + " d").isCloseTo(expected.getScaleY(), within(1e-5));
        assertThat(actual.e()).as(name + " e").isCloseTo(expected.getTranslateX(), within(1e-4));
        assertThat(actual.f()).as(name + " f").isCloseTo(expected.getTranslateY(), within(1e-4));
    }

    /** Opaque, half-transparent, opaque: the alpha of the middle shape must not reach its neighbours. */
    @Test
    void transparencyDoesNotLeakIntoTheNextShape() throws Exception {
        byte[] source = presentation(presentation -> {
            XSLFSlide slide = presentation.createSlide();
            rectangle(slide, 20, 20, 100, 100, new Color(255, 0, 0));
            rectangle(slide, 140, 20, 100, 100, new Color(0, 0, 255, 128));
            rectangle(slide, 260, 20, 100, 100, new Color(0, 255, 0));
            // Stroke alpha, then an opaque stroke.
            XSLFAutoShape faint = rectangle(slide, 20, 160, 100, 100, Color.WHITE);
            faint.setLineColor(new Color(0, 0, 0, 64));
            faint.setLineWidth(10);
            XSLFAutoShape solid = rectangle(slide, 140, 160, 100, 100, Color.WHITE);
            solid.setLineColor(Color.BLACK);
            solid.setLineWidth(10);
        });

        for (PdfBackendType type : PdfBackendType.values()) {
            try (PDDocument pdf = Loader.loadPDF(render(source, type).output())) {
                BufferedImage page = new PDFRenderer(pdf).renderImageWithDPI(0, 72.0f);
                assertThat(rgb(page, 70, 70)).as(type + " opaque red").isEqualTo(0xFF0000);
                assertThat(rgb(page, 190, 70)).as(type + " half blue over white").isEqualTo(0x7F7FFF);
                assertThat(rgb(page, 310, 70)).as(type + " opaque green after it").isEqualTo(0x00FF00);
                assertThat(rgb(page, 20, 210)).as(type + " faint stroke").isNotEqualTo(0x000000);
                assertThat(rgb(page, 140, 210)).as(type + " opaque stroke after faint one").isEqualTo(0x000000);
            }
        }
    }

    /** One ExtGState per distinct constant alpha, however many shapes use it. */
    @Test
    void extGStateIsSharedAcrossShapesWithTheSameAlpha() throws Exception {
        byte[] source = fixture("pptx-stress");

        for (PdfBackendType type : PdfBackendType.values()) {
            byte[] output = render(source, type).output();

            try (PDDocument pdf = Loader.loadPDF(output)) {
                var resources = pdf.getPage(0).getResources();
                Set<Float> alphas = new HashSet<>();

                for (COSName name : resources.getExtGStateNames()) {
                    alphas.add(resources.getExtGState(name).getNonStrokingAlphaConstant());
                }

                assertThat(resources.getExtGStateNames()).as(type + " resource names on page 1").hasSize(1);
                assertThat(alphas).singleElement().satisfies(alpha -> assertThat(alpha).isCloseTo(128 / 255f,
                        within(1e-4f)));
            }

            if (type == PdfBackendType.FISCA) {
                String text = latin1(output);
                assertThat(count(text, "/Type /ExtGState")).as("ExtGState objects in the file").isEqualTo(1);
                assertThat(text).contains("/ca 0.50196");
            }
        }
    }

    @Test
    void fiscaNamesAndOrdersExtGStateResourcesByFirstUse() throws Exception {
        byte[] source = fixture("pptx-opacity");
        byte[] output = render(source, PdfBackendType.FISCA).output();

        try (PDDocument pdf = Loader.loadPDF(output)) {
            var resources = pdf.getPage(0).getResources();
            List<String> names = new ArrayList<>();
            resources.getExtGStateNames().forEach(name -> names.add(name.getName()));
            assertThat(names).isNotEmpty();
            assertThat(names).containsExactlyInAnyOrderElementsOf(
                    java.util.stream.IntStream.rangeClosed(1, names.size()).mapToObj(i -> "GS" + i).toList());

            for (COSName name : resources.getExtGStateNames()) {
                COSDictionary state = resources.getExtGState(name).getCOSObject();
                // Only one of the two alphas per state: fill (ca) or stroke (CA).
                assertThat(state.containsKey(COSName.getPDFName("ca")) ^ state.containsKey(COSName.getPDFName("CA")))
                        .isTrue();
            }
        }
    }

    @Test
    void invalidAlphaIsRejectedByBothBackends() {
        for (PdfBackendType type : PdfBackendType.values()) {
            try (var document = PdfBackendFactory.create(type).createDocument()) {
                var canvas = document.addPage(100, 100).canvas();

                for (double bad : new double[]{-0.01, 1.01, Double.NaN, Double.POSITIVE_INFINITY}) {
                    assertThatThrownBy(() -> canvas.setFillAlpha(bad)).as(type + " fill " + bad)
                            .isInstanceOf(IllegalArgumentException.class);
                    assertThatThrownBy(() -> canvas.setStrokeAlpha(bad)).as(type + " stroke " + bad)
                            .isInstanceOf(IllegalArgumentException.class);
                }

                canvas.setFillAlpha(0);
                canvas.setFillAlpha(1);
                canvas.setStrokeAlpha(0.25);
            }
        }
    }

    /** The same font on many text boxes is embedded once for the document. */
    @Test
    void fontIsEmbeddedOncePerDocument() throws Exception {
        byte[] output = render(fixture("pptx-stress"), PdfBackendType.FISCA).output();

        try (PDDocument pdf = Loader.loadPDF(output)) {
            Set<COSDictionary> programs = new HashSet<>();
            Set<String> fontNames = new HashSet<>();

            for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                for (COSName name : pdf.getPage(page).getResources().getFontNames()) {
                    var font = pdf.getPage(page).getResources().getFont(name);
                    fontNames.add(font.getName());
                    programs.add(font.getFontDescriptor().getFontFile2().getCOSObject());
                }
            }

            assertThat(fontNames).hasSize(1);
            assertThat(programs).hasSize(1);
        }

        // RenderFontKit embeds the default family when it loads, used or not (the PDFBox renderer did the same):
        // the file holds the one font the text uses plus that default, and never one copy per text box.
        String text = latin1(output);
        assertThat(count(text, "/FontFile2")).isEqualTo(2);
        assertThat(count(text, "/Subtype /CIDFontType2")).isEqualTo(2);
    }

    /** The picture shared by several shapes is one image object, with one soft mask for the PNG. */
    @Test
    void pictureIsEmbeddedOncePerDocument() throws Exception {
        for (PdfBackendType type : PdfBackendType.values()) {
            byte[] output = render(fixture("pptx-images"), type).output();

            try (PDDocument pdf = Loader.loadPDF(output)) {
                var resources = pdf.getPage(0).getResources();
                Set<COSDictionary> images = new HashSet<>();

                for (COSName name : resources.getXObjectNames()) {
                    images.add(resources.getXObject(name).getCOSObject());
                }

                assertThat(resources.getXObjectNames()).as(type + " names").hasSize(2);
                assertThat(images).as(type + " distinct images").hasSize(2);
            }
        }
    }

    @Test
    void fiscaOutputIsByteIdenticalAcrossRuns() throws Exception {
        try (var files = Files.list(BASELINE)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".pptx")).sorted().toList()) {
                byte[] source = Files.readAllBytes(file);
                assertThat(render(source, PdfBackendType.FISCA).output()).as(file.getFileName().toString())
                        .isEqualTo(render(source, PdfBackendType.FISCA).output());
            }
        }
    }

    @Test
    void concurrentConversionsGiveTheSameOutputAsSequentialOnes() throws Exception {
        List<String> names = List.of("pptx-simple", "pptx-vietnamese", "pptx-opacity", "pptx-groups", "pptx-images",
                "pptx-transform", "pptx-table", "pptx-stress");
        Map<String, byte[]> expected = new java.util.HashMap<>();

        for (String name : names) {
            expected.put(name, render(fixture(name), PdfBackendType.FISCA).output());
        }

        var pool = Executors.newFixedThreadPool(4);

        try {
            Map<String, Future<byte[]>> futures = new java.util.LinkedHashMap<>();

            for (String name : names) {
                byte[] source = fixture(name);
                futures.put(name, pool.submit(() -> render(source, PdfBackendType.FISCA).output()));
            }

            for (var entry : futures.entrySet()) {
                assertThat(entry.getValue().get()).as(entry.getKey()).isEqualTo(expected.get(entry.getKey()));
            }
        } finally {
            pool.shutdownNow();
        }
    }

    /** A face that only exists in a TrueType collection is extracted and embedded on both backends, with no warning. */
    @Test
    void collectionFontIsEmbeddedOnBothBackends() throws Exception {
        Path directory = Files.createTempDirectory("pptx-ttc");

        try {
            byte[] ttf = Files.readAllBytes(Path.of("..", "fixtures", "corpus", "fonts", "NotoSans-Regular.ttf"));
            Path collection = directory.resolve("Collected.ttc");
            Files.write(collection, wrapAsCollection(ttf));
            var catalog = FontCatalog.empty();
            catalog.add(FontProgram.ofCollection("Collected Sans", false, false, 400, collection,
                    "NotoSans-Regular"), 1);
            FontLibrary library = FontLibrary.chain(NotoSansFontSet.fromDirectory(
                    Path.of("..", "fixtures", "corpus", "fonts")), catalog, null, null, java.time.Clock.systemUTC());

            byte[] source = presentation(presentation -> {
                XSLFSlide slide = presentation.createSlide();
                var box = slide.createTextBox();
                box.setAnchor(new Rectangle2D.Double(40, 40, 400, 60));
                box.setText("Tiếng Việt").setFontFamily("Collected Sans");
            });

            for (PdfBackendType type : PdfBackendType.values()) {
                RenderedPdf rendered = new PptxRenderer(library, PdfBackendFactory.create(type)).render(source);
                assertThat(rendered.warnings().stream().map(RenderWarning::code))
                        .as(type.toString()).doesNotContain(PptxRenderer.FONT_SUBSTITUTED_WARNING_CODE);

                try (PDDocument pdf = Loader.loadPDF(rendered.bytes())) {
                    assertThat(new org.apache.pdfbox.text.PDFTextStripper().getText(pdf)).contains("Tiếng Việt");
                    var resources = pdf.getPage(0).getResources();
                    java.util.List<String> fonts = new java.util.ArrayList<>();
                    for (var name : resources.getFontNames()) {
                        fonts.add(resources.getFont(name).getName());
                    }
                    assertThat(fonts).as(type.toString()).anyMatch(font -> font.contains("NotoSans"));
                }
            }
        } finally {
            try (var files = Files.list(directory)) {
                for (Path file : files.toList()) {
                    Files.deleteIfExists(file);
                }
            }
            Files.deleteIfExists(directory);
        }
    }

    /** A single-font TTC: header, then the original file with its table offsets moved past the header. */
    private static byte[] wrapAsCollection(byte[] ttf) {
        int header = 16;
        byte[] out = new byte[ttf.length + header];
        java.nio.ByteBuffer buffer = java.nio.ByteBuffer.wrap(out);
        buffer.put(new byte[]{'t', 't', 'c', 'f'}).putInt(0x00010000).putInt(1).putInt(header);
        System.arraycopy(ttf, 0, out, header, ttf.length);
        int tables = ((ttf[4] & 255) << 8) | (ttf[5] & 255);

        for (int index = 0; index < tables; index++) {
            int at = header + 12 + index * 16 + 8;
            int offset = buffer.getInt(at);
            buffer.putInt(at, offset + header);
        }

        return out;
    }

    private static XSLFAutoShape rectangle(XSLFSlide slide, double x, double y, double width, double height,
            Color fill) {
        XSLFAutoShape shape = slide.createAutoShape();
        shape.setShapeType(ShapeType.RECT);
        shape.setAnchor(new Rectangle2D.Double(x, y, width, height));
        shape.setFillColor(fill);
        shape.setLineColor(null);
        return shape;
    }

    private static byte[] presentation(java.util.function.Consumer<XMLSlideShow> author) {
        return PptxBackendFixtures.bytes(author);
    }

    private static int rgb(BufferedImage image, int x, int y) {
        return image.getRGB(x, y) & 0xFFFFFF;
    }

    private static int count(String text, String needle) {
        return (int) Pattern.compile(Pattern.quote(needle)).matcher(text).results().count();
    }

    /** Nothing in the PPTX path, or anywhere in the core module, may import PDFBox or FontBox. */
    @Test
    void pptxRendererHasNoPdfboxImports() throws Exception {
        String source = Files.readString(Path.of("src/main/java/vn/fisca/pdfmaker/core/PptxRenderer.java"));
        assertThat(source).doesNotContain("org.apache.pdfbox", "org.apache.fontbox", "PdfFontKit", "PdfImages");
    }
}
