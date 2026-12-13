package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.font.PDCIDFontType0;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * OpenType fonts with CFF outlines (.otf, and CFF members of a collection as Noto Sans CJK ships them) are indexed and
 * embedded as CIDFontType0 subsets, instead of being skipped and substituted.
 */
class CffFontsE2eTest {

    private static final Path NOTO = Path.of("..", "fixtures", "corpus", "fonts");
    private static final Path CFF = Path.of("..", "fixtures", "cff-fonts", "Inter-Regular.otf");
    private static final String TEXT = "Tiếng Việt có dấu: Đặng Nguyễn";

    @TempDir
    Path temp;

    @Test
    void anOtfFamilyIsIndexedAndEmbeddedAsCidFontType0() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("otf"));
        Files.copy(CFF, directory.resolve("Inter-Regular.otf"));
        FontCatalog catalog = FontCatalog.scan(List.of(directory));
        assertThat(catalog.family("Inter")).isNotNull();
        assertThat(catalog.family("Inter").regular().face().supportsText(TEXT)).isTrue();

        RenderResult result = render(library(catalog), docx("Inter"));

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(cidFontType0Names(result)).anyMatch(name -> name.endsWith("+Inter-Regular"));
        assertThat(text(result)).contains(TEXT);
    }

    @Test
    void aCffMemberOfACollectionIsEmbeddedToo() throws Exception {
        Path directory = Files.createDirectories(temp.resolve("otc"));
        Files.write(directory.resolve("inter.ttc"), collection(Files.readAllBytes(CFF)));

        RenderResult result = render(library(FontCatalog.scan(List.of(directory))), docx("Inter"));

        assertThat(result.warnings()).extracting(RenderWarning::code)
                .doesNotContain(DefaultDocumentRenderer.FONT_SUBSTITUTED_WARNING_CODE);
        assertThat(cidFontType0Names(result)).anyMatch(name -> name.endsWith("+Inter-Regular"));
        assertThat(text(result)).contains(TEXT);
    }

    private static FontLibrary library(FontCatalog installed) throws IOException {
        return FontLibrary.chain(NotoSansFontSet.fromDirectory(NOTO), FontCatalog.empty(), () -> installed, null,
                Clock.systemUTC());
    }

    private static RenderResult render(FontLibrary library, byte[] source) throws Exception {
        return new DefaultDocumentRenderer(library, OoxmlPackageGuard.DEFAULT_LIMITS)
                .render(RenderRequest.builder(InputDocument.of(source, "fonts.docx")).build());
    }

    private static byte[] docx(String family) throws IOException {
        try (XWPFDocument document = new XWPFDocument(); ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            XWPFRun run = document.createParagraph().createRun();
            run.setFontFamily(family);
            run.setText(TEXT);
            document.write(output);
            return output.toByteArray();
        }
    }

    private static String text(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new org.apache.pdfbox.text.PDFTextStripper().getText(pdf);
        }
    }

    private static List<String> cidFontType0Names(RenderResult result) throws IOException {
        List<String> names = new ArrayList<>();
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            for (var page : pdf.getPages()) {
                for (COSName name : page.getResources().getFontNames()) {
                    PDFont font = page.getResources().getFont(name);
                    if (font instanceof PDType0Font type0 && type0.getDescendantFont() instanceof PDCIDFontType0) {
                        assertThat(type0.getFontDescriptor().getFontFile3()).isNotNull();
                        names.add(font.getName());
                    }
                }
            }
        }
        return names;
    }

    /** A collection whose members are the given fonts, each placed whole with its table offsets shifted. */
    private static byte[] collection(byte[]... fonts) {
        int[] starts = new int[fonts.length];
        int total = 12 + 4 * fonts.length;
        for (int i = 0; i < fonts.length; i++) {
            total = (total + 3) & ~3;
            starts[i] = total;
            total += fonts[i].length;
        }
        ByteBuffer out = ByteBuffer.allocate(total);
        out.putInt(0x74746366).putInt(0x00010000).putInt(fonts.length);
        for (int start : starts) {
            out.putInt(start);
        }
        for (int i = 0; i < fonts.length; i++) {
            byte[] font = fonts[i].clone();
            ByteBuffer view = ByteBuffer.wrap(font);
            for (int table = 0; table < (view.getShort(4) & 0xFFFF); table++) {
                int at = 12 + table * 16 + 8;
                view.putInt(at, view.getInt(at) + starts[i]);
            }
            out.position(starts[i]);
            out.put(font);
        }
        return out.array();
    }
}
