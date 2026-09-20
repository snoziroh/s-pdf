package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.contentstream.PDFGraphicsStreamEngine;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.graphics.image.PDImage;
import org.apache.poi.ss.usermodel.Cell;
import org.apache.poi.ss.usermodel.CellStyle;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.usermodel.Sheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.awt.geom.Point2D;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * The second of workflow-module's three conversions renders a template whose
 * placeholder cells were filled yellow by {@code XlsxTemplateHighlighter},
 * and reads placeholder coordinates off the result. Painting a cell must
 * therefore leave every placeholder exactly where the plain template put it.
 */
class XlsxHighlightedTemplateE2eTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /** The yellow {@code IndexedColors.YELLOW} resolves to, as PDF components. */
    private static final float[] YELLOW = {1.0f, 1.0f, 0.0f};

    private static final double BOX_EPSILON = 0.01;
    private static final float COLOUR_EPSILON = 0.01f;

    @ParameterizedTest
    @ValueSource(strings = {"XLSX-TPL-001", "XLSX-TPL-002"})
    void highlightingPlaceholderCellsMovesNothing(String fixture)
            throws Exception {
        byte[] template = Files.readAllBytes(
                CORPUS.resolve("xlsx").resolve(fixture).resolve("input.xlsx")
        );

        RenderResult plain = render(template);
        RenderResult highlighted = render(highlight(template));

        assertThat(highlighted.warnings())
                .extracting(RenderWarning::code)
                .containsExactlyInAnyOrderElementsOf(
                        plain.warnings().stream().map(RenderWarning::code).toList()
                );
        assertThat(highlighted.metadata().pageCount())
                .isEqualTo(plain.metadata().pageCount());

        Map<String, PlaceholderBoxes.Box> before =
                PlaceholderBoxes.byKey(PlaceholderBoxes.read(plain.output()));
        Map<String, PlaceholderBoxes.Box> after =
                PlaceholderBoxes.byKey(PlaceholderBoxes.read(highlighted.output()));

        assertThat(after.keySet()).isEqualTo(before.keySet());
        assertThat(before).isNotEmpty();

        before.forEach((key, expected) -> {
            PlaceholderBoxes.Box actual = after.get(key);

            assertThat(actual.page()).as(key).isEqualTo(expected.page());
            assertThat(actual.x()).as(key).isCloseTo(expected.x(), within(BOX_EPSILON));
            assertThat(actual.y()).as(key).isCloseTo(expected.y(), within(BOX_EPSILON));
            assertThat(actual.width()).as(key).isCloseTo(expected.width(), within(BOX_EPSILON));
            assertThat(actual.height()).as(key).isCloseTo(expected.height(), within(BOX_EPSILON));
        });

        assertThat(fills(highlighted.output()))
                .as("the highlight is painted, not silently dropped")
                .anySatisfy(colour -> assertThat(colour).containsExactly(YELLOW, within(COLOUR_EPSILON)));
        assertThat(fills(plain.output()))
                .noneSatisfy(colour -> assertThat(colour).containsExactly(YELLOW, within(COLOUR_EPSILON)));
    }

    /**
     * Repeats what {@code XlsxTemplateHighlighter} does: every string cell
     * holding a placeholder keeps its style but is filled solid yellow.
     */
    private static byte[] highlight(byte[] template) throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook(
                new ByteArrayInputStream(template)
        );
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            Map<Short, CellStyle> styles = new HashMap<>();

            for (Sheet sheet : workbook) {
                for (Row row : sheet) {
                    for (Cell cell : row) {
                        if (cell.getCellType() != CellType.STRING
                                || !PlaceholderBoxes.TOKEN
                                .matcher(cell.getRichStringCellValue().getString())
                                .find()) {
                            continue;
                        }

                        cell.setCellStyle(styles.computeIfAbsent(
                                cell.getCellStyle().getIndex(),
                                ignored -> {
                                    CellStyle style = workbook.createCellStyle();
                                    style.cloneStyleFrom(cell.getCellStyle());
                                    style.setFillForegroundColor(
                                            IndexedColors.YELLOW.getIndex()
                                    );
                                    style.setFillPattern(
                                            FillPatternType.SOLID_FOREGROUND
                                    );
                                    return style;
                                }
                        ));
                    }
                }
            }

            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    /** Non-stroking colours of every filled path in the document. */
    private static List<float[]> fills(byte[] pdf) throws IOException {
        List<float[]> colours = new ArrayList<>();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            for (PDPage page : document.getPages()) {
                new FillRecorder(page, colours).processPage(page);
            }
        }

        return colours;
    }

    private static RenderResult render(byte[] source) throws Exception {
        DocumentRenderer renderer = FiscaPdfMaker.builder()
                .systemFonts(false)
                .downloadFonts(false)
                .bundledFonts(true)
                .fontDirectories(List.of())
                .build();

        return renderer.render(RenderRequest.builder(
                InputDocument.of(source, "input.xlsx")
        ).build());
    }

    private static final class FillRecorder extends PDFGraphicsStreamEngine {

        private final List<float[]> colours;

        private FillRecorder(PDPage page, List<float[]> colours) {
            super(page);
            this.colours = colours;
        }

        @Override
        public void fillPath(int windingRule) throws IOException {
            colours.add(getGraphicsState().getNonStrokingColor()
                    .getComponents().clone());
        }

        @Override
        public void fillAndStrokePath(int windingRule) throws IOException {
            fillPath(windingRule);
        }

        @Override
        public void drawImage(PDImage image) {
        }

        @Override
        public void appendRectangle(Point2D p0, Point2D p1, Point2D p2, Point2D p3) {
        }

        @Override
        public void clip(int windingRule) {
        }

        @Override
        public void moveTo(float x, float y) {
        }

        @Override
        public void lineTo(float x, float y) {
        }

        @Override
        public void curveTo(float x1, float y1, float x2, float y2, float x3, float y3) {
        }

        @Override
        public Point2D getCurrentPoint() {
            return new Point2D.Float();
        }

        @Override
        public void closePath() {
        }

        @Override
        public void endPath() {
        }

        @Override
        public void strokePath() {
        }

        @Override
        public void shadingFill(COSName shadingName) {
        }
    }
}
