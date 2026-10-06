package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The PDFs frozen from the renderer that drew straight through PDFBox (3748844) are the oracle for both backends.
 * This test never regenerates them; it checks their SHA-256 first.
 */
class PptxBackendParityTest {

    static final Path ROOT = Path.of("..");
    static final Path BASELINE = ROOT.resolve("fixtures/backend-baseline/pptx");
    static final Path OUTPUT = ROOT.resolve("target/generated-pdf");

    /** Every workbook with a frozen oracle PDF: the committed backend fixtures and the anonymized corpus. */
    static Map<String, Path> inputs() throws Exception {
        Map<String, Path> inputs = new TreeMap<>();
        try (var paths = Files.walk(ROOT.resolve("fixtures/corpus/pptx"))) {
            for (Path path : paths.filter(p -> p.getFileName().toString().equals("input.pptx")).toList()) {
                inputs.put(path.getParent().getFileName().toString(), path);
            }
        }
        try (var paths = Files.list(BASELINE)) {
            for (Path path : paths.filter(p -> p.getFileName().toString().endsWith(".pptx")).toList()) {
                String name = path.getFileName().toString();
                inputs.put(name.substring(0, name.length() - ".pptx".length()), path);
            }
        }
        return inputs;
    }

    @Test
    void corpusParity() throws Exception {
        for (String line : Files.readAllLines(BASELINE.resolve("sha256.txt"))) {
            String[] entry = line.split("  ", 2);
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(BASELINE.resolve(entry[1])));
            assertThat(HexFormat.of().formatHex(digest)).as("frozen oracle " + entry[1]).isEqualTo(entry[0]);
        }

        Files.createDirectories(OUTPUT);
        Map<String, List<String>> oracleWarnings = oracleWarnings();
        Map<String, Path> inputs = inputs();
        assertThat(inputs).hasSizeGreaterThanOrEqualTo(17);

        StringBuilder report = new StringBuilder(
                "fixture,backend,pages,bytes,fontBytes,conversionMs,page,differentPixelsPercent,"
                        + "meanAbsoluteDifference,maxTileMeanDifference\n");
        List<String> failures = new ArrayList<>();

        for (var entry : inputs.entrySet()) {
            byte[] input = Files.readAllBytes(entry.getValue());

            try (var oracle = Loader.loadPDF(Files.readAllBytes(BASELINE.resolve(entry.getKey() + ".pdf")))) {
                for (PdfBackendType backend : PdfBackendType.values()) {
                    var renderer = FiscaPdfMaker.builder().bundledFonts(true).systemFonts(false).downloadFonts(false)
                            .backend(backend).build();
                    var request = RenderRequest.builder(InputDocument.of(input, "input.pptx")).build();
                    renderer.render(request);
                    long start = System.nanoTime();
                    var result = renderer.render(request);
                    double milliseconds = (System.nanoTime() - start) / 1_000_000.0;
                    byte[] output = result.output();
                    Files.write(OUTPUT.resolve(entry.getKey() + "-" + backend.name().toLowerCase(Locale.ROOT) + ".pdf"),
                            output);

                    assertThat(result.warnings().stream().map(RenderWarning::code).toList())
                            .as(entry.getKey() + " " + backend + " warning codes")
                            .isEqualTo(oracleWarnings.get(entry.getKey()));
                    assertThat(result.metadata().pageCount()).isEqualTo(oracle.getNumberOfPages());

                    try (var pdf = Loader.loadPDF(output)) {
                        assertThat(pdf.getNumberOfPages()).as(entry.getKey() + " " + backend)
                                .isEqualTo(oracle.getNumberOfPages());
                        String actual = DocxBackendParityTest.text(pdf);
                        String expected = DocxBackendParityTest.text(oracle);

                        if (!actual.equals(expected)) {
                            int at = 0;
                            while (at < Math.min(actual.length(), expected.length())
                                    && actual.charAt(at) == expected.charAt(at)) {
                                at++;
                            }
                            failures.add(entry.getKey() + " " + backend + " text at " + at + " expected="
                                    + expected.substring(Math.max(0, at - 50), Math.min(expected.length(), at + 100))
                                    + " actual="
                                    + actual.substring(Math.max(0, at - 50), Math.min(actual.length(), at + 100)));
                        }

                        Map<COSDictionary, Integer> fonts = new HashMap<>();

                        for (int page = 0; page < pdf.getNumberOfPages(); page++) {
                            assertThat(pdf.getPage(page).getMediaBox().getWidth())
                                    .isEqualTo(oracle.getPage(page).getMediaBox().getWidth());
                            assertThat(pdf.getPage(page).getMediaBox().getHeight())
                                    .isEqualTo(oracle.getPage(page).getMediaBox().getHeight());

                            for (var name : pdf.getPage(page).getResources().getFontNames()) {
                                var font = pdf.getPage(page).getResources().getFont(name);

                                if (backend == PdfBackendType.FISCA) {
                                    assertThat(font).isInstanceOf(PDType0Font.class);
                                    assertThat(font.getName()).matches("[A-Z]{6}\\+.+");
                                    assertThat(font.getCOSObject().getDictionaryObject(COSName.TO_UNICODE)).isNotNull();
                                    assertThat(((PDType0Font) font).getDescendantFont().getCOSObject()
                                            .getNameAsString(COSName.SUBTYPE)).isEqualTo("CIDFontType2");
                                }

                                assertThat(font.getFontDescriptor().getFontFile2()).isNotNull();
                                var stream = font.getFontDescriptor().getFontFile2();

                                try (var bytes = stream.createInputStream()) {
                                    fonts.putIfAbsent(stream.getCOSObject(), bytes.readAllBytes().length);
                                }
                            }

                            double[] metric = DocxBackendParityTest.compare(
                                    new PDFRenderer(oracle).renderImageWithDPI(page, 96),
                                    new PDFRenderer(pdf).renderImageWithDPI(page, 96));
                            report.append(String.format(Locale.ROOT, "%s,%s,%d,%d,%d,%.3f,%d,%.6f,%.6f,%.6f%n",
                                    entry.getKey(), backend, pdf.getNumberOfPages(), output.length,
                                    fonts.values().stream().mapToInt(Integer::intValue).sum(), milliseconds,
                                    page + 1, metric[0], metric[1], metric[2]));

                            if (metric[0] > 0.5 || metric[1] > 0.25 || metric[2] > 4) {
                                failures.add(entry.getKey() + " " + backend + " page " + (page + 1) + " "
                                        + Arrays.toString(metric));
                            }
                        }
                    }
                }
            }
        }

        Files.writeString(OUTPUT.resolve("pptx-backend-comparison.csv"), report);
        assertThat(failures).as("visual regression: percent, channel MAE, max 64x64 tile MAE").isEmpty();
    }

    /** Warning codes the pre-migration renderer reported, from the capture log stored with the oracle. */
    private static Map<String, List<String>> oracleWarnings() throws Exception {
        Map<String, List<String>> warnings = new HashMap<>();

        for (String line : Files.readAllLines(BASELINE.resolve("capture-3748844.log"))) {
            String name = line.substring(0, line.indexOf(' '));
            String codes = line.substring(line.indexOf("warnings=[") + "warnings=[".length(), line.length() - 1);
            warnings.put(name, codes.isBlank() ? List.of() : Arrays.asList(codes.split(", ")));
        }

        return warnings;
    }
}
