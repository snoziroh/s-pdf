package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.xwpf.usermodel.LineSpacingRule;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageMar;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageSz;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Random;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Builds the DOCX behind {@code fixtures/corpus/docx/DOCX-JUSTIFY-001}: justified
 * paragraphs whose right indent walks past the point where Word has to break the
 * first line, so the PDF Word exports shows exactly how far it narrows spaces to
 * keep a word.
 *
 * <p>Each paragraph is one step of one series. A series fixes the word and the
 * font size and starts from a base indent, which sets how many spaces a line
 * holds; the step then takes the line across at least one break. The first token
 * of every paragraph is its identifier, made of digits so that every series has
 * the same leading width.</p>
 *
 * <p>The file declares Word's 2013 compatibility mode. Without it Word lays the
 * text out with the older engine, which never narrows a space, and the fixture
 * would measure nothing (see docs/ENGINEERING_NOTES.md).</p>
 *
 * <pre>{@code
 * mvnw.cmd test-compile -pl fisca-pdf-maker-core -am
 * java -cp fisca-pdf-maker-core/target/test-classes vn.fisca.pdfmaker.core.tools.JustifiedBreakProbe \
 *     fixtures\corpus\docx\DOCX-JUSTIFY-001\input.docx
 * tools\export-office-reference.ps1 -Path fixtures\corpus\docx\DOCX-JUSTIFY-001 -FixtureLayout
 * }</pre>
 */
public final class JustifiedBreakProbe {

    /**
     * @param word repeated word, or {@code *} for words of mixed length
     * @param halfPoints font size in half points, as {@code w:sz} gives it
     * @param baseIndent right indent of the first step, in twips
     * @param stepTwips how much further each step pulls the right edge in
     * @param steps how many paragraphs the series has
     */
    private record Series(String word, int halfPoints, int baseIndent, int stepTwips, int steps) {
    }

    private static final List<Series> SERIES = List.of(
            new Series("nun", 24, 0, 20, 24),
            new Series("nun", 24, 2880, 20, 24),
            new Series("nunun", 24, 0, 20, 35),
            new Series("nunununu", 24, 0, 40, 26),
            new Series("*", 20, 0, 20, 30),
            new Series("*", 24, 0, 20, 30),
            new Series("*", 28, 0, 20, 30)
    );

    /** A4 portrait with one inch margins, as twips. */
    private static final int PAGE_WIDTH = 11906;
    private static final int PAGE_HEIGHT = 16838;
    private static final int MARGIN = 1440;

    private static final String SETTINGS = """
            <?xml version="1.0" encoding="UTF-8" standalone="yes"?>\
            <w:settings xmlns:w="http://schemas.openxmlformats.org/wordprocessingml/2006/main">\
            <w:compat>\
            <w:compatSetting w:name="compatibilityMode"\
             w:uri="http://schemas.microsoft.com/office/word" w:val="15"/>\
            </w:compat></w:settings>""";

    private JustifiedBreakProbe() {
    }

    public static void main(String[] args) throws Exception {
        Path target = Path.of(args.length > 0
                ? args[0]
                : "fixtures/corpus/docx/DOCX-JUSTIFY-001/input.docx");
        ByteArrayOutputStream document = new ByteArrayOutputStream();
        int paragraphs = write(document);

        Files.createDirectories(target.getParent());
        Files.write(target, withWordsCompatibilityMode(document.toByteArray()));
        System.out.println("wrote " + target + " with " + paragraphs + " paragraphs");
    }

    private static int write(OutputStream target) throws Exception {
        int paragraphs = 0;

        try (XWPFDocument document = new XWPFDocument()) {
            CTSectPr section = document.getDocument().getBody().addNewSectPr();
            CTPageSz size = section.addNewPgSz();
            size.setW(BigInteger.valueOf(PAGE_WIDTH));
            size.setH(BigInteger.valueOf(PAGE_HEIGHT));
            CTPageMar margins = section.addNewPgMar();
            margins.setLeft(BigInteger.valueOf(MARGIN));
            margins.setRight(BigInteger.valueOf(MARGIN));
            margins.setTop(BigInteger.valueOf(MARGIN));
            margins.setBottom(BigInteger.valueOf(MARGIN));

            for (Series series : SERIES) {
                for (int step = 0; step < series.steps(); step++) {
                    int indent = series.baseIndent() + step * series.stepTwips();
                    float points = series.halfPoints() / 2.0f;
                    float available = (PAGE_WIDTH - 2 * MARGIN - indent) / 20.0f;
                    XWPFParagraph paragraph = document.createParagraph();
                    paragraph.setAlignment(ParagraphAlignment.BOTH);
                    paragraph.setIndentationRight(indent);
                    paragraph.setSpacingAfter(0);
                    // The file carries no styles, so Word would otherwise fall back on the 1.08
                    // lines of its own Normal style and paginate differently from the markup.
                    paragraph.setSpacingBetween(1.0, LineSpacingRule.AUTO);
                    XWPFRun run = paragraph.createRun();
                    run.setFontFamily("Times New Roman");
                    run.setFontSize(points);
                    run.setText(text(String.format("%03d", paragraphs), series.word(), points, available));
                    paragraphs++;
                }
            }

            document.write(target);
        }

        return paragraphs;
    }

    /** Identifier, then enough words to spill onto a second line. */
    private static String text(String id, String word, float size, float available) {
        StringBuilder text = new StringBuilder(id);
        Random random = new Random(id.hashCode());
        float width = id.length() * 0.5f * size;

        while (width < available * 1.3f) {
            String next = "*".equals(word) ? mixedWord(random) : word;
            text.append(' ').append(next);
            width += (0.25f + emWidth(next)) * size;
        }

        return text.toString();
    }

    private static String mixedWord(Random random) {
        StringBuilder word = new StringBuilder();
        int length = 2 + random.nextInt(9);

        for (int index = 0; index < length; index++) {
            word.append("nunum".charAt(random.nextInt(5)));
        }

        return word.toString();
    }

    /** Width of a word in em: 'm' is 778 per 1000 in Times New Roman, 'n' and 'u' 500. */
    private static float emWidth(String word) {
        float width = 0.0f;

        for (int index = 0; index < word.length(); index++) {
            width += word.charAt(index) == 'm' ? 0.778f : 0.5f;
        }

        return width;
    }

    /**
     * Replaces the settings POI writes, which declare no compatibility mode at
     * all, so Word lays the file out with its current engine.
     */
    private static byte[] withWordsCompatibilityMode(byte[] document) throws Exception {
        ByteArrayOutputStream target = new ByteArrayOutputStream();

        try (ZipInputStream source = new ZipInputStream(new ByteArrayInputStream(document));
             ZipOutputStream out = new ZipOutputStream(target)) {
            for (ZipEntry entry = source.getNextEntry(); entry != null; entry = source.getNextEntry()) {
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write("word/settings.xml".equals(entry.getName())
                        ? SETTINGS.getBytes(StandardCharsets.UTF_8)
                        : source.readAllBytes());
                out.closeEntry();
            }
        }

        return target.toByteArray();
    }
}
