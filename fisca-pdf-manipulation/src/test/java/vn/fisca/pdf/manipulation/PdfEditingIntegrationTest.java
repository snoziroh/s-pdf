package vn.fisca.pdf.manipulation;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/** Editing across the whole corpus, composed with merge and split, at scale, and the manual-inspection artifacts. */
class PdfEditingIntegrationTest {

    private static final Path ARTIFACTS = Path.of("target", "generated-pdf-manipulation");

    static Stream<String> names() throws Exception {
        return PdfManipulationCorpusTest.names();
    }

    private static PdfOverlayFont noto() throws Exception {
        return PdfOverlayFont.trueType(PdfEditingStructureTest.font());
    }

    /** Watermark + numbers + header/footer + stamp: everything at once, on a real document. */
    private static byte[] everything(byte[] source) throws Exception {
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfOverlayFont font = noto();
            PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(font, 48).withColor(PdfColor.RED), 0.25));
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(font, 9))
                    .withFormat(PdfPageNumberFormat.pattern("Trang {page} / {total}", 1)));
            PdfHeadersFooters.add(output, PdfHeadersFooters.Options.of(PdfTextStyle.of(font, 8),
                    PdfHeadersFooters.Line.center(PdfPageNumberFormat.constant("Fisca")), null).withMargins(36, 20, 36));
            PdfStamps.add(output, PdfStamps.Options.box(90, 30).withBorder(PdfColor.RED, 1)
                    .withText(PdfTextStyle.of(font, 9).withColor(PdfColor.RED), "ĐÃ KÝ ĐIỆN TỬ")
                    .withPlacement(PdfPlacement.of(PdfPlacement.Anchor.TOP_RIGHT, 20)).withPages(PdfPageSelector.first()));
            return PdfEditingStructureTest.write(output);
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("names")
    void everyCorpusInputCanBeEditedAndStaysThePageItWas(String name) throws Exception {
        byte[] source = PdfManipulationCorpusTest.inputs().get(name);
        byte[] out = everything(source);
        Oracle.assertAnnotationsAndGeometryEqual(source, out);
        try (PdfReadDocument original = PdfReader.open(source); PdfReadDocument edited = PdfReader.open(out)) {
            assertThat(edited.pageCount()).isEqualTo(original.pageCount());
            assertThat(edited.revisionCount()).isEqualTo(1);
            assertThat(edited.info().title()).isEqualTo(original.info().title());
            for (int page = 0; page < edited.pageCount(); page++) {
                assertThat(edited.page(page).mediaBox()).isEqualTo(original.page(page).mediaBox());
                assertThat(edited.page(page).rotation()).isEqualTo(original.page(page).rotation());
                assertThat(Oracle.streamText(out, page)).contains("Trang " + (page + 1) + " / " + edited.pageCount());
            }
        }
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("names")
    void pixelsOutsideTheAddedNumberAreExactlyTheOriginals(String name) throws Exception {
        byte[] source = PdfManipulationCorpusTest.inputs().get(name);
        byte[] out;
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(
                            PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 12))
                    .withPlacement(PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_CENTER, 20)));
            out = PdfEditingStructureTest.write(output);
        }
        try (PdfReadDocument original = PdfReader.open(source)) {
            for (int page = 0; page < original.pageCount(); page++) {
                BufferedImage before = Pixels.render(source, page);
                BufferedImage after = Pixels.render(out, page);
                int w = after.getWidth();
                int h = after.getHeight();
                assertThat(Pixels.differencesOutside(before, after, w / 2 - 30, h - 40, w / 2 + 30, h - 10))
                        .as(name + " page " + page).isZero();
            }
        }
    }

    @Test
    void mergeThenWatermarkThenNumberEveryPage() throws Exception {
        byte[] docx = PdfManipulationCorpusTest.inputs().get("fisca docx");
        byte[] xlsx = PdfManipulationCorpusTest.inputs().get("fisca xlsx");
        byte[] pptx = PdfManipulationCorpusTest.inputs().get("fisca pptx");
        byte[] merged;
        try (PdfReadDocument a = PdfReader.open(docx); PdfReadDocument b = PdfReader.open(xlsx);
             PdfReadDocument c = PdfReader.open(pptx)) {
            merged = Pdfs.run(o -> PdfManipulation.merge(List.of(a, b, c), o));
        }
        byte[] out = everything(merged);
        try (PdfReadDocument result = PdfReader.open(out)) {
            assertThat(result.pageCount()).isGreaterThanOrEqualTo(3);
            for (int page = 0; page < result.pageCount(); page++) {
                String text = Oracle.streamText(out, page);
                assertThat(text).contains("Trang " + (page + 1) + " / " + result.pageCount());
                // PDFBox breaks 45-degree text into several lines; the letters are all there
                assertThat(text.replaceAll("\\s+", "")).contains("TÀILIỆUMẬT");
            }
            try (PdfReadDocument before = PdfReader.open(merged)) {
                assertThat(Pdfs.count(result, o -> Pdfs.hasSubtype(o, "Type0")) - Pdfs.count(before, o -> Pdfs.hasSubtype(o, "Type0")))
                        .as("exactly one font added for all pages").isEqualTo(1);
            }
        }
    }

    @Test
    void splitThenStampEachPartDifferently() throws Exception {
        byte[] source = PdfManipulationCorpusTest.inputs().get("frozen xlsx multipage");
        List<byte[]> parts = new ArrayList<>();
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfManipulation.splitEvery(document, 1, (part, range) -> new ByteArrayOutputStream() {
                @Override
                public void close() throws java.io.IOException {
                    super.close();
                    parts.add(toByteArray());
                }
            });
        }
        assertThat(parts.size()).isGreaterThan(1);
        for (int i = 0; i < parts.size(); i++) {
            int part = i;
            try (PdfReadDocument document = PdfReader.open(parts.get(i))) {
                PdfOutputDocument output = PdfManipulation.edit(document);
                PdfStamps.add(output, PdfStamps.Options.box(120, 30).withBorder(PdfColor.RED, 1)
                        .withText(PdfTextStyle.of(PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA), 10),
                                "PART " + (part + 1))
                        .withPlacement(PdfPlacement.of(PdfPlacement.Anchor.TOP_LEFT, 10)));
                byte[] stamped = PdfEditingStructureTest.write(output);
                assertThat(Oracle.streamText(stamped, 0)).contains("PART " + (part + 1));
            }
        }
    }

    @Test
    void aThousandPagesGetOneSharedFontAndSharedStatesAndNumbers() throws Exception {
        List<PdfReadDocument> documents = new ArrayList<>();
        byte[] merged;
        try {
            for (int d = 0; d < 50; d++) {
                documents.add(PdfReader.open(Pdfs.pages(20, d + 1)));
            }
            merged = Pdfs.run(o -> PdfManipulation.merge(documents, o));
        } finally {
            documents.forEach(PdfReadDocument::close);
        }
        try (PdfReadDocument document = PdfReader.open(merged)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(noto(), 10))
                    .withFormat(PdfPageNumberFormat.pattern("{page}/{total}", 1)));
            PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(noto(), 30), 0.2));
            byte[] out = PdfEditingStructureTest.write(output);
            try (PdfReadDocument result = PdfReader.open(out)) {
                assertThat(result.pageCount()).isEqualTo(1000);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "FontDescriptor"))).isEqualTo(1);
                assertThat(Pdfs.count(result, o -> Pdfs.hasType(o, "ExtGState"))).isEqualTo(1);
            }
            assertThat(Oracle.streamText(out, 999)).contains("1000/1000");
        }
    }

    @Test
    void editingInAChildJvmWithASmallHeapNeedsNoWholeFileBuffering(@TempDir Path directory) throws Exception {
        String java = Path.of(System.getProperty("java.home"), "bin", "java").toString();
        Process process = new ProcessBuilder(java, "-Xmx256m", "-cp", System.getProperty("java.class.path"),
                EditMemoryProbe.class.getName(), directory.toString(), PdfEditingStructureTest.NOTO.toString())
                .redirectErrorStream(true).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        assertThat(process.waitFor()).as(output).isZero();
        System.out.println("[edit-memory] " + output.trim());
        assertThat(output).contains("pages=1000");
    }

    @Test
    void roughCostOfEditingAHundredPages() throws Exception {
        byte[] source = Pdfs.pages(100, 3);
        PdfOverlayFont font = noto();
        String[] labels = {"import only", "import + page numbers", "import + text watermark"};
        for (int mode = 0; mode < 3; mode++) {
            long best = Long.MAX_VALUE;
            int size = 0;
            for (int repeat = 0; repeat < 3; repeat++) {
                long start = System.nanoTime();
                try (PdfReadDocument document = PdfReader.open(source)) {
                    PdfOutputDocument output = PdfManipulation.edit(document);
                    if (mode == 1) {
                        PdfPageNumbers.add(output, PdfPageNumbers.Options.defaults(PdfTextStyle.of(font, 10)));
                    } else if (mode == 2) {
                        PdfWatermarks.addText(output, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                                PdfTextStyle.of(font, 30), 0.3));
                    }
                    size = PdfEditingStructureTest.write(output).length;
                }
                best = Math.min(best, System.nanoTime() - start);
            }
            System.out.printf("[edit-perf] 100 pages, %s: %d ms, %d bytes%n", labels[mode], best / 1_000_000, size);
        }
    }

    // ---- artifacts -------------------------------------------------------------------------------------------------

    private static void write(String name, byte[] bytes) throws Exception {
        Files.createDirectories(ARTIFACTS);
        Files.write(ARTIFACTS.resolve(name), bytes);
    }

    @Test
    void writesTheEditingArtifacts() throws Exception {
        byte[] docx = PdfManipulationCorpusTest.inputs().get("fisca docx");
        byte[] xlsx = PdfManipulationCorpusTest.inputs().get("fisca xlsx");
        byte[] pptx = PdfManipulationCorpusTest.inputs().get("fisca pptx");
        PdfOverlayFont font = noto();
        PdfOverlayFont helvetica = PdfOverlayFont.standard(PdfOverlayFont.Standard.HELVETICA);

        write("overlay-text.pdf", edit(docx, o -> o.page(0).overlay(c -> {
            c.setFillColor(PdfColor.RED);
            c.beginText();
            c.setFont(helvetica, 18);
            c.setTextMatrix(1, 0, 0, 1, 72, 72);
            c.showText("Overlay text drawn on page 1");
            c.endText();
        })));
        write("underlay-text.pdf", edit(docx, o -> o.page(0).underlay(c -> {
            c.setFillColor(new PdfColor(0.8, 0.9, 1));
            c.rectangle(36, 36, 200, 60);
            c.fill();
            c.setFillColor(PdfColor.GRAY);
            c.beginText();
            c.setFont(helvetica, 24);
            c.setTextMatrix(1, 0, 0, 1, 48, 56);
            c.showText("Underlay text");
            c.endText();
        })));
        write("watermark-vietnamese.pdf", edit(docx, o -> {
            PdfWatermarks.addText(o, "TÀI LIỆU MẬT", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(font, 60).withColor(PdfColor.RED), 0.25));
            PdfWatermarks.addText(o, "ĐÃ KÝ ĐIỆN TỬ", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(font, 16), 1).withRotation(0).withPlacement(
                    PdfPlacement.of(PdfPlacement.Anchor.BOTTOM_LEFT, 36)));
        }));
        byte[] logo = Pixels.png(64, 64, (x, y) -> ((x / 8 + y / 8) % 2 == 0) ? 0xC0FF0000 : 0x400000FF);
        write("watermark-image.pdf", edit(docx, o -> PdfWatermarks.addImage(o, PdfOverlayImage.of(logo),
                PdfWatermarks.ImageOptions.defaults().withSize(200.0, null).withOpacity(0.6).withRotation(20))));
        write("watermark-rotated-pages.pdf", edit(Pdfs.geometry("/MediaBox [0 0 595 842]", "/MediaBox [0 0 792 612]",
                "/MediaBox [0 0 400 300] /Rotate 90", "/MediaBox [0 0 400 300] /Rotate 180",
                "/MediaBox [0 0 600 800] /CropBox [50 70 550 730]", "/MediaBox [0 0 400 300] /Rotate 270 /UserUnit 2"), o -> {
            PdfWatermarks.addText(o, "WATERMARK", PdfWatermarks.TextOptions.centeredDiagonal(
                    PdfTextStyle.of(helvetica, 36).withColor(PdfColor.GRAY), 0.5));
            PdfStamps.add(o, PdfStamps.Options.box(40, 40).withFill(PdfColor.RED)
                    .withPlacement(PdfPlacement.of(PdfPlacement.Anchor.TOP_RIGHT, 10)));
            PdfPageNumbers.add(o, PdfPageNumbers.Options.defaults(PdfTextStyle.of(helvetica, 12)));
        }));
        write("page-numbers.pdf", edit(xlsx, o -> PdfPageNumbers.add(o, PdfPageNumbers.Options.defaults(
                PdfTextStyle.of(font, 10)).withFormat(PdfPageNumberFormat.pattern("Trang {page} / {total}", 1)))));
        write("header-footer.pdf", edit(xlsx, o -> PdfHeadersFooters.add(o, PdfHeadersFooters.Options.of(
                PdfTextStyle.of(font, 9), new PdfHeadersFooters.Line(PdfPageNumberFormat.constant("Báo cáo"), null,
                        PdfPageNumberFormat.pattern("{page}", 1)),
                PdfHeadersFooters.Line.center(PdfPageNumberFormat.constant("Fisca PDF Maker"))))));
        write("stamp.pdf", edit(pptx, o -> PdfStamps.add(o, PdfStamps.Options.box(180, 60)
                .withFill(new PdfColor(1, 1, 0.8)).withBorder(PdfColor.RED, 3)
                .withText(PdfTextStyle.of(font, 18).withColor(PdfColor.RED), "ĐÃ DUYỆT", "07/10/2026")
                .withRotation(15).withOpacity(0.85).withPlacement(PdfPlacement.of(PdfPlacement.Anchor.TOP_RIGHT, 30)))));
        write("metadata-edited.pdf", edit(docx, o -> o.metadata().title("Tiêu đề tài liệu").author("Nguyễn Văn A")
                .custom("Company", "Fisca")));
        byte[] merged;
        try (PdfReadDocument a = PdfReader.open(docx); PdfReadDocument b = PdfReader.open(xlsx);
             PdfReadDocument c = PdfReader.open(pptx)) {
            merged = Pdfs.run(o -> PdfManipulation.merge(List.of(a, b, c), o));
        }
        write("merge-watermarked.pdf", everything(merged));
        for (String name : List.of("overlay-text", "underlay-text", "watermark-vietnamese", "watermark-image",
                "watermark-rotated-pages", "page-numbers", "header-footer", "stamp", "metadata-edited", "merge-watermarked")) {
            byte[] bytes = Files.readAllBytes(ARTIFACTS.resolve(name + ".pdf"));
            try (PdfReadDocument document = PdfReader.open(bytes)) {
                assertThat(document.pageCount()).as(name).isPositive();
            }
            assertThat(Pixels.render(bytes, 0).getWidth()).as(name).isPositive();
        }
    }

    private static byte[] edit(byte[] source, java.util.function.Consumer<PdfOutputDocument> edit) throws Exception {
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            edit.accept(output);
            return PdfEditingStructureTest.write(output);
        }
    }
}
