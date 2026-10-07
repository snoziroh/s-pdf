package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** What a viewer shows: PDFBox renders the edited output and the pixels are inspected. */
class PdfEditingVisualTest {

    private static final PdfOverlayFont HELVETICA = PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA);

    private static byte[] edited(byte[] source, java.util.function.Consumer<PdfOutputDocument> edit) {
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            edit.accept(output);
            return PdfEditingStructureTest.write(output);
        }
    }

    private static int y(BufferedImage image, double fromBottom) {
        return (int) Math.round(image.getHeight() - fromBottom);
    }

    // ---- isolation -------------------------------------------------------------------------------------------------

    @Test
    void graphicsStateLeftByTheOriginalContentCannotLeakIntoAnOverlay() throws Exception {
        // scaled CTM, clip to a 1x1 area, red fill and 10% alpha, all left open
        byte[] source = Pdfs.onePage("/Resources << /ExtGState << /G 5 0 R >> >>")
                .obj(5, "<< /Type /ExtGState /ca 0.1 /CA 0.1 >>")
                .stream(4, "", TestPdf.latin1("/G gs 1 0 0 rg 0.1 0 0 0.1 0 0 cm 0 0 10 10 re W n"))
                .classic("/Root 1 0 R");
        byte[] out = edited(source, o -> o.page(0).overlay(c -> {
            c.setFillColor(new PdfColor(0, 1, 0));
            c.rectangle(10, 10, 50, 50);
            c.fill();
        }));
        BufferedImage image = Pixels.render(out, 0);
        assertThat(Pixels.isGreen(Pixels.rgb(image, 35, y(image, 35)))).as("opaque green at the requested place").isTrue();
        int[] bounds = Pixels.bounds(image, Pixels::isGreen);
        assertThat(bounds).containsExactly(10, 240, 59, 289);
    }

    @Test
    void anUnderlayCannotChangeTheStateOfTheOriginalAndTheOriginalStaysAboveIt() throws Exception {
        byte[] source = Pdfs.onePage("").stream(4, "", TestPdf.latin1("100 100 50 50 re f")).classic("/Root 1 0 R");
        byte[] out = edited(source, o -> o.page(0).underlay(c -> {
            c.transform(0.5, 0, 0.5, 0.5, 0, 0);
            c.setFillColor(PdfColor.RED);
            c.setFillAlpha(0.5);
            c.rectangle(0, 0, 400, 400);
            c.fill();
        }));
        BufferedImage before = Pixels.render(source, 0);
        BufferedImage after = Pixels.render(out, 0);
        assertThat(Pixels.isDark(Pixels.rgb(after, 125, y(after, 125)))).as("original still black, above the underlay").isTrue();
        assertThat(Pixels.channel(Pixels.rgb(after, 20, y(after, 20)), 16)).isGreaterThan(200);
        assertThat(Pixels.channel(Pixels.rgb(after, 20, y(after, 20)), 8)).as("half-transparent red over white").isBetween(100, 160);
        assertThat(Pixels.differencesOutside(before, after, 0, y(after, 210), 210, after.getHeight()))
                .as("pixels outside the underlay area are exactly the original's").isZero();
    }

    @Test
    void overlaysCoverOrCompositeAndTheLaterOneIsOnTop() throws Exception {
        byte[] source = Pdfs.onePage("").stream(4, "", TestPdf.latin1("60 60 20 20 re f 150 150 20 20 re f"))
                .classic("/Root 1 0 R");
        byte[] out = edited(source, o -> {
            o.page(0).underlay(c -> rect(c, PdfColor.RED, 0, 0, 100, 100));
            o.page(0).underlay(c -> rect(c, new PdfColor(0, 1, 0), 40, 40, 100, 100));
            o.page(0).overlay(c -> rect(c, PdfColor.WHITE, 145, 145, 30, 30));
            o.page(0).overlay(c -> {
                c.setFillAlpha(0.5);
                rect(c, PdfColor.RED, 155, 155, 30, 30);
            });
            o.page(0).overlay(c -> rect(c, PdfColor.RED, 100, 200, 50, 50));
            o.page(0).overlay(c -> rect(c, PdfColor.rgb(0x0000FF), 120, 220, 50, 50));
        });
        BufferedImage image = Pixels.render(out, 0);
        assertThat(Pixels.isRed(Pixels.rgb(image, 20, y(image, 20)))).isTrue();
        assertThat(Pixels.isGreen(Pixels.rgb(image, 120, y(image, 120)))).as("second underlay over the first").isTrue();
        assertThat(Pixels.isDark(Pixels.rgb(image, 70, y(image, 70)))).as("original above all underlays").isTrue();
        assertThat(Pixels.isWhite(Pixels.rgb(image, 152, y(image, 152)))).as("opaque white covers the original").isTrue();
        assertThat(Pixels.channel(Pixels.rgb(image, 160, y(image, 160)), 8)).as("transparent red over white")
                .isBetween(110, 150);
        assertThat(Pixels.isRed(Pixels.rgb(image, 105, y(image, 205)))).isTrue();
        assertThat(Pixels.isBlue(Pixels.rgb(image, 130, y(image, 230)))).as("second overlay over the first").isTrue();
    }

    private static void rect(PdfOverlayCanvas c, PdfColor color, double x, double y, double w, double h) {
        c.saveState();
        c.setFillColor(color);
        c.rectangle(x, y, w, h);
        c.fill();
        c.restoreState();
    }

    // ---- geometry --------------------------------------------------------------------------------------------------

    @Test
    void highLevelContentLandsAtTheDisplayedPlaceForEveryRotationCropBoxOriginAndUserUnit() throws Exception {
        byte[] source = Pdfs.geometry(
                "/MediaBox [0 0 400 300]",
                "/MediaBox [0 0 400 300] /Rotate 90",
                "/MediaBox [0 0 400 300] /Rotate 180",
                "/MediaBox [0 0 400 300] /Rotate 270",
                "/MediaBox [0 0 600 800] /CropBox [50 70 550 730]",
                "/MediaBox [100 200 700 1000]",
                "/MediaBox [0 0 400 300] /UserUnit 2",
                "/MediaBox [-50 -50 450 350] /CropBox [0 0 400 300] /Rotate 90 /UserUnit 2");
        byte[] out = edited(source, o -> {
            stamp(o, PdfColor.RED, PdfPlacement.of(PdfPlacement.Anchor.TOP_RIGHT, 10));
            stamp(o, PdfColor.rgb(0x0000FF), PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_LEFT, 10));
            stamp(o, new PdfColor(0, 1, 0), PdfPlacement.center());
        });
        for (int page = 0; page < 8; page++) {
            BufferedImage image = Pixels.render(out, page);
            int w = image.getWidth();
            int h = image.getHeight();
            int[] red = Pixels.bounds(image, Pixels::isRed);
            int[] blue = Pixels.bounds(image, Pixels::isBlue);
            int[] green = Pixels.bounds(image, Pixels::isGreen);
            String label = "page " + page + " (" + w + "x" + h + ")";
            assertThat(red).as(label + " red").isNotNull();
            assertThat(Pixels.centerX(red)).as(label + " top-right x").isCloseTo(w - 30, within(2.0));
            assertThat(Pixels.centerY(red)).as(label + " top-right y").isCloseTo(30, within(2.0));
            assertThat(Pixels.centerX(blue)).as(label + " bottom-left x").isCloseTo(30, within(2.0));
            assertThat(Pixels.centerY(blue)).as(label + " bottom-left y").isCloseTo(h - 30, within(2.0));
            assertThat(Pixels.centerX(green)).as(label + " centre x").isCloseTo(w / 2.0, within(2.0));
            assertThat(Pixels.centerY(green)).as(label + " centre y").isCloseTo(h / 2.0, within(2.0));
            assertThat(red[2] - red[0] + 1).as(label + " stamp stays 40 wide").isBetween(39, 41);
        }
    }

    private static void stamp(PdfOutputDocument output, PdfColor color, PdfPlacement placement) {
        PdfStamps.add(output, PdfStamps.Options.box(40, 40).withFill(color).withPlacement(placement));
    }

    // ---- text ------------------------------------------------------------------------------------------------------

    @Test
    void aVietnameseWatermarkIsRealUnicodeTextBesideTheOriginalText() throws Exception {
        byte[] source = Fixtures.pdfboxLabelled("Original", 1);
        PdfOverlayFont noto = PdfOverlayFont.trueType(PdfEditingStructureTest.font());
        byte[] out = edited(source, o -> {
            PdfWatermarks.addText(o, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(noto, 30).withColor(PdfColor.RED), 0.5).withRotation(0));
            PdfWatermarks.addText(o, "ĐÃ KÝ ĐIỆN TỬ", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(noto, 14), 1).withRotation(0).withPlacement(
                    PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_CENTER, 40)));
        });
        String text = Oracle.streamText(out, 0);
        assertThat(text).contains("Original 1").contains("TÀI LIỆU MẬT").contains("ĐÃ KÝ ĐIỆN TỬ");
        BufferedImage image = Pixels.render(out, 0);
        int[] ink = Pixels.bounds(image, rgb -> Pixels.channel(rgb, 16) - Pixels.channel(rgb, 8) > 40);
        assertThat(ink).as("half-transparent red text is visible").isNotNull();
        assertThat(Pixels.centerX(ink)).isCloseTo(image.getWidth() / 2.0, within(6.0));
    }

    @Test
    void aRotatedWatermarkIsCenteredAndDrawn() throws Exception {
        byte[] source = Pdfs.geometry("/MediaBox [0 0 400 300]");
        byte[] out = edited(source, o -> PdfWatermarks.addText(o, "CONFIDENTIAL", PdfWatermarks.TextOptions
                .centeredDiagonal(PdfTextStyle.of(HELVETICA, 48).withColor(PdfColor.RED), 1)));
        BufferedImage image = Pixels.render(out, 0);
        int[] red = Pixels.bounds(image, Pixels::isRed);
        assertThat(red).isNotNull();
        assertThat(Pixels.centerX(red)).isCloseTo(200, within(4.0));
        assertThat(Pixels.centerY(red)).isCloseTo(150, within(4.0));
        assertThat(red[2] - red[0]).as("a diagonal text is as tall as it is wide-ish").isGreaterThan(150);
        assertThat(red[3] - red[1]).isGreaterThan(150);
    }

    @Test
    void underlayTextIsExtractedBeforeTheOriginalButAllOfItIsPresent() throws Exception {
        byte[] source = Fixtures.pdfboxLabelled("Original", 1);
        byte[] out = edited(source, o -> PdfWatermarks.addText(o, "UNDER", PdfWatermarks.TextOptions
                .centeredDiagonal(PdfTextStyle.of(HELVETICA, 20), 1).withRotation(0).withLayer(PdfLayer.UNDERLAY)
                .withPlacement(PdfPlacement.of(PdfPlacement.Anchor.TOP_LEFT, 10))));
        assertThat(Oracle.streamText(out, 0)).contains("Original 1").contains("UNDER");
    }

    // ---- images ----------------------------------------------------------------------------------------------------

    @Test
    void aPngKeepsItsAlphaAndMultipliesWithTheWatermarkOpacity() throws Exception {
        byte[] source = Pdfs.geometry("/MediaBox [0 0 200 300]");
        byte[] half = Pixels.png(40, 40, (x, yy) -> x < 20 ? 0xFFFF0000 : 0x00000000);
        byte[] semi = Pixels.png(40, 40, (x, yy) -> 0x80FF0000);
        PdfWatermarks.ImageOptions size80 = PdfWatermarks.ImageOptions.defaults().withSize(80.0, 80.0);

        BufferedImage opaque = Pixels.render(edited(source, o -> PdfWatermarks.addImage(o, PdfOverlayImage.of(half), size80)), 0);
        assertThat(Pixels.isRed(Pixels.rgb(opaque, 80, 150))).as("opaque half").isTrue();
        assertThat(Pixels.isWhite(Pixels.rgb(opaque, 120, 150))).as("transparent half shows the page").isTrue();

        BufferedImage faded = Pixels.render(edited(source,
                o -> PdfWatermarks.addImage(o, PdfOverlayImage.of(half), size80.withOpacity(0.5))), 0);
        assertThat(Pixels.channel(Pixels.rgb(faded, 80, 150), 8)).as("50% of opaque red over white").isBetween(120, 136);
        assertThat(Pixels.isWhite(Pixels.rgb(faded, 120, 150))).isTrue();

        BufferedImage both = Pixels.render(edited(source,
                o -> PdfWatermarks.addImage(o, PdfOverlayImage.of(semi), size80.withOpacity(0.5))), 0);
        assertThat(Pixels.channel(Pixels.rgb(both, 100, 150), 8)).as("alpha 0.5 x opacity 0.5 = 0.25 over white")
                .isBetween(186, 196);
    }

    @Test
    void aJpegIsPassedThroughByteForByte() throws Exception {
        byte[] jpeg = Pixels.jpeg(32, 32, Color.BLUE);
        byte[] out = edited(Pdfs.geometry("/MediaBox [0 0 200 300]"), o -> PdfWatermarks.addImage(o,
                PdfOverlayImage.of(jpeg), PdfWatermarks.ImageOptions.defaults().withSize(60.0, null)));
        try (PdfReadDocument result = PdfReader.open(out)) {
            assertThat(Pdfs.count(result, o -> o instanceof vn.fisca.pdf.core.PdfStream s
                    && java.util.Arrays.equals(s.data(), jpeg)
                    && vn.fisca.pdf.core.PdfName.of("DCTDecode").equals(s.dictionary().get("Filter")))).isEqualTo(1);
        }
        BufferedImage image = Pixels.render(out, 0);
        assertThat(Pixels.isBlue(Pixels.rgb(image, 100, 150))).isTrue();
    }

    // ---- numbers, headers, footers, stamp --------------------------------------------------------------------------

    @Test
    void pageNumbersHeadersAndFootersFollowTheDisplayedPageOnMixedRotatedPages() throws Exception {
        byte[] source = Pdfs.geometry("/MediaBox [0 0 595 842]", "/MediaBox [0 0 792 612]",
                "/MediaBox [0 0 400 300] /Rotate 90", "/MediaBox [0 0 400 300] /Rotate 180 /CropBox [20 20 380 280]");
        PdfOverlayFont noto = PdfOverlayFont.trueType(PdfEditingStructureTest.font());
        PdfTextStyle style = PdfTextStyle.of(noto, 14);
        byte[] out = edited(source, o -> {
            PdfPageNumbers.add(o, PdfPageNumbers.Options.defaults(style)
                    .withFormat(PdfPageNumberFormat.pattern("Trang {page} / {total}", 1)));
            PdfHeadersFooters.add(o, PdfHeadersFooters.Options.of(style,
                    PdfHeadersFooters.Line.center(PdfPageNumberFormat.constant("Tiêu đề")),
                    new PdfHeadersFooters.Line(PdfPageNumberFormat.constant("Trái"), null,
                            PdfPageNumberFormat.constant("Phải"))).withMargins(36, 20, 80));
        });
        for (int page = 0; page < 4; page++) {
            String text = Oracle.streamText(out, page);
            assertThat(text).contains("Trang " + (page + 1) + " / 4").contains("Tiêu đề").contains("Trái").contains("Phải");
            BufferedImage image = Pixels.render(out, page);
            int w = image.getWidth();
            int h = image.getHeight();
            String label = "page " + page;
            int[] header = darkBounds(image, 0, h / 6, 0, w);
            assertThat(header).as(label + " header").isNotNull();
            assertThat(Pixels.centerX(header)).as(label + " header centred").isCloseTo(w / 2.0, within(6.0));
            int[] numberBand = darkBounds(image, h - 50, h - 28, w / 4, 3 * w / 4);
            assertThat(numberBand).as(label + " page number").isNotNull();
            assertThat(Pixels.centerX(numberBand)).isCloseTo(w / 2.0, within(6.0));
            int[] left = darkBounds(image, h - 100, h - 74, 0, w / 3);
            int[] right = darkBounds(image, h - 100, h - 74, 2 * w / 3, w);
            assertThat(left).as(label + " footer left").isNotNull();
            assertThat(right).as(label + " footer right").isNotNull();
            assertThat(left[0]).isBetween(34, 40);
            assertThat(right[2]).isBetween(w - 40, w - 34);
        }
    }

    private static int[] darkBounds(BufferedImage image, int fromY, int toY, int fromX, int toX) {
        BufferedImage region = image.getSubimage(Math.max(0, fromX), Math.max(0, fromY),
                Math.min(image.getWidth(), toX) - Math.max(0, fromX), Math.min(image.getHeight(), toY) - Math.max(0, fromY));
        int[] bounds = Pixels.bounds(region, Pixels::isDark);
        if (bounds == null) {
            return null;
        }
        return new int[]{bounds[0] + Math.max(0, fromX), bounds[1] + Math.max(0, fromY), bounds[2] + Math.max(0, fromX),
                bounds[3] + Math.max(0, fromY)};
    }

    @Test
    void aGenericStampDrawsBackgroundBorderAndCenteredText() throws Exception {
        byte[] out = edited(Pdfs.geometry("/MediaBox [0 0 400 300]"), o -> PdfStamps.add(o, PdfStamps.Options.box(200, 80)
                .withFill(new PdfColor(1, 1, 0)).withBorder(PdfColor.RED, 4)
                .withText(PdfTextStyle.of(HELVETICA, 16), "APPROVED", "2026")));
        BufferedImage image = Pixels.render(out, 0);
        assertThat(Pixels.isRed(Pixels.rgb(image, 102, 150))).as("border").isTrue();
        int yellow = Pixels.rgb(image, 115, 118);
        assertThat(Pixels.channel(yellow, 16)).isGreaterThan(240);
        assertThat(Pixels.channel(yellow, 8)).isGreaterThan(240);
        assertThat(Pixels.channel(yellow, 0)).isLessThan(30);
        int[] ink = Pixels.bounds(image, Pixels::isDark);
        assertThat(ink).isNotNull();
        assertThat(Pixels.centerX(ink)).isCloseTo(200, within(3.0));
        assertThat(Pixels.centerY(ink)).isCloseTo(150, within(3.0));
        assertThat(Oracle.streamText(out, 0)).contains("APPROVED").contains("2026");
    }

    // ---- other sources ---------------------------------------------------------------------------------------------

    @Test
    void annotationsSurviveEditingUnchanged() throws Exception {
        byte[] source = Fixtures.pdfboxFeatures(true);
        byte[] out = edited(source, o -> {
            PdfWatermarks.addText(o, "DRAFT", PdfWatermarks.TextOptions.centeredDiagonal(PdfTextStyle.of(HELVETICA, 40), 0.3));
            PdfPageNumbers.add(o, PdfPageNumbers.Options.defaults(PdfTextStyle.of(HELVETICA, 9)));
        });
        Oracle.assertAnnotationsAndGeometryEqual(source, out);
    }

    @Test
    void modernAndIncrementalSourcesTakeAnOverlayAndPixelsOutsideItAreUnchanged() throws Exception {
        for (byte[] source : List.of(PdfManipulationCorpusTest.xrefStream(), PdfManipulationCorpusTest.hybrid(),
                PdfManipulationCorpusTest.incremental(), Fixtures.pdfboxFeatures(true))) {
            byte[] out = edited(source, o -> PdfPageNumbers.add(o, PdfPageNumbers.Options.defaults(
                    PdfTextStyle.of(HELVETICA, 12)).withPlacement(PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_CENTER, 20))));
            try (PdfReadDocument original = PdfReader.open(source)) {
                for (int page = 0; page < original.pageCount(); page++) {
                    BufferedImage before = Pixels.render(source, page);
                    BufferedImage after = Pixels.render(out, page);
                    int w = after.getWidth();
                    int h = after.getHeight();
                    assertThat(Pixels.differencesOutside(before, after, w / 2 - 40, h - 40, w / 2 + 40, h - 10))
                            .as("page " + page + ": only the number's area changed").isZero();
                    assertThat(Pixels.bounds(after.getSubimage(w / 2 - 40, h - 40, 80, 30), Pixels::isDark))
                            .as("page " + page + ": the number is drawn").isNotNull();
                }
            }
        }
    }
}
