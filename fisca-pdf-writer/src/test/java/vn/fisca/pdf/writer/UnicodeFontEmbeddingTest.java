package vn.fisca.pdf.writer;

import org.apache.fontbox.ttf.GlyphData;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.font.PDCIDFontType2;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFace;
import vn.fisca.font.FontFaces;
import vn.fisca.font.FontFormatException;
import vn.fisca.font.GlyphBounds;
import vn.fisca.pdf.backend.MissingGlyphException;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;
import vn.fisca.pdf.backend.PdfStandardFont;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import java.util.zip.InflaterInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/** End to end: Fisca-written PDFs with embedded TrueType fonts, read back by PDFBox as the oracle. */
class UnicodeFontEmbeddingTest {

    private static final byte[] LIBERATION = TestFonts.bundled("LiberationSans-Regular.ttf");
    private static final byte[] NOTO = TestFonts.noto("NotoSans-Regular.ttf");
    private static final byte[] DEJAVU = TestFonts.bundled("DejaVuSans.ttf");

    private static final List<String> VIETNAMESE_LINES = List.of(
            "Hello Fisca PDF",
            "Xin chào Việt Nam",
            "Đặng Nguyễn",
            "Cộng hòa Xã hội Chủ nghĩa Việt Nam",
            "ă â ê ô ơ ư đ",
            "Ă Â Ê Ô Ơ Ư Đ");

    private static byte[] vietnamesePdf(boolean compress) {
        FiscaPdfBackend backend = new FiscaPdfBackend(compress);
        try (PdfDocumentHandle document = backend.createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(595.28, 841.89).canvas();
            double y = 780;
            for (String line : VIETNAMESE_LINES) {
                canvas.beginText();
                canvas.setFont(font, 16);
                canvas.moveText(50, y);
                canvas.showText(line);
                canvas.endText();
                y -= 30;
            }
            return write(document);
        }
    }

    private static byte[] write(PdfDocumentHandle document) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.write(out);
        return out.toByteArray();
    }

    private static void save(String name, byte[] pdf) throws IOException {
        Path directory = Path.of("target", "generated-pdf");
        Files.createDirectories(directory);
        Files.write(directory.resolve(name), pdf);
    }

    private static String text(PDDocument document) throws IOException {
        return new PDFTextStripper().getText(document).replace("\r\n", "\n");
    }

    private static PDType0Font fontOf(PDDocument document, int page, String resource) throws IOException {
        PDResources resources = document.getPage(page).getResources();
        return (PDType0Font) resources.getFont(COSName.getPDFName(resource));
    }

    private static int count(String haystack, String needle) {
        int count = 0;
        for (int at = haystack.indexOf(needle); at >= 0; at = haystack.indexOf(needle, at + 1)) {
            count++;
        }
        return count;
    }

    // ---- Vietnamese ---------------------------------------------------------------------------------------

    @Test
    void vietnameseTextIsExtractedExactlyByPdfbox() throws IOException {
        byte[] pdf = vietnamesePdf(true);
        save("unicode-vietnamese.pdf", pdf);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            String extracted = text(document);
            for (String line : VIETNAMESE_LINES) {
                assertThat(extracted).as(line).contains(line);
            }
            assertThat(extracted).contains("Xin chào Việt Nam", "Đặng Nguyễn", "Cộng hòa Xã hội Chủ nghĩa Việt Nam");
        }
    }

    @Test
    void vietnameseTextIsActuallyDrawn() throws IOException {
        try (PDDocument document = Loader.loadPDF(vietnamesePdf(true))) {
            BufferedImage image = new PDFRenderer(document).renderImageWithDPI(0, 72);
            int dark = 0;
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    if ((image.getRGB(x, y) & 0xFF) < 128) {
                        dark++;
                    }
                }
            }
            assertThat(dark).as("glyph pixels on the page").isGreaterThan(1500);
            // Text sits in the top 200pt of the page and nothing is drawn near the bottom.
            for (int x = 0; x < image.getWidth(); x++) {
                assertThat(image.getRGB(x, image.getHeight() - 20) & 0xFFFFFF).isEqualTo(0xFFFFFF);
            }
        }
    }

    @Test
    void theFileContainsEveryStructureOfAnEmbeddedUnicodeFont() throws IOException {
        for (boolean compress : new boolean[]{true, false}) {
            String raw = new String(vietnamesePdf(compress), StandardCharsets.ISO_8859_1);
            assertThat(raw).contains("/Subtype /Type0", "/Encoding /Identity-H", "/DescendantFonts [",
                    "/Subtype /CIDFontType2", "/Type /FontDescriptor", "/FontFile2", "/CIDToGIDMap", "/ToUnicode",
                    "/CIDSystemInfo << /Registry (Adobe) /Ordering (Identity) /Supplement 0 >>", "/W [0 [", "/DW ",
                    "/Flags 32", "/FontBBox [", "/Length1 ");
            assertThat(raw).containsPattern("/BaseFont /[A-Z]{6}[+]LiberationSans");
            assertThat(raw).containsPattern("/FontName /[A-Z]{6}[+]LiberationSans");
            assertThat(raw).as("Type0 text is hex CIDs, not WinAnsi literals").doesNotContain("(Xin chào");
        }
        String readable = new String(vietnamesePdf(false), StandardCharsets.ISO_8859_1);
        assertThat(readable).containsPattern("<(?:[0-9A-F]{4})+> Tj");
        assertThat(readable).contains("beginbfchar", "<0001> <0048>"); // CID 1 is 'H' of "Hello Fisca PDF"
    }

    @Test
    void pdfboxSeesTheEmbeddedFontProgramToUnicodeAndCidToGidMap() throws IOException {
        for (boolean compress : new boolean[]{true, false}) {
            try (PDDocument document = Loader.loadPDF(vietnamesePdf(compress))) {
                PDType0Font font = fontOf(document, 0, "F1");
                assertThat(font.isEmbedded()).isTrue();
                assertThat(font.getName()).matches("[A-Z]{6}[+]LiberationSans");
                assertThat(font.getCOSObject().getDictionaryObject(COSName.TO_UNICODE)).isNotNull();
                assertThat(font.getDescendantFont()).isInstanceOf(PDCIDFontType2.class);
                byte[] fontFile = font.getFontDescriptor().getFontFile2().toByteArray();
                assertThat(fontFile.length).as("FontFile2 is a subset").isLessThan(LIBERATION.length / 5);
                assertThat(font.getFontDescriptor().getFontFile2().getCOSObject().getInt(COSName.getPDFName("Length1")))
                        .isEqualTo(fontFile.length);
            }
        }
    }

    // ---- CID / GID / widths / ToUnicode ---------------------------------------------------------------------

    @Test
    void cidToGidWidthsAndToUnicodeAgreeWithTheFontEngine() throws IOException {
        String text = "Xin chào Việt Nam Đặng Nguyễn";
        FontFace face = FontFaces.load(LIBERATION);
        PdfDocumentWriter writer = new PdfDocumentWriter(true);
        TrueTypePdfFont font = TrueTypePdfFont.create(LIBERATION);
        var reference = writer.addDeferred(font::build);
        PdfPageBuilder page = writer.addPage(300, 100);
        byte[] codes = font.encode(text);
        page.content().beginText().setFont(page.useFont(reference), 12).showEncoded(codes).endText();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        writer.write(out);

        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            PDType0Font pdfFont = fontOf(document, 0, "F1");
            PDCIDFontType2 descendant = (PDCIDFontType2) pdfFont.getDescendantFont();
            TrueTypeFont subsetFont = new TTFParser(true).parse(
                    new RandomAccessReadBuffer(pdfFont.getFontDescriptor().getFontFile2().toByteArray()));
            int[] cps = text.codePoints().toArray();
            assertThat(codes).hasSize(cps.length * 2);
            for (int i = 0; i < cps.length; i++) {
                int cid = ((codes[2 * i] & 0xFF) << 8) | (codes[2 * i + 1] & 0xFF);
                String shown = new String(Character.toChars(cps[i]));
                int subsetGid = descendant.codeToGID(cid);
                // CID -> SUBSET gid: the subset font's own cmap and outline agree with the original font.
                assertThat(subsetGid).as("subset GID of %s", shown).isEqualTo(subsetFont.getUnicodeCmapLookup().getGlyphId(cps[i]));
                assertThat(subsetGid).as("subset GID of %s is renumbered", shown).isLessThan(face.glyphCount() / 10);
                GlyphData glyph = subsetFont.getGlyph().getGlyph(subsetGid);
                GlyphBounds original = face.glyphBounds(face.glyphId(cps[i]));
                assertThat(new int[]{glyph.getXMinimum(), glyph.getYMinimum(), glyph.getXMaximum(), glyph.getYMaximum()})
                        .as("outline bounds of %s", shown)
                        .containsExactly(original.xMin(), original.yMin(), original.xMax(), original.yMax());
                int expectedWidth = FontDescriptorValues.scale(
                        face.glyphMetrics(face.glyphId(cps[i])).advanceWidth(), face.unitsPerEm());
                assertThat(pdfFont.getWidth(cid)).as("width of %s", shown).isEqualTo((float) expectedWidth);
                assertThat(pdfFont.toUnicode(cid)).as("ToUnicode of CID %d", cid).isEqualTo(shown);
            }
            assertThat(text(document).trim()).isEqualTo(text);
        }
    }

    @Test
    void supplementaryCharactersExtractThroughSurrogatePairs() throws IOException {
        FontFace dejaVu = FontFaces.load(DEJAVU);
        int supplementary = java.util.stream.IntStream.range(0x10000, 0x20000)
                .filter(dejaVu::supportsCodePoint).findFirst().orElse(-1);
        assumeTrue(supplementary >= 0, "DejaVu Sans has no supplementary-plane glyph");
        String symbol = new String(Character.toChars(supplementary));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(DEJAVU);
            PdfCanvas canvas = document.addPage(200, 100).canvas();
            canvas.beginText();
            canvas.setFont(font, 14);
            canvas.moveText(10, 50);
            canvas.showText("A" + symbol + "B");
            canvas.endText();
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            PDType0Font pdfFont = fontOf(document, 0, "F1");
            assertThat(pdfFont.toUnicode(2)).isEqualTo(symbol);
            assertThat(symbol.length()).isEqualTo(2);
            assertThat(text(document).trim()).isEqualTo("A" + symbol + "B");
        }
    }

    // ---- reuse, multiple fonts ------------------------------------------------------------------------------

    @Test
    void oneFontIsEmbeddedOnceAcrossManyPages() throws IOException {
        byte[] pdf;
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            for (String line : List.of("Trang một: Việt Nam", "Trang hai: Đặng", "Trang ba: Nguyễn")) {
                PdfCanvas canvas = document.addPage(400, 200).canvas();
                canvas.beginText();
                canvas.setFont(font, 14);
                canvas.moveText(20, 100);
                canvas.showText(line);
                canvas.endText();
            }
            pdf = write(document);
        }
        save("unicode-multipage.pdf", pdf);
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(count(raw, "/Subtype /Type0")).isEqualTo(1);
        assertThat(count(raw, "/FontFile2")).isEqualTo(1);
        assertThat(count(raw, "/Subtype /CIDFontType2")).isEqualTo(1);
        assertThat(pdf.length).as("one compressed copy of a ~400 KB font, not three")
                .isLessThan(60_000);

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            PDFTextStripper stripper = new PDFTextStripper();
            String[] expected = {"Trang một: Việt Nam", "Trang hai: Đặng", "Trang ba: Nguyễn"};
            for (int i = 0; i < 3; i++) {
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                assertThat(stripper.getText(document).trim()).isEqualTo(expected[i]);
                assertThat(document.getPage(i).getResources().getFontNames()).hasSize(1);
                assertThat(fontOf(document, i, "F1").getCOSObject())
                        .as("the same font object on every page").isSameAs(fontOf(document, 0, "F1").getCOSObject());
            }
        }
    }

    @Test
    void severalEmbeddedFontsCoexistWithStableResourceNames() throws IOException {
        byte[] pdf;
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont sans = document.embedTrueTypeFont(LIBERATION);
            PdfFont noto = document.embedTrueTypeFont(NOTO);
            PdfFont dejavu = document.embedTrueTypeFont(DEJAVU);
            PdfFont standard = document.standardFont(PdfStandardFont.HELVETICA);

            PdfCanvas first = document.addPage(500, 300).canvas();
            show(first, sans, 20, 250, "Liberation: Xin chào Việt Nam");
            show(first, noto, 20, 200, "Noto: Đặng Nguyễn");
            show(first, dejavu, 20, 150, "DejaVu: Cộng hòa Xã hội");
            show(first, standard, 20, 100, "Standard: Hello");

            PdfCanvas second = document.addPage(500, 300).canvas();
            show(second, dejavu, 20, 250, "Trang hai bắt đầu bằng DejaVu");
            show(second, sans, 20, 200, "rồi Liberation");
            pdf = write(document);
        }
        save("unicode-multifont.pdf", pdf);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getPage(0).getResources().getFontNames())
                    .extracting(COSName::getName).containsExactlyInAnyOrder("F1", "F2", "F3", "F4");
            assertThat(fontOf(document, 0, "F1").getName()).endsWith("+LiberationSans");
            assertThat(fontOf(document, 0, "F2").getName()).endsWith("+NotoSans-Regular");
            assertThat(fontOf(document, 0, "F3").getName()).endsWith("+DejaVuSans");
            // Resource names are per page, assigned by first use, so page 2 numbers differently without clashing.
            assertThat(fontOf(document, 1, "F1").getName()).endsWith("+DejaVuSans");
            assertThat(fontOf(document, 1, "F2").getName()).endsWith("+LiberationSans");

            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(1);
            stripper.setEndPage(1);
            assertThat(stripper.getText(document)).contains("Liberation: Xin chào Việt Nam", "Noto: Đặng Nguyễn",
                    "DejaVu: Cộng hòa Xã hội", "Standard: Hello");
            stripper.setStartPage(2);
            stripper.setEndPage(2);
            assertThat(stripper.getText(document)).contains("Trang hai bắt đầu bằng DejaVu", "rồi Liberation");
        }
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(count(raw, "/FontFile2")).isEqualTo(3);
    }

    private static void show(PdfCanvas canvas, PdfFont font, double x, double y, String text) {
        canvas.beginText();
        canvas.setFont(font, 14);
        canvas.moveText(x, y);
        canvas.showText(text);
        canvas.endText();
    }

    @Test
    void embeddingTheSameBytesTwiceYieldsIndependentFonts() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont first = document.embedTrueTypeFont(LIBERATION);
            PdfFont second = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(300, 100).canvas();
            show(canvas, first, 10, 70, "ab");
            show(canvas, second, 10, 40, "ba");
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(text(document)).contains("ab", "ba");
        }
    }

    // ---- missing glyphs, misuse -----------------------------------------------------------------------------

    @Test
    void charactersTheFontLacksAreRejectedNotSubstituted() {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(200, 100).canvas();
            canvas.beginText();
            canvas.setFont(font, 12);
            assertThatThrownBy(() -> canvas.showText("Hello 𓀀"))
                    .isInstanceOf(MissingGlyphException.class)
                    .satisfies(e -> assertThat(((MissingGlyphException) e).codePoint()).isEqualTo(0x13000))
                    .hasMessageContaining("U+13000");
            assertThatThrownBy(() -> canvas.showText("line\nbreak")).isInstanceOf(MissingGlyphException.class);
            canvas.showText("Still fine"); // a rejected call leaves the font usable
        }
    }

    @Test
    void standardFontsAlsoReportMissingGlyphsByCodePoint() {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfCanvas canvas = document.addPage(200, 100).canvas();
            canvas.beginText();
            canvas.setFont(document.standardFont(PdfStandardFont.HELVETICA), 12);
            assertThatThrownBy(() -> canvas.showText("Việt"))
                    .isInstanceOf(MissingGlyphException.class)
                    .satisfies(e -> assertThat(((MissingGlyphException) e).codePoint()).isEqualTo(0x1EC7));
        }
    }

    @Test
    void theCurrentFontFollowsGraphicsStateSaveAndRestore() throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont unicode = document.embedTrueTypeFont(LIBERATION);
            PdfFont standard = document.standardFont(PdfStandardFont.HELVETICA);
            PdfCanvas canvas = document.addPage(300, 100).canvas();
            canvas.beginText();
            canvas.setFont(unicode, 12);
            canvas.saveState();
            canvas.setFont(standard, 12);
            assertThatThrownBy(() -> canvas.showText("Việt")).isInstanceOf(MissingGlyphException.class);
            canvas.restoreState();
            canvas.moveText(10, 50);
            canvas.showText("Việt"); // the Unicode font is current again after Q
            canvas.endText();
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(text(document).trim()).isEqualTo("Việt");
        }
    }

    @Test
    void misuseIsRejected() {
        FiscaPdfBackend backend = new FiscaPdfBackend();
        try (PdfDocumentHandle document = backend.createDocument(); PdfDocumentHandle other = backend.createDocument()) {
            PdfCanvas canvas = document.addPage(100, 100).canvas();
            canvas.beginText();
            assertThatThrownBy(() -> canvas.showText("no font")).isInstanceOf(IllegalStateException.class);
            PdfFont foreign = other.embedTrueTypeFont(LIBERATION);
            assertThatThrownBy(() -> canvas.setFont(foreign, 10)).isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> document.embedTrueTypeFont(new byte[]{1, 2, 3}))
                    .isInstanceOf(FontFormatException.class);
            assertThatThrownBy(() -> document.embedTrueTypeFont(new byte[0])).isInstanceOf(FontFormatException.class);
        }
        PdfDocumentHandle closed = backend.createDocument();
        closed.close();
        assertThatThrownBy(() -> closed.embedTrueTypeFont(LIBERATION)).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void theCallersFontBytesAreCopiedAndNeverModified() throws IOException {
        byte[] mine = LIBERATION.clone();
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(mine);
            java.util.Arrays.fill(mine, (byte) 0); // scribbling after embedding must not corrupt the PDF
            show(document.addPage(200, 100).canvas(), font, 10, 50, "Việt");
            document.write(out);
        }
        try (PDDocument document = Loader.loadPDF(out.toByteArray())) {
            assertThat(text(document)).contains("Việt");
        }
    }

    // ---- determinism ----------------------------------------------------------------------------------------

    @Test
    void identicalInputGivesByteIdenticalOutput() {
        for (boolean compress : new boolean[]{true, false}) {
            assertThat(vietnamesePdf(compress)).isEqualTo(vietnamesePdf(compress));
        }
    }

    @Test
    void writingTwiceFromOneDocumentGivesTheSameBytesAndPicksUpLaterText() throws IOException {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(200, 100).canvas();
            show(canvas, font, 10, 70, "Một");
            byte[] first = write(document);
            assertThat(write(document)).isEqualTo(first);
            show(canvas, font, 10, 40, "Hai");
            byte[] third = write(document);
            assertThat(third).isNotEqualTo(first);
            try (PDDocument loaded = Loader.loadPDF(third)) {
                assertThat(text(loaded)).contains("Một", "Hai");
            }
        }
    }

    @Test
    void fontFileStreamInflatesToASubsetProgram() throws IOException {
        // Independent of PDFBox's filters: locate the FontFile2 stream in the raw file and inflate it ourselves.
        byte[] pdf = vietnamesePdf(true);
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        int dictionary = raw.indexOf("/Length1 ");
        assertThat(dictionary).isPositive();
        int start = raw.indexOf("stream\n", dictionary) + "stream\n".length();
        int end = raw.indexOf("\nendstream", start);
        byte[] compressed = java.util.Arrays.copyOfRange(pdf, start, end);
        try (InflaterInputStream in = new InflaterInputStream(new ByteArrayInputStream(compressed))) {
            byte[] inflated = in.readAllBytes();
            assertThat(inflated).as("inflated length matches /Length1")
                    .hasSize(Integer.parseInt(raw.substring(dictionary + 9).split(" ")[0]));
            assertThat(inflated.length).isLessThan(LIBERATION.length / 5);
            assertThat(java.nio.ByteBuffer.wrap(inflated).getInt()).as("TrueType scaler").isEqualTo(0x00010000);
        }
        assertThat(Set.of(compressed.length)).allMatch(size -> size < LIBERATION.length / 5);
    }
}
