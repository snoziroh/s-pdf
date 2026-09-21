package vn.fisca.pdfmaker.core;

import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CorpusComparisonTest {

    @Test
    void addsHighlightedAndFilledVariantsOnlyToTemplates(@TempDir Path corpus) throws Exception {
        Path template = docx(corpus.resolve("hop dong.docx"), "Bên A: {{ten_khach_hang}}, ngày {{ngay}}");
        Path filled = docx(corpus.resolve("da dien.docx"), "Bên A: Công ty Đức Hòa");
        Files.writeString(corpus.resolve("hop dong.docx.values.properties"), "ten_khach_hang=Hộ kinh doanh Lê Lợi\n",
                StandardCharsets.UTF_8);

        List<CorpusComparison.Input> variants = CorpusComparison.variants(template);

        assertThat(variants).extracting(CorpusComparison.Input::fileName)
                .containsExactly("hop dong.docx", "hop dong.highlighted.docx", "hop dong.filled.docx");
        assertThat(text(variants.get(2).bytes()))
                .as("values file first, generated sample for the rest")
                .isEqualTo("Bên A: Hộ kinh doanh Lê Lợi, ngày 15");
        assertThat(CorpusComparison.variants(filled)).extracting(CorpusComparison.Input::variant)
                .containsExactly(CorpusComparison.Variant.ORIGINAL);
    }

    @Test
    void countsOnlyWarningsThatLeaveContentOutAsDroppingIt() {
        assertThat(CorpusComparison.dropsContent("DOCX_UNSUPPORTED_DRAWING")).isTrue();
        assertThat(CorpusComparison.dropsContent("DOCX_NOTES_NOT_RENDERED")).isTrue();
        assertThat(CorpusComparison.dropsContent("XLSX_DRAWING_NOT_RENDERED")).isTrue();
        assertThat(CorpusComparison.dropsContent("DOCX_MISSING_GLYPHS_REPLACED")).isTrue();
        assertThat(CorpusComparison.dropsContent("DOCX_COLUMNS_APPROXIMATED")).isFalse();
        assertThat(CorpusComparison.dropsContent("DOCX_PAGE_BORDERS_NOT_RENDERED")).isFalse();
        assertThat(CorpusComparison.dropsContent("DOCX_FONT_SUBSTITUTED")).isFalse();
    }

    @Test
    void reportsRelocationMovementOnLeftAndLowerEdges() {
        OfficeReferenceComparison comparison = new OfficeReferenceComparison(2, 2, List.of(
                new OfficeReferenceComparison.Delta("a#1", 1, 1, 1, -3, 20),
                new OfficeReferenceComparison.Delta("b#1", 1, 1, 4, 2, 0),
                new OfficeReferenceComparison.Delta("c#1", 2, 2, 8, 1, 0),
                new OfficeReferenceComparison.Delta("wrong#1", 2, 1, 100, 100, 100)),
                List.of("missing#1"), List.of("extra#1"), 1);

        assertThat(CorpusComparison.relocationRow("comparison", List.of(comparison)))
                .isEqualTo("| comparison | 5 | 3 | 1 | 1 / 1 | 4.0 | 8.0 | 8.0 | 8.0 "
                        + "| 0 | 2 | 2 | 3 | 3 | 3 | 3 |");
    }

    private static Path docx(Path file, String text) throws Exception {
        try (XWPFDocument document = new XWPFDocument(); OutputStream out = Files.newOutputStream(file)) {
            document.createParagraph().createRun().setText(text);
            document.write(out);
        }
        return file;
    }

    private static String text(byte[] docx) throws Exception {
        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(docx))) {
            return document.getParagraphs().getFirst().getText();
        }
    }
}
