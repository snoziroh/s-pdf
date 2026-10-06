package vn.fisca.pdfmaker.core;

import org.apache.fontbox.ttf.TTFParser;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.PageMargin;
import org.apache.poi.xssf.usermodel.XSSFCellStyle;
import org.apache.poi.xssf.usermodel.XSSFColor;
import org.apache.poi.xssf.usermodel.XSSFFont;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFaces;
import vn.fisca.pdf.backend.PdfBackend;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** XLSX-specific checks of the backend bridge: measurement, geometry, caches, ownership and the architecture guard. */
class XlsxBackendBridgeTest {

    private static final Path FONTS = Path.of("src/main/resources/vn/fisca/pdfmaker/core/fonts");
    private static final Path NOTO = Path.of("../fixtures/corpus/fonts");

    private static final String[] SAMPLES = {
            "0123456789", "Total", "Hello, world", "Cộng hòa xã hội chủ nghĩa Việt Nam",
            "Số tiền: 1.250.000,50 đồng", "ÀÁẢÃẠ ĂẰẮẲẴẶ ÂẦẤẨẪẬ", "fi ffl ti", "1,234.56 %", "  spaced  "
    };

    private static List<Path> fonts() throws Exception {
        List<Path> fonts = new ArrayList<>();
        for (Path directory : List.of(FONTS, NOTO)) {
            try (var paths = Files.list(directory)) {
                paths.filter(p -> p.getFileName().toString().endsWith(".ttf")).sorted().forEach(fonts::add);
            }
        }
        return fonts;
    }

    /**
     * XLSX layout used to read widths and vertical metrics from PDFBox. They now come from the font engine, so
     * they must match what PDFBox reports for the same bytes, exactly: a one-unit difference moves a line break.
     */
    @Test
    void measurementAndVerticalMetricsMatchPdfbox() throws Exception {
        int fontsChecked = 0;
        int widthsChecked = 0;

        for (Path path : fonts()) {
            byte[] data = Files.readAllBytes(path);
            RenderFontResource resource = new RenderFontResource(FontFaces.load(data), null);

            try (PDDocument document = new PDDocument()) {
                var program = new TTFParser().parse(new RandomAccessReadBuffer(data));
                document.registerTrueTypeFontForClosing(program);
                program.setEnableGsub(false);
                PDType0Font font = PDType0Font.load(document, program, true);
                var descriptor = font.getFontDescriptor();
                RenderFontResource.Vertical vertical = resource.vertical();

                assertThat(vertical.ascent()).as(path + " ascent").isEqualTo(descriptor.getAscent());
                assertThat(vertical.descent()).as(path + " descent").isEqualTo(descriptor.getDescent());
                assertThat(vertical.capHeight()).as(path + " capHeight").isEqualTo(descriptor.getCapHeight());
                assertThat(vertical.italicAngle()).as(path + " italicAngle").isEqualTo(descriptor.getItalicAngle());

                var os2 = program.getOS2Windows();
                float unitsPerEm = program.getUnitsPerEm();
                assertThat(vertical.hasWindowsMetrics()).isTrue();
                assertThat(vertical.windowsAscent()).isEqualTo(os2.getWinAscent() / unitsPerEm * 1000);
                assertThat(vertical.windowsDescent()).isEqualTo(os2.getWinDescent() / unitsPerEm * 1000);

                for (String sample : SAMPLES) {
                    if (!resource.face().supportsText(sample)) {
                        continue;
                    }

                    for (float size : new float[]{7.5f, 11.0f, 12.5f, 92.0f}) {
                        assertThat(resource.width(sample, size)).as(path + " '" + sample + "' at " + size)
                                .isEqualTo(font.getStringWidth(sample) / 1000.0f * size);
                        widthsChecked++;
                    }
                }
            }

            fontsChecked++;
        }

        assertThat(fontsChecked).isGreaterThanOrEqualTo(17);
        assertThat(widthsChecked).isGreaterThan(200);
    }

    /**
     * A red cell in the top-left corner of the printable area: its left and top edges sit on the page margins
     * and both backends put it on the same pixels.
     */
    @Test
    void cellOriginIsThePageMarginOnBothBackends() throws Exception {
        byte[] source = XlsxBackendFixtures.bytes(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Origin");
            sheet.setMargin(PageMargin.LEFT, 0.5);
            sheet.setMargin(PageMargin.TOP, 0.75);
            sheet.setColumnWidth(0, 10 * 256);
            sheet.setColumnWidth(1, 10 * 256);
            XSSFCellStyle red = workbook.createCellStyle();
            red.setFillForegroundColor(new XSSFColor(new byte[]{-1, 0, 0}));
            red.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            sheet.createRow(0).createCell(0).setCellStyle(red);
            sheet.createRow(2).createCell(1).setCellStyle(red);
        });
        int[][] bounds = null;

        for (PdfBackendType type : PdfBackendType.values()) {
            byte[] output = render(source, type).output();

            try (PDDocument pdf = Loader.loadPDF(output)) {
                BufferedImage image = new PDFRenderer(pdf).renderImage(0, 1.0f);
                int[][] actual = redBounds(image);

                // 0.5in = 36pt from the left, 0.75in = 54pt from the top of an A4 page.
                assertThat(actual[0][0]).as(type + " left").isBetween(35, 37);
                assertThat(actual[0][1]).as(type + " top").isBetween(53, 55);

                if (bounds == null) {
                    bounds = actual;
                } else {
                    assertThat(actual).isDeepEqualTo(bounds);
                }

                // The second cell lies right of and below the first, so the extent must exceed one cell.
                assertThat(actual[1][0]).isGreaterThan(actual[0][0] + 80);
                assertThat(actual[1][1]).isGreaterThan(actual[0][1] + 30);
                assertThat(image.getRGB(10, 10) & 0xFFFFFF).isEqualTo(0xFFFFFF);
            }
        }
    }

    private static int[][] redBounds(BufferedImage image) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;

        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFFFFFF) == 0xFF0000) {
                    minX = Math.min(minX, x);
                    minY = Math.min(minY, y);
                    maxX = Math.max(maxX, x);
                    maxY = Math.max(maxY, y);
                }
            }
        }

        return new int[][]{{minX, minY}, {maxX, maxY}};
    }

    /** Hundreds of cells in the same two faces embed those two fonts once per document, not once per cell. */
    @Test
    void sameFontAcrossManyCellsIsOneDocumentResource() throws Exception {
        byte[] source = XlsxBackendFixtures.bytes(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Cells");
            XSSFFont bold = workbook.createFont();
            bold.setBold(true);
            XSSFCellStyle header = workbook.createCellStyle();
            header.setFont(bold);

            for (int row = 0; row < 40; row++) {
                var sheetRow = sheet.createRow(row);

                for (int column = 0; column < 10; column++) {
                    var cell = sheetRow.createCell(column);
                    cell.setCellValue("Ô " + row + "-" + column);

                    if (row == 0) {
                        cell.setCellStyle(header);
                    }
                }
            }
        });

        for (PdfBackendType type : PdfBackendType.values()) {
            try (PDDocument pdf = Loader.loadPDF(render(source, type).output())) {
                Set<COSDictionary> programs = new HashSet<>();

                for (var page : pdf.getPages()) {
                    for (var name : page.getResources().getFontNames()) {
                        programs.add(page.getResources().getFont(name).getFontDescriptor().getFontFile2().getCOSObject());
                    }
                }

                assertThat(programs).as(type + " embedded font programs").hasSize(2);
            }
        }
    }

    /** One picture used twice and one other picture: two image objects, whichever backend draws them. */
    @Test
    void sameImageContentIsEmbeddedOncePerDocument() throws Exception {
        byte[] source = Files.readAllBytes(XlsxBackendParityTest.BASELINE.resolve("xlsx-images.xlsx"));

        for (PdfBackendType type : PdfBackendType.values()) {
            try (PDDocument pdf = Loader.loadPDF(render(source, type).output())) {
                Set<COSDictionary> images = new HashSet<>();
                int draws = 0;

                for (var name : pdf.getPage(0).getResources().getXObjectNames()) {
                    draws++;
                    images.add(((PDImageXObject) pdf.getPage(0).getResources().getXObject(name)).getCOSObject());
                }

                assertThat(images).as(type + " image objects").hasSize(2);
                assertThat(draws).isLessThanOrEqualTo(3);
            }
        }
    }

    /** A backend failure surfaces as RenderException: nothing renders the workbook a second time with PDFBox. */
    @Test
    void backendFailureIsReportedNotRetried() throws Exception {
        List<String> calls = new ArrayList<>();
        PdfBackend failing = () -> {
            calls.add("createDocument");
            throw new IllegalStateException("backend unavailable");
        };
        var renderer = new DefaultDocumentRenderer(
                FontLibrary.fixed(NotoSansFontSet.fromDirectory(NOTO)), OoxmlPackageGuard.DEFAULT_LIMITS, failing);
        byte[] source = Files.readAllBytes(XlsxBackendParityTest.BASELINE.resolve("xlsx-simple.xlsx"));

        assertThatThrownBy(() -> renderer.render(RenderRequest.builder(InputDocument.of(source, "input.xlsx")).build()))
                .isInstanceOf(RenderException.class)
                .hasRootCauseMessage("backend unavailable");
        assertThat(calls).containsExactly("createDocument");
    }

    /** One renderer, several simultaneous conversions: no state is shared, so every output is the same. */
    @Test
    void sharedFiscaRendererConvertsXlsxConcurrently() throws Exception {
        byte[] source = Files.readAllBytes(XlsxBackendParityTest.BASELINE.resolve("xlsx-images.xlsx"));
        var renderer = FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false)
                .backend(PdfBackendType.FISCA).build();
        var request = RenderRequest.builder(InputDocument.of(source, "input.xlsx")).build();
        RenderResult expected = renderer.render(request);

        try (var pool = Executors.newFixedThreadPool(4)) {
            List<Future<RenderResult>> futures = new ArrayList<>();

            for (int index = 0; index < 8; index++) {
                futures.add(pool.submit(() -> renderer.render(request)));
            }

            for (Future<RenderResult> future : futures) {
                RenderResult result = future.get(30, TimeUnit.SECONDS);
                assertThat(result.output()).isEqualTo(expected.output());
                assertThat(result.metadata().pageCount()).isEqualTo(expected.metadata().pageCount());
            }
        }
    }

    /** The backend selected on the builder applies to XLSX; the default stays PDFBox, where fonts are not subset-prefixed twice. */
    @Test
    void backendSelectionAppliesToXlsx() throws Exception {
        byte[] source = Files.readAllBytes(XlsxBackendParityTest.BASELINE.resolve("xlsx-simple.xlsx"));
        var defaults = FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false).build();
        var request = RenderRequest.builder(InputDocument.of(source, "input.xlsx")).build();
        byte[] byDefault = defaults.render(request).output();
        byte[] explicit = render(source, PdfBackendType.PDFBOX).output();
        byte[] fisca = render(source, PdfBackendType.FISCA).output();

        // PDFBox writes a different trailer /ID on every save; everything else must be identical.
        assertThat(withoutId(byDefault)).isEqualTo(withoutId(explicit));
        assertThat(fisca).isNotEqualTo(explicit);
        assertThat(new String(fisca, java.nio.charset.StandardCharsets.ISO_8859_1)).contains("CIDFontType2");
        assertThat(PdfBackendFactory.DEFAULT_TYPE).isEqualTo(PdfBackendType.PDFBOX);
    }

    /**
     * Only the PDFBox adapter module and the PPTX legacy renderer (with the two helpers that now serve it alone)
     * may name PDFBox or FontBox. A new class that reaches for either fails here.
     */
    @Test
    void onlyPptxLegacyCodeStillImportsPdfboxOrFontbox() throws Exception {
        Set<String> legacy = Set.of("PptxRenderer.java", "PdfFontKit.java", "PdfImages.java");
        var root = Path.of("src/main/java/vn/fisca/pdfmaker/core");

        try (var files = Files.list(root)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".java")).toList()) {
                if (legacy.contains(file.getFileName().toString())) {
                    continue;
                }

                assertThat(Files.readString(file)).as(file.toString())
                        .doesNotContain("org.apache.pdfbox", "org.apache.fontbox");
            }
        }

        assertThat(Files.readString(root.resolve("XlsxRenderer.java")))
                .doesNotContain("PdfFontKit", "PdfImages", "PDType0Font", "PDPageContentStream", "PDDocument");

        // PdfFontKit and PdfImages are legacy helpers: PPTX is the only renderer left that may use them.
        try (var files = Files.list(root)) {
            for (Path file : files.filter(p -> p.getFileName().toString().endsWith(".java")).toList()) {
                String name = file.getFileName().toString();

                if (name.equals("PptxRenderer.java") || name.equals("PdfFontKit.java") || name.equals("PdfImages.java")) {
                    continue;
                }

                assertThat(Files.readString(file)).as(name).doesNotContain("PdfFontKit.", "PdfImages.");
            }
        }
    }

    private static String withoutId(byte[] pdf) {
        return new String(pdf, java.nio.charset.StandardCharsets.ISO_8859_1)
                .replaceAll("/ID \\[<[0-9A-Fa-f]+> <[0-9A-Fa-f]+>\\]", "/ID");
    }

    private static RenderResult render(byte[] source, PdfBackendType type) throws Exception {
        var renderer = FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false)
                .backend(type).build();

        return renderer.render(RenderRequest.builder(InputDocument.of(source, "input.xlsx")).build());
    }
}
