package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Word keeps a paragraph's first line off the bottom of a page unless the
 * style hierarchy switches widow/orphan control off. {@code HD-CA.docx}
 * declares it nowhere; left as a lone line on page 2, the paragraph pushed
 * every placeholder of page 3 up by a line (20.7pt). Its body sits in one
 * table cell, so the rule has to hold where a row splits across pages too.
 */
class DocxWidowControlE2eTest {

    private static final Path FONTS = Path.of("..", "fixtures", "corpus", "fonts");

    @ParameterizedTest(name = "in table: {0}")
    @ValueSource(booleans = {false, true})
    void movesALoneFirstLineToTheNextPageByDefault(boolean inTable) throws Exception {
        int fillers = fillersLeavingOneLineOnPageOne(inTable);

        try (PDDocument pdf = render(document(fillers, null, inTable))) {
            assertThat(pageOf(pdf, "LINEONE")).isEqualTo(2);
            assertThat(pageOf(pdf, "LINETWO")).isEqualTo(2);
        }
    }

    @ParameterizedTest(name = "in table: {0}")
    @ValueSource(booleans = {false, true})
    void leavesTheLineWhenTheParagraphTurnsControlOff(boolean inTable) throws Exception {
        int fillers = fillersLeavingOneLineOnPageOne(inTable);

        try (PDDocument pdf = render(document(fillers, false, inTable))) {
            assertThat(pageOf(pdf, "LINEONE")).isEqualTo(1);
            assertThat(pageOf(pdf, "LINETWO")).isEqualTo(2);
        }
    }

    /** Filler count that leaves exactly the first line on page 1 when nothing moves it. */
    private static int fillersLeavingOneLineOnPageOne(boolean inTable) throws Exception {
        for (int fillers = 1; fillers < 120; fillers++) {
            try (PDDocument pdf = render(document(fillers, false, inTable))) {
                if (pageOf(pdf, "LINEONE") == 1 && pageOf(pdf, "LINETWO") == 2) {
                    return fillers;
                }
            }
        }

        throw new AssertionError("No filler count splits the paragraph after its first line");
    }

    private static PDDocument render(byte[] source) throws Exception {
        DocumentRenderer renderer = new DefaultDocumentRenderer(NotoSansFontSet.fromDirectory(FONTS));
        byte[] rendered = renderer.render(RenderRequest.builder(
                InputDocument.of(source, "widow.docx")).build()).output();

        return Loader.loadPDF(rendered);
    }

    private static int pageOf(PDDocument pdf, String marker) throws IOException {
        for (int page = 1; page <= pdf.getNumberOfPages(); page++) {
            PDFTextStripper stripper = new PDFTextStripper();
            stripper.setStartPage(page);
            stripper.setEndPage(page);

            if (stripper.getText(pdf).contains(marker)) {
                return page;
            }
        }

        throw new AssertionError("Marker " + marker + " not found");
    }

    /**
     * Single-line fillers, then a three-line paragraph broken with
     * {@code w:br}, in the body or all in one table cell.
     * {@code widowControl} null leaves the element out.
     */
    private static byte[] document(int fillers, Boolean widowControl, boolean inTable) throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output = new ByteArrayOutputStream()) {
            XWPFTableCell cell = inTable ? document.createTable(1, 1).getRow(0).getCell(0) : null;
            Supplier<XWPFParagraph> paragraphs = inTable ? cell::addParagraph : document::createParagraph;

            for (int index = 0; index < fillers; index++) {
                paragraphs.get().createRun().setText("FILLER " + index);
            }

            XWPFParagraph paragraph = paragraphs.get();

            if (widowControl != null) {
                paragraph.getCTP().addNewPPr().addNewWidowControl()
                        .setVal(widowControl);
            }

            XWPFRun run = paragraph.createRun();
            run.setText("LINEONE");
            run.addBreak();
            run.setText("LINETWO");
            run.addBreak();
            run.setText("LINETHREE");

            if (inTable) {
                // Drop the empty paragraph a new cell starts with.
                cell.removeParagraph(0);
            }

            document.write(output);

            return output.toByteArray();
        }
    }
}
