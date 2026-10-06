package vn.fisca.pdf.writer;

import org.apache.fontbox.ttf.GlyfCompositeDescript;
import org.apache.fontbox.ttf.TTFParser;
import org.apache.fontbox.ttf.TrueTypeFont;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.io.RandomAccessReadBuffer;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDCIDFontType2;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import vn.fisca.font.FontFace;
import vn.fisca.font.FontFaces;
import vn.fisca.pdf.backend.MissingGlyphException;
import vn.fisca.pdf.backend.PdfCanvas;
import vn.fisca.pdf.backend.PdfDocumentHandle;
import vn.fisca.pdf.backend.PdfFont;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.Deflater;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Fisca PDFs with subset fonts (phase 2B): what the subset keeps, how CIDs map to it, and what PDFBox sees. */
class SubsetFontEmbeddingTest {

    private static final byte[] LIBERATION = TestFonts.bundled("LiberationSans-Regular.ttf");
    private static final FontFace LIBERATION_FACE = FontFaces.load(LIBERATION);

    private static final List<String> VIETNAMESE = List.of(
            "Xin chào Việt Nam", "Đặng Nguyễn", "Cộng hòa Xã hội Chủ nghĩa Việt Nam");

    private static byte[] write(PdfDocumentHandle document) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.write(out);
        return out.toByteArray();
    }

    private static void show(PdfCanvas canvas, PdfFont font, double x, double y, String text) {
        canvas.beginText();
        canvas.setFont(font, 16);
        canvas.moveText(x, y);
        canvas.showText(text);
        canvas.endText();
    }

    private static void save(String name, byte[] pdf) throws IOException {
        Path directory = Path.of("target", "generated-pdf");
        Files.createDirectories(directory);
        Files.write(directory.resolve(name), pdf);
    }

    private static byte[] pdfWithLines(List<String> lines) {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(595.28, 841.89).canvas();
            double y = 780;
            for (String line : lines) {
                show(canvas, font, 50, y, line);
                y -= 30;
            }
            return write(document);
        }
    }

    private static PDType0Font fontOf(PDDocument document, int page) throws IOException {
        return (PDType0Font) document.getPage(page).getResources().getFont(COSName.getPDFName("F1"));
    }

    private static TrueTypeFont embeddedProgram(PDType0Font font) throws IOException {
        return new TTFParser(true).parse(new RandomAccessReadBuffer(font.getFontDescriptor().getFontFile2().toByteArray()));
    }

    private static int dark(BufferedImage image) {
        int dark = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                if ((image.getRGB(x, y) & 0xFF) < 128) {
                    dark++;
                }
            }
        }
        return dark;
    }

    private static int deflatedSize(byte[] data) {
        Deflater deflater = new Deflater(Deflater.DEFAULT_COMPRESSION);
        deflater.setInput(data);
        deflater.finish();
        byte[] buffer = new byte[8192];
        int total = 0;
        while (!deflater.finished()) {
            total += deflater.deflate(buffer);
        }
        deflater.end();
        return total;
    }

    // ---- Vietnamese ---------------------------------------------------------------------------------------

    @Test
    void vietnameseRendersAndExtractsExactlyWithASubsetFont() throws IOException {
        byte[] pdf = pdfWithLines(VIETNAMESE);
        save("subset-vietnamese.pdf", pdf);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document).replace("\r\n", "\n");
            for (String line : VIETNAMESE) {
                assertThat(text).contains(line);
            }
            assertThat(dark(new PDFRenderer(document).renderImageWithDPI(0, 72))).isGreaterThan(1500);

            PDType0Font font = fontOf(document, 0);
            assertThat(font.getName()).matches("[A-Z]{6}[+]LiberationSans");
            assertThat(font.getFontDescriptor().getFontName()).isEqualTo(font.getName());
            assertThat(font.getDescendantFont().getName()).isEqualTo(font.getName());
            try (TrueTypeFont program = embeddedProgram(font)) {
                assertThat(program.getName()).isEqualTo(font.getName());
                int distinct = (int) String.join("", VIETNAMESE).codePoints().distinct().count();
                assertThat(program.getNumberOfGlyphs()).as("used glyphs + components + .notdef")
                        .isGreaterThanOrEqualTo(distinct + 1).isLessThan(distinct + 40);
            }
        }
    }

    // ---- composite glyphs -----------------------------------------------------------------------------------

    @Test
    void compositeVietnameseLettersRenderAndExtractThroughTheSubset() throws IOException {
        String text = "ấắộẫởữ Ấ Ộ";
        byte[] pdf = pdfWithLines(List.of(text));
        save("subset-composite.pdf", pdf);

        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(new PDFTextStripper().getText(document).trim()).isEqualTo(text);
            assertThat(dark(new PDFRenderer(document).renderImageWithDPI(0, 72))).isGreaterThan(200);

            PDType0Font font = fontOf(document, 0);
            PDCIDFontType2 descendant = (PDCIDFontType2) font.getDescendantFont();
            try (TrueTypeFont program = embeddedProgram(font)) {
                int composites = 0;
                for (int cp : text.replace(" ", "").codePoints().toArray()) {
                    int gid = program.getUnicodeCmapLookup().getGlyphId(cp);
                    var description = program.getGlyph().getGlyph(gid).getDescription();
                    if (description instanceof GlyfCompositeDescript composite) {
                        composites++;
                        for (var component : composite.getComponents()) {
                            assertThat(component.getGlyphIndex()).as("component of U+%04X is inside the subset", cp)
                                    .isPositive().isLessThan(program.getNumberOfGlyphs());
                            assertThat(program.getGlyph().getGlyph(component.getGlyphIndex())).isNotNull();
                        }
                    }
                    int cid = cidOf(font, cp);
                    assertThat(descendant.codeToGID(cid)).isEqualTo(gid);
                }
                assertThat(composites).as("the fixture font draws these letters with components").isPositive();
            }
        }
    }

    /** The two-byte code the writer gave the code point: its CID, found through ToUnicode. */
    private static int cidOf(PDType0Font font, int codePoint) throws IOException {
        for (int cid = 1; cid < 200; cid++) {
            if (new String(Character.toChars(codePoint)).equals(font.toUnicode(cid))) {
                return cid;
            }
        }
        throw new AssertionError("no CID for U+" + Integer.toHexString(codePoint));
    }

    // ---- CID -> subset GID, directly --------------------------------------------------------------------------

    @Test
    void cidToGidMapHoldsSubsetGidsNotOriginalOnes() throws IOException {
        String text = "Việt Đặng Nguyễn ấ";
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            show(document.addPage(400, 100).canvas(), font, 10, 50, text);
            byte[] pdf = write(document);
            try (PDDocument loaded = Loader.loadPDF(pdf)) {
                PDType0Font pdfFont = fontOf(loaded, 0);
                COSStream map = (COSStream) pdfFont.getDescendantFont().getCOSObject()
                        .getDictionaryObject(COSName.CID_TO_GID_MAP);
                byte[] cidToGid = map.createInputStream().readAllBytes();
                try (TrueTypeFont program = embeddedProgram(pdfFont)) {
                    int glyphs = program.getNumberOfGlyphs();
                    int cids = cidToGid.length / 2;
                    assertThat(cids).isEqualTo((int) text.codePoints().distinct().count() + 1);
                    assertThat(((cidToGid[0] & 0xFF) << 8) | (cidToGid[1] & 0xFF)).as("CID 0 is .notdef").isZero();
                    boolean anyDifferent = false;
                    for (int cid = 1; cid < cids; cid++) {
                        int subsetGid = ((cidToGid[2 * cid] & 0xFF) << 8) | (cidToGid[2 * cid + 1] & 0xFF);
                        String shown = pdfFont.toUnicode(cid);
                        int cp = shown.codePointAt(0);
                        assertThat(subsetGid).as("CID %d (%s)", cid, shown).isBetween(1, glyphs - 1);
                        assertThat(subsetGid).isEqualTo(program.getUnicodeCmapLookup().getGlyphId(cp));
                        anyDifferent |= subsetGid != LIBERATION_FACE.glyphId(cp);
                        // The glyph behind the CID has the original's advance and bounds.
                        int original = LIBERATION_FACE.glyphId(cp);
                        assertThat(program.getAdvanceWidth(subsetGid))
                                .isEqualTo(LIBERATION_FACE.glyphMetrics(original).advanceWidth());
                        assertThat((int) program.getGlyph().getGlyph(subsetGid).getXMaximum())
                                .isEqualTo(LIBERATION_FACE.glyphBounds(original).xMax());
                        assertThat(pdfFont.getWidth(cid)).isEqualTo((float) FontDescriptorValues.scale(
                                LIBERATION_FACE.glyphMetrics(original).advanceWidth(), LIBERATION_FACE.unitsPerEm()));
                    }
                    assertThat(anyDifferent).as("glyph ids were renumbered").isTrue();
                }
            }
        }
    }

    // ---- multi page, repeated writes ---------------------------------------------------------------------------

    @Test
    void glyphUsageIsUnionedAcrossPagesBeforeSubsetting() throws IOException {
        List<String> pages = List.of("ABC Một", "XYZ Hai", "xyz Ba");
        byte[] pdf;
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            for (String page : pages) {
                show(document.addPage(300, 100).canvas(), font, 10, 50, page);
            }
            pdf = write(document);
        }
        save("subset-multipage.pdf", pdf);
        String raw = new String(pdf, StandardCharsets.ISO_8859_1);
        assertThat(raw.split("/FontFile2", -1).length - 1).as("one embedded program").isEqualTo(1);
        try (PDDocument document = Loader.loadPDF(pdf)) {
            assertThat(document.getNumberOfPages()).isEqualTo(3);
            PDFTextStripper stripper = new PDFTextStripper();
            for (int i = 0; i < pages.size(); i++) {
                stripper.setStartPage(i + 1);
                stripper.setEndPage(i + 1);
                assertThat(stripper.getText(document).trim()).isEqualTo(pages.get(i));
            }
            try (TrueTypeFont program = embeddedProgram(fontOf(document, 0))) {
                for (int cp : String.join("", pages).replace(" ", "").codePoints().toArray()) {
                    assertThat(program.getUnicodeCmapLookup().getGlyphId(cp)).as("U+%04X", cp).isPositive();
                }
                // pages 1..3 draw 3 + 3 + 3 distinct plain letters; not just the first page's glyphs survive
                assertThat(program.getUnicodeCmapLookup().getGlyphId('x')).isPositive();
                assertThat(program.getUnicodeCmapLookup().getGlyphId('Q')).isZero();
            }
        }
    }

    @Test
    void writingAgainAfterAddingTextRegeneratesTheSubset() throws IOException {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(300, 100).canvas();
            show(canvas, font, 10, 70, "AB");
            byte[] first = write(document);
            assertThat(write(document)).as("an unchanged document writes identically").isEqualTo(first);
            show(canvas, font, 10, 40, "CD");
            byte[] second = write(document);

            try (PDDocument one = Loader.loadPDF(first); PDDocument two = Loader.loadPDF(second)) {
                try (TrueTypeFont a = embeddedProgram(fontOf(one, 0)); TrueTypeFont b = embeddedProgram(fontOf(two, 0))) {
                    assertThat(a.getNumberOfGlyphs()).isEqualTo(3);
                    assertThat(b.getNumberOfGlyphs()).isEqualTo(5);
                    assertThat(a.getUnicodeCmapLookup().getGlyphId('C')).isZero();
                    assertThat(b.getUnicodeCmapLookup().getGlyphId('C')).isPositive();
                    assertThat(b.getName()).as("a different glyph set gets a different tag").isNotEqualTo(a.getName());
                }
                assertThat(new PDFTextStripper().getText(two).replace("\r\n", "\n")).contains("AB", "CD");
            }
        }
    }

    // ---- determinism, size, missing glyphs --------------------------------------------------------------------

    @Test
    void identicalDocumentsGiveIdenticalBytesAndTheSameTag() throws IOException {
        byte[] first = pdfWithLines(VIETNAMESE);
        byte[] second = pdfWithLines(VIETNAMESE);
        assertThat(second).isEqualTo(first);
        String raw = new String(first, StandardCharsets.ISO_8859_1);
        assertThat(raw).containsPattern("/BaseFont /[A-Z]{6}[+]LiberationSans");
    }

    @Test
    void subsetPdfIsFarSmallerThanEmbeddingTheWholeFont() throws IOException {
        byte[] pdf = pdfWithLines(VIETNAMESE);
        // What phase 2A produced for this document: the whole font, deflated, plus the same small fixed overhead.
        int wholeFontPdf = deflatedSize(LIBERATION) + 4_000;
        assertThat(pdf.length).isLessThan(wholeFontPdf / 4);
        Files.writeString(Path.of("target", "generated-pdf", "subset-size-report.txt"),
                "whole font (raw): " + LIBERATION.length + " bytes, deflated: " + deflatedSize(LIBERATION)
                        + " bytes\nsubset PDF: " + pdf.length + " bytes\nestimated phase 2A PDF: " + wholeFontPdf
                        + " bytes\nratio: " + String.format("%.1f", (double) wholeFontPdf / pdf.length) + "x smaller\n");
    }

    @Test
    void missingGlyphsStillFailBeforeAnySubsetIsMade() {
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfFont font = document.embedTrueTypeFont(LIBERATION);
            PdfCanvas canvas = document.addPage(200, 100).canvas();
            canvas.beginText();
            canvas.setFont(font, 12);
            assertThatThrownBy(() -> canvas.showText("Hi 𓀀")).isInstanceOf(MissingGlyphException.class);
            canvas.showText("Hi"); // the font is intact and nothing from the failed call is in the subset
            canvas.endText();
            byte[] pdf = write(document);
            try (PDDocument loaded = Loader.loadPDF(pdf);
                 TrueTypeFont program = embeddedProgram(fontOf(loaded, 0))) {
                assertThat(program.getNumberOfGlyphs()).isEqualTo(3); // .notdef, H, i
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }
    }

    @Test
    void severalFontsAreSubsetIndependently() throws IOException {
        byte[] noto = TestFonts.noto("NotoSans-Regular.ttf");
        byte[] dejavu = TestFonts.bundled("DejaVuSans.ttf");
        byte[] pdf;
        try (PdfDocumentHandle document = new FiscaPdfBackend().createDocument()) {
            PdfCanvas canvas = document.addPage(500, 200).canvas();
            show(canvas, document.embedTrueTypeFont(LIBERATION), 10, 150, "Liberation Việt");
            show(canvas, document.embedTrueTypeFont(noto), 10, 100, "Noto Đặng");
            show(canvas, document.embedTrueTypeFont(dejavu), 10, 50, "DejaVu Nguyễn");
            pdf = write(document);
        }
        try (PDDocument document = Loader.loadPDF(pdf)) {
            List<String> names = new ArrayList<>();
            for (COSName name : document.getPage(0).getResources().getFontNames()) {
                PDType0Font font = (PDType0Font) document.getPage(0).getResources().getFont(name);
                names.add(font.getName());
                assertThat(font.getFontDescriptor().getFontFile2().toByteArray().length).isLessThan(60_000);
            }
            assertThat(names).hasSize(3).allMatch(n -> n.matches("[A-Z]{6}[+].+"));
            assertThat(new PDFTextStripper().getText(document)).contains("Liberation Việt", "Noto Đặng",
                    "DejaVu Nguyễn");
        }
    }
}
