package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.pdfbox.text.TextPosition;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTblGrid;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTTcPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class DocxTableLayoutE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    /*
     * A new POI document has no w:sectPr, so the renderer uses Word's A4
     * page with 56.7 pt margins.
     */
    private static final float PAGE_LEFT = 56.7f;
    private static final float TEXT_AREA_WIDTH = 595.35f - 2 * 56.7f;
    private static final float DEFAULT_CELL_MARGIN = 5.4f;

    @Test
    void usesGridColumnWidthsAndScalesWideGrids()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            /*
             * Labels are short so they fit the 72 pt column without being
             * wrapped mid-word, which would split them in the extracted text.
             */
            XWPFTable narrow = document.createTable(1, 2);
            narrow.getRow(0).getCell(0).setText("NLA");
            narrow.getRow(0).getCell(1).setText("NRB");
            setGrid(narrow, 1440, 4320);

            document.createParagraph()
                    .createRun()
                    .setText("Giữa hai bảng");

            XWPFTable wide = document.createTable(1, 2);
            wide.getRow(0).getCell(0).setText("WLC");
            wide.getRow(0).getCell(1).setText("WRD");
            setGrid(wide, 7200, 7200);

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "table-grid.docx");

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Map<String, TextPosition> words = wordPositions(pdf);

            assertThat(words.get("NLA").getXDirAdj())
                    .isCloseTo(
                            PAGE_LEFT + DEFAULT_CELL_MARGIN,
                            within(0.5f)
                    );

            /*
             * 1440 twips = 72 pt for the first grid column.
             */
            assertThat(words.get("NRB").getXDirAdj())
                    .isCloseTo(
                            PAGE_LEFT + 72.0f + DEFAULT_CELL_MARGIN,
                            within(0.5f)
                    );

            /*
             * Two 360 pt columns exceed the text area and are scaled down
             * proportionally.
             */
            float scale = TEXT_AREA_WIDTH / 720.0f;

            assertThat(words.get("WRD").getXDirAdj())
                    .isCloseTo(
                            PAGE_LEFT
                                    + 360.0f * scale
                                    + DEFAULT_CELL_MARGIN,
                            within(0.5f)
                    );
        }
    }

    @Test
    void omitsBordersThatAreSetToNil()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFTable table = document.createTable(2, 2);
            table.getRow(0).getCell(0).setText("Không viền A1");
            table.getRow(0).getCell(1).setText("Không viền B1");
            table.getRow(1).getCell(0).setText("Không viền A2");
            table.getRow(1).getCell(1).setText("Không viền B2");

            XWPFTable.XWPFBorderType nil =
                    XWPFTable.XWPFBorderType.NIL;

            table.setTopBorder(nil, 0, 0, "auto");
            table.setBottomBorder(nil, 0, 0, "auto");
            table.setLeftBorder(nil, 0, 0, "auto");
            table.setRightBorder(nil, 0, 0, "auto");
            table.setInsideHBorder(nil, 0, 0, "auto");
            table.setInsideVBorder(nil, 0, 0, "auto");

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "table-no-borders.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            assertThat(normalizedText(pdf)).contains(
                    "Không viền A1",
                    "Không viền B1",
                    "Không viền A2",
                    "Không viền B2"
            );

            assertThat(rectangleCount(pageContent(pdf))).isZero();
        }
    }

    @Test
    void drawsShadingAndMergesVerticalBorders()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFTable table = document.createTable(2, 2);

            XWPFTableCell merged = table.getRow(0).getCell(0);
            merged.setText("Ô gộp dọc");
            merged.setColor("FFFF00");
            tcPr(merged).addNewVMerge().setVal(STMerge.RESTART);

            table.getRow(0).getCell(1).setText("Hàng một");

            /*
             * A continuation merge element has no w:val.
             */
            tcPr(table.getRow(1).getCell(0)).addNewVMerge();

            table.getRow(1).getCell(1).setText("Hàng hai");

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "table-shading-merge.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            String content = pageContent(pdf);

            assertThat(normalizedText(pdf)).contains(
                    "Ô gộp dọc",
                    "Hàng một",
                    "Hàng hai"
            );

            assertThat(content).contains("1 1 0 rg");

            /*
             * One shading fill plus four borders for each of the four cells,
             * minus the two borders inside the vertically merged area.
             */
            assertThat(rectangleCount(content)).isEqualTo(1 + 16 - 2);
        }
    }

    @Test
    void placesCellParagraphsOnSeparateAlignedLines()
            throws Exception {
        byte[] source;

        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFTable table = document.createTable(1, 1);
            XWPFTableCell cell = table.getRow(0).getCell(0);

            cell.setText("FIRSTLINE");

            XWPFParagraph second = cell.addParagraph();
            second.setAlignment(ParagraphAlignment.RIGHT);
            second.createRun().setText("SECONDLINE");

            document.write(output);
            source = output.toByteArray();
        }

        RenderResult result = render(source, "table-cell-paragraphs.docx");

        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            Map<String, TextPosition> words = wordPositions(pdf);

            TextPosition first = words.get("FIRSTLINE");
            TextPosition second = words.get("SECONDLINE");

            assertThat(second.getYDirAdj())
                    .isGreaterThan(first.getYDirAdj());

            assertThat(first.getXDirAdj())
                    .isCloseTo(
                            PAGE_LEFT + DEFAULT_CELL_MARGIN,
                            within(0.5f)
                    );

            assertThat(second.getXDirAdj())
                    .isGreaterThan(PAGE_LEFT + TEXT_AREA_WIDTH / 2.0f);
        }
    }

    private void setGrid(
            XWPFTable table,
            int... twips
    ) {
        CTTblGrid grid = table.getCTTbl().getTblGrid() != null
                ? table.getCTTbl().getTblGrid()
                : table.getCTTbl().addNewTblGrid();

        for (int width : twips) {
            grid.addNewGridCol().setW(BigInteger.valueOf(width));
        }
    }

    private CTTcPr tcPr(XWPFTableCell cell) {
        return cell.getCTTc().isSetTcPr()
                ? cell.getCTTc().getTcPr()
                : cell.getCTTc().addNewTcPr();
    }

    private RenderResult render(
            byte[] source,
            String fileName
    ) throws Exception {
        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve("fonts/NotoSans-Regular.ttf")
        );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(source, fileName)
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        return result;
    }

    private String normalizedText(PDDocument pdf)
            throws IOException {
        return new PDFTextStripper()
                .getText(pdf)
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String pageContent(PDDocument pdf)
            throws IOException {
        try (InputStream input =
                     pdf.getPage(0).getContents()) {
            return new String(
                    input.readAllBytes(),
                    StandardCharsets.ISO_8859_1
            );
        }
    }

    private long rectangleCount(String content) {
        return content.lines()
                .map(String::trim)
                .filter(line -> line.endsWith(" re"))
                .count();
    }

    /**
     * Returns the first glyph position of each extracted word.
     */
    private Map<String, TextPosition> wordPositions(PDDocument pdf)
            throws IOException {
        Map<String, TextPosition> result = new HashMap<>();

        PDFTextStripper stripper = new PDFTextStripper() {
            @Override
            protected void writeString(
                    String text,
                    List<TextPosition> textPositions
            ) throws IOException {
                if (!textPositions.isEmpty()) {
                    result.putIfAbsent(
                            text.trim(),
                            textPositions.get(0)
                    );
                }

                super.writeString(text, textPositions);
            }
        };

        stripper.getText(pdf);

        return result;
    }
}
