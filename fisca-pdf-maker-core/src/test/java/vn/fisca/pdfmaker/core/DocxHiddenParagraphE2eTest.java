package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * Hidden text takes no room. A paragraph whose mark carries {@code w:vanish}
 * and holds nothing visible is folded into the next one by Word, so it must not
 * leave an empty line behind: in {@code DOCX-TPL-005} one such paragraph pushed
 * everything after it down by a line and moved two signature placeholders.
 */
class DocxHiddenParagraphE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");

    @Test
    void givesNoHeightToAHiddenEmptyParagraph() throws Exception {
        float withHidden = distanceBetweenMarkers(true);
        float withoutHidden = distanceBetweenMarkers(false);

        assertThat(withHidden).isCloseTo(withoutHidden, within(0.01f));
    }

    @Test
    void leavesTheTextOfHiddenRunsOut() throws Exception {
        DocumentRenderer renderer = new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS));
        byte[] rendered = renderer.render(RenderRequest.builder(
                InputDocument.of(document(true), "hidden.docx")).build()).output();

        try (PDDocument pdf = Loader.loadPDF(rendered)) {
            assertThat(new PDFTextStripper().getText(pdf)).doesNotContain("HIDDEN");
        }
    }

    /** Baseline distance from the first marker to the second. */
    private float distanceBetweenMarkers(boolean hiddenParagraph) throws Exception {
        DocumentRenderer renderer = new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS));
        byte[] rendered = renderer.render(RenderRequest.builder(
                InputDocument.of(document(hiddenParagraph), "hidden.docx")).build()).output();

        try (PDDocument pdf = Loader.loadPDF(rendered)) {
            return baselineOf(pdf, "SECOND") - baselineOf(pdf, "FIRST");
        }
    }

    private static float baselineOf(PDDocument pdf, String marker) throws IOException {
        List<TextPosition> glyphs = new ArrayList<>();
        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(String text, List<TextPosition> positions) {
                if (text.contains(marker)) {
                    glyphs.addAll(positions);
                }
            }
        };
        stripper.getText(pdf);

        assertThat(glyphs).as("marker %s", marker).isNotEmpty();

        return glyphs.getFirst().getYDirAdj();
    }

    /**
     * Two visible paragraphs, optionally with a paragraph between them whose
     * mark and only run are hidden.
     */
    private static byte[] document(boolean hiddenParagraph) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            document.createParagraph().createRun().setText("FIRST");

            if (hiddenParagraph) {
                XWPFParagraph hidden = document.createParagraph();
                hidden.getCTP().addNewPPr().addNewRPr().addNewVanish();
                XWPFRun run = hidden.createRun();
                run.setText("HIDDEN");
                run.getCTR().addNewRPr().addNewVanish();
            }

            document.createParagraph().createRun().setText("SECOND");
            document.write(output);

            return output.toByteArray();
        }
    }
}
