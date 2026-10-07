package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.core.PdfArray;
import vn.fisca.pdf.core.PdfDictionary;
import vn.fisca.pdf.core.PdfIndirectReference;
import vn.fisca.pdf.core.PdfName;
import vn.fisca.pdf.core.PdfObject;
import vn.fisca.pdf.core.PdfStream;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;
import vn.fisca.pdf.reader.UnsupportedPdfFeatureException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Object-level behaviour of page editing: stream composition, byte preservation, copy-on-write resources, naming, versions, limits. */
class PdfEditingStructureTest {

    static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts", "NotoSans-Regular.ttf");

    static byte[] font() throws IOException {
        return Files.readAllBytes(NOTO);
    }

    static byte[] write(PdfOutputDocument output) {
        return Pdfs.run(output::write);
    }

    static String sha(byte[] bytes) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
    }

    static String text(PdfReadDocument document, PdfObject streamReference) {
        return new String(document.decode((PdfStream) document.resolve(streamReference)), StandardCharsets.ISO_8859_1);
    }

    static PdfArray contents(PdfReadDocument document, int page) {
        return (PdfArray) document.resolve(document.page(page).dictionary().get("Contents"));
    }

    private static byte[] threeStreamPage() {
        return Pdfs.onePage("")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents [4 0 R 5 0 R 6 0 R] >>")
                .stream(4, "", TestPdf.latin1("A-content 1 0 0 rg"))
                .stream(5, "", TestPdf.latin1("B-content"))
                .stream(6, "", TestPdf.latin1("C-content 0.5 0 0 0.5 0 0 cm"))
                .classic("/Root 1 0 R");
    }

    @Test
    void contentsAreComposedAsAnArrayWithTheOriginalStreamsBracketedAndUntouched() throws Exception {
        byte[] source = threeStreamPage();
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            output.page(0).underlay(c -> {
                c.setFillColor(PdfColor.RED);
                c.rectangle(0, 0, 10, 10);
                c.fill();
            });
            output.page(0).overlay(c -> {
                c.setFillColor(PdfColor.GRAY);
                c.rectangle(1, 1, 5, 5);
                c.fill();
            });
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                PdfArray sequence = contents(result, 0);
                assertThat(sequence.size()).isEqualTo(7);
                List<PdfObject> items = sequence.items();
                assertThat(text(result, items.get(0))).startsWith("q\n").endsWith("Q\n").contains("rg");
                assertThat(text(result, items.get(1))).isEqualTo("q\n");
                assertThat(text(result, items.get(2))).isEqualTo("A-content 1 0 0 rg");
                assertThat(text(result, items.get(3))).isEqualTo("B-content");
                assertThat(text(result, items.get(4))).isEqualTo("C-content 0.5 0 0 0.5 0 0 cm");
                assertThat(text(result, items.get(5))).isEqualTo("Q\n");
                assertThat(text(result, items.get(6))).startsWith("q\n").endsWith("Q\n");
                for (int i = 2; i <= 4; i++) {
                    assertThat(sha(((PdfStream) result.resolve(items.get(i))).data()))
                            .isEqualTo(sha(document.page(0).contentStreams().get(i - 2).data()));
                }
            }
        }
    }

    @Test
    void severalOverlaysAndUnderlaysKeepInsertionOrder() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 5))) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            for (String name : List.of("U1", "U2")) {
                output.page(0).underlay(c -> c.rectangle(name.charAt(1), 0, 1, 1));
            }
            for (String name : List.of("O1", "O2", "O3")) {
                output.page(0).overlay(c -> c.rectangle(name.charAt(1), 0, 1, 1));
            }
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                List<PdfObject> items = contents(result, 0).items();
                assertThat(items).hasSize(8);
                // 'U1' -> rectangle at x = '1' (49) etc.: the first operand identifies the stream
                assertThat(text(result, items.get(0))).contains("49 0 1 1 re");
                assertThat(text(result, items.get(1))).contains("50 0 1 1 re");
                assertThat(text(result, items.get(2))).isEqualTo("q\n");
                assertThat(text(result, items.get(4))).isEqualTo("Q\n");
                assertThat(text(result, items.get(5))).contains("49 0 1 1 re");
                assertThat(text(result, items.get(6))).contains("50 0 1 1 re");
                assertThat(text(result, items.get(7))).contains("51 0 1 1 re");
            }
        }
    }

    @Test
    void aPageWithoutContentsGetsOnlyTheAddedStreamsAndNoDanglingReference() {
        byte[] source = Pdfs.onePage("").obj(3, "<< /Type /Page /Parent 2 0 R >>").classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            output.page(0).underlay(c -> c.rectangle(0, 0, 1, 1));
            output.page(0).overlay(c -> c.rectangle(2, 2, 1, 1));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                List<PdfObject> items = contents(result, 0).items();
                assertThat(items).hasSize(2);
                assertThat(items).allSatisfy(item -> assertThat(result.resolve(item)).isInstanceOf(PdfStream.class));
            }
        }
    }

    @Test
    void aVectorOnlyOverlayAddsNoResourcesToAPageThatHasNone() {
        byte[] source = Pdfs.onePage("").classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            output.page(0).overlay(c -> {
                c.setFillColor(PdfColor.RED);
                c.rectangle(0, 0, 10, 10);
                c.fill();
            });
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                assertThat(result.page(0).dictionary().get("Resources")).isNull();
            }
        }
    }

    @Test
    void resourcesAreCopiedOnWriteSoOtherPagesSharingThemAreUntouched() throws Exception {
        byte[] source = TestPdf.create()
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R 4 0 R] /Count 2 /MediaBox [0 0 200 300] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R /Contents 5 0 R /Resources 20 0 R >>")
                .obj(4, "<< /Type /Page /Parent 2 0 R /Contents 5 0 R /Resources 20 0 R >>")
                .stream(5, "", TestPdf.latin1("BT /F1 12 Tf (x) Tj ET"))
                .obj(20, "<< /Font 30 0 R /XObject 31 0 R /ExtGState << /G0 32 0 R >> >>")
                .obj(30, "<< /F1 33 0 R >>")
                .obj(31, "<< >>")
                .obj(32, "<< /Type /ExtGState /ca 1 >>")
                .obj(33, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>")
                .classic("/Root 1 0 R");
        byte[] png = Pixels.png(8, 8, (x, y) -> 0xFF00FF00);
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            assertThat(output.page(0)).isNotNull();
            PdfWatermarks.addImage(output, PdfOverlayImage.of(png), PdfWatermarks.ImageOptions.defaults()
                    .withPages(PdfPageSelector.first()));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                PdfObject first = result.page(0).dictionary().get("Resources");
                PdfObject second = result.page(1).dictionary().get("Resources");
                assertThat(first).as("page 0 now has its own resources").isNotEqualTo(second);
                PdfDictionary firstResources = (PdfDictionary) result.resolve(first);
                PdfDictionary secondResources = (PdfDictionary) result.resolve(second);
                PdfDictionary firstImages = (PdfDictionary) result.resolve(firstResources.get("XObject"));
                PdfDictionary secondImages = (PdfDictionary) result.resolve(secondResources.get("XObject"));
                assertThat(firstImages.entries()).hasSize(1);
                assertThat(secondImages.entries()).as("the other page did not receive the watermark image").isEmpty();
                // the font dictionary and its font object stay structurally shared
                assertThat(result.resolve(firstResources.get("Font"))).isEqualTo(result.resolve(secondResources.get("Font")));
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(1);
            }
        }
    }

    @Test
    void newResourceNamesNeverCollideWithExistingOnes() throws Exception {
        byte[] source = Pdfs.onePage("/Resources << /Font << /F1 5 0 R /F2 5 0 R /FiscaF1 5 0 R >> "
                        + "/XObject << /Im1 6 0 R /FiscaIm1 6 0 R >> /ExtGState << /GS1 7 0 R >> >>")
                .obj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Courier >>")
                .stream(6, "/Type /XObject /Subtype /Form /BBox [0 0 1 1]", TestPdf.latin1("q Q"))
                .obj(7, "<< /Type /ExtGState /ca 0.9 >>")
                .classic("/Root 1 0 R");
        byte[] png = Pixels.png(4, 4, (x, y) -> 0x80FF0000);
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            output.page(0).overlay(c -> {
                c.setFillAlpha(0.5);
                c.beginText();
                c.setFont(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 10);
                c.showText("x");
                c.endText();
                c.drawImage(PdfOverlayImage.of(png), 0, 0, 10, 10);
            });
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                PdfDictionary resources = (PdfDictionary) result.resolve(result.page(0).dictionary().get("Resources"));
                assertThat(names(result, resources, "Font")).containsExactly("F1", "F2", "FiscaF1", "FiscaF2");
                assertThat(names(result, resources, "XObject")).containsExactly("Im1", "FiscaIm1", "FiscaIm2");
                assertThat(names(result, resources, "ExtGState")).containsExactly("GS1", "FiscaGS1");
                String added = text(result, contents(result, 0).items().get(contents(result, 0).size() - 1));
                assertThat(added).contains("/FiscaF2").contains("/FiscaIm2").contains("/FiscaGS1");
            }
        }
    }

    private static List<String> names(PdfReadDocument document, PdfDictionary resources, String category) {
        return ((PdfDictionary) document.resolve(resources.get(category))).entries().keySet().stream()
                .map(PdfName::value).toList();
    }

    @Test
    void aDirectResourcesDictionaryIsSupportedToo() {
        byte[] source = Pdfs.onePage("/Resources << /Font << /F1 5 0 R >> >>")
                .obj(5, "<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>").classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfWatermarks.addText(output, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 40), 0.5));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                PdfDictionary resources = (PdfDictionary) result.resolve(result.page(0).dictionary().get("Resources"));
                assertThat(names(result, resources, "Font")).containsExactly("F1", "FiscaF1");
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "Font"))).isEqualTo(2);
            }
        }
    }

    @Test
    void fontsImagesAndAlphaStatesAreCreatedOncePerDocumentAcrossManyPages() throws Exception {
        byte[] png = Pixels.png(16, 16, (x, y) -> 0x80FF0000);
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(100, 3))) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfOverlayFont ttf = PdfOverlayFont.trueType(font());
            PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(ttf, 30), 0.25));
            PdfWatermarks.addImage(output, PdfOverlayImage.of(png), PdfWatermarks.ImageOptions.defaults().withOpacity(0.25));
            // a second font object built from the same bytes is the same font in this document
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(PdfOverlayFont.trueType(font()), 9)));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Type0"))).isEqualTo(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "FontDescriptor"))).isEqualTo(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Image"))).isEqualTo(2); // image + its soft mask
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "ExtGState"))).isEqualTo(1);
            }
        }
    }

    @Test
    void sameOperationsGiveByteIdenticalOutput() throws Exception {
        byte[] source = Pdfs.pages(5, 3);
        byte[] png = Pixels.png(16, 16, (x, y) -> 0x80FF0000);
        byte[][] runs = new byte[2][];
        for (int run = 0; run < 2; run++) {
            try (PdfReadDocument document = PdfReader.open(source)) {
                PdfOutputDocument output = PdfManipulation.edit(document);
                PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                        PdfTextStyle.of(PdfOverlayFont.trueType(font()), 30), 0.25));
                PdfWatermarks.addImage(output, PdfOverlayImage.of(png), PdfWatermarks.ImageOptions.defaults());
                PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(
                        PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.TIMES_ROMAN), 9)));
                output.metadata().title("Tiêu đề");
                runs[run] = write(output);
            }
        }
        assertThat(runs[1]).isEqualTo(runs[0]);
    }

    @Test
    void theSourceMayBeClosedBeforeEditingContinuesAndBeforeWriting() throws Exception {
        PdfReadDocument document = PdfReader.open(Pdfs.pages(3, 3));
        PdfOutputDocument output = PdfManipulation.edit(document);
        document.close();
        PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                PdfTextStyle.of(PdfOverlayFont.trueType(font()), 30), 0.5));
        try (PdfReadDocument result = PdfReader.open(write(output))) {
            assertThat(result.pageCount()).isEqualTo(3);
            assertThat(contents(result, 2).size()).isEqualTo(4);
        }
    }

    // ---- versions --------------------------------------------------------------------------------------------------

    private static byte[] versioned(String header) {
        return TestPdf.create().header(header)
                .obj(1, "<< /Type /Catalog /Pages 2 0 R >>")
                .obj(2, "<< /Type /Pages /Kids [3 0 R] /Count 1 /MediaBox [0 0 200 200] >>")
                .obj(3, "<< /Type /Page /Parent 2 0 R >>").classic("/Root 1 0 R");
    }

    private static String header(byte[] pdf) {
        return new String(pdf, 0, 8, StandardCharsets.ISO_8859_1);
    }

    @Test
    void transparencyRaisesTheVersionToAtLeastOnePointFourAndNothingEverLowersIt() throws Exception {
        String old = "%PDF-1.3\n%âãÏÓ\n";
        PdfOverlayFont helvetica = PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA);
        try (PdfReadDocument document = PdfReader.open(versioned(old))) {
            PdfOutputDocument opaque = PdfManipulation.edit(document);
            PdfWatermarks.addText(opaque, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(helvetica, 20), 1));
            assertThat(header(write(opaque))).isEqualTo("%PDF-1.3");

            PdfOutputDocument alpha = PdfManipulation.edit(document);
            PdfWatermarks.addText(alpha, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(helvetica, 20), 0.5).withPages(PdfPageSelector.all()));
            assertThat(header(write(alpha))).isEqualTo("%PDF-1.4");

            PdfOutputDocument image = PdfManipulation.edit(document);
            PdfWatermarks.addImage(image, PdfOverlayImage.of(Pixels.png(4, 4, (x, y) -> 0x80FF0000)),
                    PdfWatermarks.ImageOptions.defaults());
            assertThat(header(write(image))).isEqualTo("%PDF-1.4");

            PdfOutputDocument opaqueImage = PdfManipulation.edit(document);
            PdfWatermarks.addImage(opaqueImage, PdfOverlayImage.of(Pixels.png(4, 4, (x, y) -> 0xFFFF0000)),
                    PdfWatermarks.ImageOptions.defaults());
            assertThat(header(write(opaqueImage)))
                    .as("an opaque PNG has no soft mask, so no transparency feature is used").isEqualTo("%PDF-1.3");
        }
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 1))) {
            PdfOutputDocument alpha = PdfManipulation.edit(document);
            PdfWatermarks.addText(alpha, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(helvetica, 20), 0.5));
            assertThat(header(write(alpha))).isEqualTo("%PDF-1.7");
        }
    }

    // ---- policies retained from 6B ---------------------------------------------------------------------------------

    @Test
    void formsAndOptionalContentPoliciesStillApplyWhenEditing() {
        byte[] form = Pdfs.onePage("/Annots [5 0 R]")
                .obj(5, "<< /Type /Annot /Subtype /Widget /FT /Tx /T (a) /Rect [0 0 10 10] >>").classic("/Root 1 0 R");
        byte[] layers = Pdfs.onePage("/Resources << /Properties << /MC0 5 0 R >> >>")
                .obj(5, "<< /Type /OCG /Name (L) >>").classic("/Root 1 0 R");
        try (PdfReadDocument a = PdfReader.open(form); PdfReadDocument b = PdfReader.open(layers)) {
            assertThatThrownBy(() -> PdfManipulation.edit(a)).isInstanceOf(UnsupportedPdfFeatureException.class);
            assertThatThrownBy(() -> PdfManipulation.edit(b)).isInstanceOf(UnsupportedPdfFeatureException.class);
        }
    }

    // ---- invalid and hostile requests ------------------------------------------------------------------------------

    @Test
    void invalidArgumentsFailClearlyAndLeaveThePageUnchanged() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(2, 3))) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfOverlayFont helvetica = PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA);
            assertThatThrownBy(() -> output.page(2)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(-1)).isInstanceOf(IllegalArgumentException.class);
            for (double bad : new double[]{-0.1, 1.1, Double.NaN, Double.POSITIVE_INFINITY}) {
                assertThatThrownBy(() -> PdfWatermarks.TextOptions.centeredDiagonal(PdfTextStyle.of(helvetica, 10), bad))
                        .isInstanceOf(IllegalArgumentException.class);
                assertThatThrownBy(() -> output.page(0).overlay(c -> c.setFillAlpha(bad)))
                        .isInstanceOf(IllegalArgumentException.class);
            }
            assertThatThrownBy(() -> PdfTextStyle.of(helvetica, -1)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfTextStyle.of(helvetica, Double.NaN)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.rectangle(Double.NaN, 0, 1, 1)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.transform(1, 0, 0, 1, Double.POSITIVE_INFINITY, 0)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.setFont(helvetica, -3)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.drawImage(PdfOverlayImage.of(
                    Pixels.png(2, 2, (x, y) -> 0xFF000000)), 0, 0, 0, 5))).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> PdfOverlayImage.of(new byte[]{1, 2, 3, 4, 5, 6, 7, 8}))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.restoreState()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("saveState");
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.saveState()))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("unrestored");
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.showText("x")))
                    .isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> {
                c.beginText();
                c.setFont(helvetica, 10);
                c.showText("Việt");
            })).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("TrueType");
            assertThatThrownBy(() -> PdfWatermarks.addText(output, "", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(helvetica, 10), 0.5))).isInstanceOf(IllegalArgumentException.class);
            // every failure above rolled the page back: nothing was added
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                assertThat(result.page(0).contentStreams()).hasSize(1);
                assertThat(result.page(0).dictionary().get("Contents")).isInstanceOf(PdfIndirectReference.class);
            }
        }
    }

    @Test
    void aCanvasCannotBeUsedOutsideItsCallbackAndCallbacksCannotReenterThePage() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 3))) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfOverlayCanvas[] kept = new PdfOverlayCanvas[1];
            output.page(0).overlay(c -> kept[0] = c);
            assertThatThrownBy(() -> kept[0].rectangle(0, 0, 1, 1)).isInstanceOf(IllegalStateException.class);
            assertThatThrownBy(() -> output.page(0).overlay(c -> output.page(0).overlay(d -> d.rectangle(0, 0, 1, 1))))
                    .isInstanceOf(IllegalStateException.class);
        }
    }

    @Test
    void limitsStopAHostileNumberOfOverlaysHugeTextAndHugeResources() throws Exception {
        PdfManipulationLimits limits = new PdfManipulationLimits(5_000_000, 1L << 30, 1000, 1000, 100, 1000, 100_000, 10_000);
        PdfManipulationOptions options = new PdfManipulationOptions(PdfImportPolicy.defaults(), limits);
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 3))) {
            PdfOutputDocument output = PdfManipulation.edit(document, options);
            for (int i = 0; i < 100; i++) {
                output.page(0).overlay(c -> c.rectangle(0, 0, 1, 1));
            }
            assertThatThrownBy(() -> output.page(0).overlay(c -> c.rectangle(0, 0, 1, 1)))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("at most 100");

            PdfOutputDocument second = PdfManipulation.edit(document, options);
            assertThatThrownBy(() -> second.page(0).overlay(c -> {
                c.beginText();
                c.setFont(PdfOverlayFont.standard(PdfOverlayFont.Standard.COURIER), 10);
                c.showText("x".repeat(5000));
            })).isInstanceOf(PdfImportLimitExceededException.class);

            PdfOutputDocument third = PdfManipulation.edit(document, options);
            assertThatThrownBy(() -> third.page(0).overlay(c -> c.setFont(PdfOverlayFont.trueType(fontBytes()), 10)))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("fonts");
            byte[] noise = new byte[200];
            new Random(1).nextBytes(noise);
            PdfOutputDocument fourth = PdfManipulation.edit(document, options);
            assertThatThrownBy(() -> fourth.page(0).overlay(c -> c.drawImage(PdfOverlayImage.of(
                    Pixels.png(200, 200, (x, y) -> 0xFF000000 | (x * 2) << 16 | y)), 0, 0, 10, 10)))
                    .isInstanceOf(PdfImportLimitExceededException.class).hasMessageContaining("images");
        }
    }

    private static byte[] fontBytes() {
        try {
            return font();
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    @Test
    void aHundredThousandOverlayRequestsAreRefusedWithinTheDefaultLimitWithoutHanging() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(1, 3))) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            long start = System.nanoTime();
            assertThatThrownBy(() -> {
                for (int i = 0; i < 100_000; i++) {
                    output.page(0).overlay(c -> c.rectangle(0, 0, 1, 1));
                }
            }).isInstanceOf(PdfImportLimitExceededException.class);
            assertThat((System.nanoTime() - start) / 1_000_000_000.0).isLessThan(30);
        }
    }

    @Test
    void mixedGeneratedAndImportedPagesAreBothEditable() {
        try (PdfReadDocument document = PdfReader.open(Pdfs.pages(2, 3))) {
            PdfOutputDocument output = new PdfOutputDocument();
            output.importPage(document, 0);
            ByteArrayOutputStream ignored = new ByteArrayOutputStream();
            var content = output.addObject(PdfStream.of(PdfDictionary.empty(), TestPdf.latin1("0 0 m 9 9 l S")));
            output.appendPage(PdfDictionary.builder().put("MediaBox", PdfArray.ofNumbers(0, 0, 100, 100))
                    .put("Contents", content).build());
            output.importPage(document, 1);
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(
                    PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 8)));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                assertThat(result.pageCount()).isEqualTo(3);
                for (int i = 0; i < 3; i++) {
                    assertThat(contents(result, i).size()).isEqualTo(i == 1 ? 1 + 1 + 1 + 1 : 4);
                }
                assertThat(Map.of("n", ignored.size())).containsEntry("n", 0);
            }
        }
    }

    @Test
    void unsupportedStreamFiltersAreNeverDecodedSoTheyDoNotBlockEditing() throws Exception {
        byte[] odd = new byte[300];
        new Random(8).nextBytes(odd);
        byte[] source = Pdfs.onePage("/Resources << /XObject << /X 5 0 R >> >>")
                .stream(4, "/Filter [/ASCII85Decode /LZWDecode /Future]", odd)
                .stream(5, "/Subtype /Image /Width 1 /Height 1 /Filter /JPXDecode", odd)
                .classic("/Root 1 0 R");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfWatermarks.addText(output, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 20), 0.5));
            try (PdfReadDocument result = PdfReader.open(write(output))) {
                PdfStream original = (PdfStream) result.resolve(contents(result, 0).items().get(1));
                assertThat(original.data()).isEqualTo(odd);
                assertThat(original.dictionary().get("Filter")).isInstanceOf(PdfArray.class);
                assertThat(Pdfs.count(result, o -> o instanceof PdfStream s && Arrays.equals(s.data(), odd))).isEqualTo(2);
            }
        }
    }

    @Test
    void incrementalSourcesProduceOneCleanRevisionWithTheLatestStatePlusTheOverlay() {
        try (PdfReadDocument document = PdfReader.open(PdfManipulationCorpusTest.incremental())) {
            assertThat(document.revisionCount()).isEqualTo(2);
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(
                    PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 8)));
            byte[] bytes = write(output);
            try (PdfReadDocument result = PdfReader.open(bytes)) {
                assertThat(result.revisionCount()).isEqualTo(1);
                assertThat(result.pageCount()).isEqualTo(5);
                assertThat(text(result, contents(result, 0).items().get(1))).isEqualTo("0 0 m 150 250 l S");
            }
        }
    }

    @Test
    void pageGeometryIsReadFromTheOutputPage() {
        byte[] source = Pdfs.geometry(
                "/MediaBox [0 0 600 800] /CropBox [50 70 550 730]",
                "/MediaBox [100 200 700 1000] /Rotate 90",
                "/MediaBox [0 0 100 100] /CropBox [-50 -50 500 500] /Rotate 450 /UserUnit 2");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfPageGeometry a = output.page(0).geometry();
            assertThat(a.visibleWidth()).isEqualTo(500);
            assertThat(a.visibleHeight()).isEqualTo(660);
            PdfPageGeometry b = output.page(1).geometry();
            assertThat(b.rotation()).isEqualTo(90);
            assertThat(b.visibleWidth()).isEqualTo(800);
            assertThat(b.visibleHeight()).isEqualTo(600);
            PdfPageGeometry c = output.page(2).geometry();
            assertThat(c.cropBox().width()).as("the CropBox is clipped to the MediaBox").isEqualTo(100);
            assertThat(c.rotation()).isEqualTo(90);
            assertThat(c.userUnit()).isEqualTo(2);
            assertThat(new PdfIndirectReference(1).number()).isEqualTo(1);
        }
    }
}
