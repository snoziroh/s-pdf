package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Where Word breaks a justified line, on the probe of
 * {@code fixtures/corpus/docx/DOCX-JUSTIFY-001}: 199 justified paragraphs whose
 * right indent walks past a break, so each one says whether Word narrowed the
 * spaces to keep the last word or moved it down
 * ({@link vn.fisca.pdfmaker.core.tools.JustifiedBreakProbe} builds the file).
 *
 * <p>Every paragraph starts with its own number, so a line that breaks
 * differently shows up as a line of different text rather than as a shift.</p>
 */
class DocxJustifiedLineBreakE2eTest {

    private static final Path FIXTURE = Path.of("..", "fixtures", "corpus", "docx", "DOCX-JUSTIFY-001");

    @Test
    void breaksJustifiedLinesWhereWordBreaksThem() throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();
        byte[] rendered = renderer.render(RenderRequest.builder(InputDocument.of(
                Files.readAllBytes(FIXTURE.resolve("input.docx")), "input.docx")).build()).output();

        try (PDDocument ours = Loader.loadPDF(rendered);
             PDDocument word = Loader.loadPDF(FIXTURE.resolve("reference.pdf").toFile())) {
            assertThat(ours.getNumberOfPages()).isEqualTo(word.getNumberOfPages());

            List<String> theirs = lines(word);
            List<String> mine = lines(ours);

            assertThat(mine).hasSameSizeAs(theirs);

            for (int index = 0; index < theirs.size(); index++) {
                assertThat(mine.get(index))
                        .as("line %d of %d", index + 1, theirs.size())
                        .isEqualTo(theirs.get(index));
            }
        }
    }

    private static List<String> lines(PDDocument pdf) throws IOException {
        List<String> lines = new ArrayList<>();

        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
            List<TextPosition> glyphs = new ArrayList<>();
            PDFTextStripper stripper = new PDFTextStripper() {
                @Override
                protected void processTextPosition(TextPosition text) {
                    glyphs.add(text);
                }
            };
            stripper.setStartPage(page);
            stripper.setEndPage(page);
            stripper.getText(pdf);

            List<List<TextPosition>> rows = new ArrayList<>();

            for (TextPosition glyph : glyphs) {
                rows.stream()
                        .filter(row -> Math.abs(row.getFirst().getYDirAdj() - glyph.getYDirAdj()) < 1.5f)
                        .findFirst()
                        .orElseGet(() -> {
                            List<TextPosition> row = new ArrayList<>();
                            rows.add(row);
                            return row;
                        })
                        .add(glyph);
            }

            for (List<TextPosition> row : rows) {
                row.sort(Comparator.comparing(TextPosition::getXDirAdj));
                StringBuilder text = new StringBuilder();
                row.forEach(glyph -> text.append(glyph.getUnicode()));
                String line = text.toString().replaceAll("\\s+", " ").strip();

                if (!line.isEmpty()) {
                    lines.add(line);
                }
            }
        }

        return lines;
    }
}
