package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Compares DOCX-BASE-001 with the PDF Microsoft Word exported from it.
 */
class DocxWordReferenceLayoutE2eTest {

    private static final Path FIXTURE = Path.of(
            "..", "fixtures", "corpus", "docx", "DOCX-BASE-001"
    );

    @Test
    void placesEveryLineWhereWordPlacesIt() throws Exception {
        RenderResult result = FiscaPdfMaker.createRenderer().render(RenderRequest.builder(
                InputDocument.of(Files.readAllBytes(FIXTURE.resolve("input.docx")))
        ).build());

        try (PDDocument ours = Loader.loadPDF(result.output());
             PDDocument word = Loader.loadPDF(FIXTURE.resolve("reference.pdf").toFile())) {
            assertThat(ours.getNumberOfPages()).isEqualTo(word.getNumberOfPages());

            for (int page = 1; page <= word.getNumberOfPages(); page++) {
                List<Line> expected = lines(word, page);
                List<Line> actual = lines(ours, page);

                assertThat(actual).as("lines on page %d", page).hasSameSizeAs(expected);

                for (int index = 0; index < expected.size(); index++) {
                    Line wordLine = expected.get(index);
                    Line ourLine = actual.get(index);

                    assertThat(ourLine.text())
                            .as("text of page %d line %d", page, index + 1)
                            .isEqualTo(wordLine.text());
                    assertThat(ourLine.baseline())
                            .as("baseline of '%s'", wordLine.text())
                            .isCloseTo(wordLine.baseline(), within(1.0f));
                    assertThat(ourLine.left())
                            .as("left edge of '%s'", wordLine.text())
                            .isCloseTo(wordLine.left(), within(1.0f));
                }
            }
        }
    }

    private static List<Line> lines(PDDocument pdf, int page) throws IOException {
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

        List<List<TextPosition>> grouped = new ArrayList<>();

        for (TextPosition glyph : glyphs) {
            List<TextPosition> line = grouped.stream()
                    .filter(candidate -> Math.abs(candidate.getFirst().getYDirAdj() - glyph.getYDirAdj()) < 1.5f)
                    .findFirst()
                    .orElse(null);

            if (line == null) {
                line = new ArrayList<>();
                grouped.add(line);
            }

            line.add(glyph);
        }

        List<Line> result = new ArrayList<>();

        for (List<TextPosition> line : grouped) {
            line.sort((first, second) -> Float.compare(first.getXDirAdj(), second.getXDirAdj()));
            StringBuilder text = new StringBuilder();
            line.forEach(glyph -> text.append(glyph.getUnicode()));
            String normalized = text.toString().replaceAll("\\s+", "");

            if (!normalized.isEmpty()) {
                result.add(new Line(normalized, line.getFirst().getYDirAdj(), line.getFirst().getXDirAdj()));
            }
        }

        result.sort((first, second) -> Float.compare(first.baseline(), second.baseline()));
        return result;
    }

    private record Line(String text, float baseline, float left) {
    }
}
