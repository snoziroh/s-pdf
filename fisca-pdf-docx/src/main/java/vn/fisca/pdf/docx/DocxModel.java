package vn.fisca.pdf.docx;

import java.util.ArrayList;
import java.util.List;

/** The Word document as blocks, measured in points; {@link DocxWriter} serializes it. */
final class DocxModel {

    enum Align { LEFT, CENTER, RIGHT, BOTH }

    /** A run of text in one style; {@code tab} runs are a tab character with no text. */
    record Run(String text, String font, double size, boolean bold, boolean italic, int rgb, boolean tab) {
        static Run tabRun() {
            return new Run("", null, 0, false, false, 0, true);
        }
    }

    interface Block {
    }

    static final class Paragraph implements Block {
        final List<Run> runs = new ArrayList<>();
        final List<Double> tabStops = new ArrayList<>();
        Align align = Align.LEFT;
        double indentLeft;
        double firstLine;
        double spaceBefore;
        /** Line pitch as a multiple of single spacing; 0 for the default. */
        double lineFactor;
        int headingLevel;
        boolean pageBreakBefore;
        /** Font size of the paragraph mark (for empty paragraphs). */
        double markSize;

        boolean isEmpty() {
            return runs.isEmpty();
        }
    }

    record Picture(int media, double width, double height, Align align, double indentLeft, double spaceBefore,
                   boolean pageBreakBefore) implements Block {
    }

    static final class Table implements Block {
        final List<Double> columnWidths = new ArrayList<>();
        final List<List<Paragraph>> rows = new ArrayList<>();
        double indentLeft;
        double spaceBefore;
        boolean pageBreakBefore;
    }

    /** An image file in word/media. */
    record Media(byte[] data, boolean jpeg, int pixelWidth, int pixelHeight) {
    }

    final List<Block> blocks = new ArrayList<>();
    final List<Media> media = new ArrayList<>();
    double pageWidth = 595.28;
    double pageHeight = 841.89;
    double marginLeft = 72;
    double marginRight = 72;
    double marginTop = 72;
    double marginBottom = 72;
    String title;
}
