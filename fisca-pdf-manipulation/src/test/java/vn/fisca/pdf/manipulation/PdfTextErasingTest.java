package vn.fisca.pdf.manipulation;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.extract.PageContent;
import vn.fisca.pdf.extract.PdfContentExtractor;
import vn.fisca.pdf.extract.PdfTextEraser;
import vn.fisca.pdf.extract.TextGlyph;
import vn.fisca.pdf.reader.PdfReadDocument;
import vn.fisca.pdf.reader.PdfReader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** {@link PdfPageEditor#eraseText}: text inside the regions is gone from the file, everything else stays put. */
class PdfTextErasingTest {

    @Test
    void removesTextShownByEveryShowingOperatorAndKeepsTheRestInPlace() throws Exception {
        byte[] source = rawPage("""
                BT /%1$s 14 Tf 72 700 Td (Hello World) Tj
                0 -20 Td [(Ke) 120 (rned words here)] TJ
                16 TL (Third line) '
                2 1 (Fourth line) "
                ET
                """);
        List<String> erased = List.of("World", "words", "Third", "Fourth");
        byte[] result = erase(source, 0, erased);

        String text = Oracle.text(result, 0);
        assertThat(text).contains("Hello").contains("Kerned").contains("here").contains("line");
        for (String word : erased) {
            assertThat(text).doesNotContain(word);
        }
        assertKeptGlyphsUnmoved(source, result, 0, erased);
    }

    @Test
    void removesTextFromAFormOnlyOnThePageThatAskedForIt() throws Exception {
        byte[] source;
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDFormXObject form = new PDFormXObject(document);
            form.setBBox(new PDRectangle(0, 0, 400, 50));
            PDResources resources = new PDResources();
            COSName name = resources.add(font);
            form.setResources(resources);
            try (var out = form.getContentStream().createOutputStream()) {
                out.write(("BT /" + name.getName() + " 12 Tf 10 20 Td (Shared form text) Tj ET")
                        .getBytes(StandardCharsets.US_ASCII));
            }
            for (int i = 0; i < 2; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.saveGraphicsState();
                    content.transform(new org.apache.pdfbox.util.Matrix(1, 0, 0, 1, 60, 600));
                    content.drawForm(form);
                    content.restoreGraphicsState();
                    content.beginText();
                    content.setFont(font, 12);
                    content.newLineAtOffset(72, 500);
                    content.showText("Page text");
                    content.endText();
                }
            }
            source = save(document);
        }
        byte[] result = erase(source, 0, List.of("form"));

        assertThat(Oracle.text(result, 0)).contains("Shared").contains("text").contains("Page text")
                .doesNotContain("form");
        assertThat(Oracle.text(result, 1)).contains("Shared form text");
        assertKeptGlyphsUnmoved(source, result, 0, List.of("form"));
        assertKeptGlyphsUnmoved(source, result, 1, List.of());
    }

    @Test
    void removesVietnameseTextInATwoByteFont() throws Exception {
        byte[] source;
        try (PDDocument document = new PDDocument();
             InputStream ttf = getClass().getResourceAsStream("/vn/fisca/pdfmaker/core/fonts/LiberationSans-Regular.ttf")) {
            PDType0Font font = PDType0Font.load(document, ttf);
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(font, 16);
                content.newLineAtOffset(72, 700);
                content.showText("Xin chào Việt Nam");
                content.endText();
            }
            source = save(document);
        }
        byte[] result = erase(source, 0, List.of("chào"));

        String text = Oracle.text(result, 0);
        assertThat(text).contains("Xin").contains("Việt Nam").doesNotContain("chào");
        assertKeptGlyphsUnmoved(source, result, 0, List.of("chào"));
    }

    @Test
    void leavesThePageAloneWhenNoTextIsInTheRegion() throws Exception {
        byte[] source = rawPage("BT /%1$s 14 Tf 72 700 Td (Hello World) Tj ET");
        try (PdfReadDocument document = PdfReader.open(source)) {
            PdfOutputDocument output = PdfManipulation.edit(document);
            int erased = output.page(0).eraseText(document, 0,
                    List.of(new PdfTextEraser.Region(300, 400, 50, 50)));
            assertThat(erased).isZero();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            output.write(out);
            assertThat(Oracle.text(out.toByteArray(), 0)).contains("Hello World");
        }
    }

    // ---------------------------------------------------------------------------------------------------------------

    /** Erases each word (found with the extractor) on {@code page} and returns the written file. */
    private static byte[] erase(byte[] source, int page, List<String> words) throws Exception {
        try (PdfReadDocument document = PdfReader.open(source)) {
            List<PdfTextEraser.Region> regions = new ArrayList<>();
            List<TextGlyph> glyphs = new PdfContentExtractor(document).page(page).glyphs();
            for (String word : words) {
                regions.add(regionOf(glyphs, word));
            }
            PdfOutputDocument output = PdfManipulation.edit(document);
            int erased = output.page(page).eraseText(document, page, regions);
            assertThat(erased).isGreaterThanOrEqualTo(words.stream().mapToInt(String::length).sum());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            output.write(out);
            return out.toByteArray();
        }
    }

    /** A box around the glyphs that spell {@code word} (one glyph per character, combining marks included). */
    private static PdfTextEraser.Region regionOf(List<TextGlyph> glyphs, String word) {
        StringBuilder all = new StringBuilder();
        List<Integer> owner = new ArrayList<>();
        for (int i = 0; i < glyphs.size(); i++) {
            String text = glyphs.get(i).text();
            all.append(text);
            for (int j = 0; j < text.length(); j++) {
                owner.add(i);
            }
        }
        String normalized = java.text.Normalizer.normalize(word, java.text.Normalizer.Form.NFC);
        int at = all.indexOf(normalized);
        assertThat(at).as("word " + word + " in " + all).isGreaterThanOrEqualTo(0);
        TextGlyph first = glyphs.get(owner.get(at));
        TextGlyph last = glyphs.get(owner.get(at + normalized.length() - 1));
        double size = first.fontSize();
        return new PdfTextEraser.Region(first.x() + 0.1, first.y() - size, last.endX() - first.x() - 0.2, size * 1.2);
    }

    /** Every glyph of {@code page} that is not part of an erased word is drawn at the same place as before. */
    private static void assertKeptGlyphsUnmoved(byte[] source, byte[] result, int page, List<String> erased)
            throws Exception {
        List<TextGlyph> before;
        List<TextGlyph> after;
        try (PdfReadDocument document = PdfReader.open(source)) {
            before = visible(new PdfContentExtractor(document).page(page));
        }
        try (PdfReadDocument document = PdfReader.open(result)) {
            after = visible(new PdfContentExtractor(document).page(page));
        }
        int removed = 0;
        for (String word : erased) {
            removed += word.replace(" ", "").length();
        }
        assertThat(after).hasSizeGreaterThanOrEqualTo(before.size() - removed - erased.size() * 2);
        for (TextGlyph kept : after) {
            TextGlyph original = before.stream()
                    .filter(g -> g.text().equals(kept.text()) && Math.abs(g.x() - kept.x()) < 0.01
                            && Math.abs(g.y() - kept.y()) < 0.01)
                    .findFirst().orElse(null);
            assertThat(original).as("glyph '%s' at %.2f,%.2f was in the source at the same place", kept.text(),
                    kept.x(), kept.y()).isNotNull();
        }
    }

    private static List<TextGlyph> visible(PageContent content) {
        return content.glyphs().stream().filter(g -> !g.text().isBlank()).toList();
    }

    /** One A4 page drawing {@code commands} (where %1$s is the Helvetica resource name). */
    private static byte[] rawPage(String commands) throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            page.setResources(new PDResources());
            COSName font = page.getResources().add(new PDType1Font(Standard14Fonts.FontName.HELVETICA));
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.appendRawCommands(String.format(commands, font.getName()));
            }
            return save(document);
        }
    }

    private static byte[] save(PDDocument document) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
