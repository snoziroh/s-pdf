package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFCell;
import org.apache.poi.xssf.usermodel.XSSFSheet;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.spreadsheetml.x2006.main.STCellType;
import vn.fisca.pdfmaker.api.FormulaRecalculation;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderOptions;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;
import vn.fisca.pdfmaker.api.exception.RenderException;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Path;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * A spreadsheet stores a formula next to the value last computed for it, and
 * writing a new value into a cell does not refresh the results of the
 * formulas reading it. Excel settles who recalculates with the
 * {@code fullCalcOnLoad} flag, and these tests pin this library to the same
 * answer so a template filled in by another process prints the way Excel
 * prints it.
 */
class XlsxFormulaRecalculationE2eTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");

    /**
     * The value a template holds after a process wrote into {@code A1}
     * without recalculating: {@code B1} still shows the old product.
     */
    private static final String STORED = "20";

    /** What {@code B1} shows once its formula is recalculated. */
    private static final String RECALCULATED = "50";

    @Test
    void keepsStoredResultsWhenTheWorkbookDoesNotAskForRecalculation()
            throws Exception {
        RenderResult result = render(staleWorkbook(false));

        assertThat(result.warnings()).isEmpty();
        assertThat(text(result)).contains(STORED)
                .doesNotContain(RECALCULATED);
    }

    @Test
    void recalculatesEveryFormulaWhenTheWorkbookAsksOnLoad()
            throws Exception {
        RenderResult result = render(staleWorkbook(true));

        assertThat(result.warnings()).isEmpty();
        assertThat(text(result)).contains(RECALCULATED)
                .doesNotContain(STORED);
    }

    @Test
    void recalculatesEveryFormulaWhenTheCallerAsks() throws Exception {
        RenderResult result = render(
                staleWorkbook(false),
                options(FormulaRecalculation.ALWAYS)
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(text(result)).contains(RECALCULATED)
                .doesNotContain(STORED);
    }

    @Test
    void rendersStoredResultsWhenTheCallerRefusesRecalculation()
            throws Exception {
        RenderResult result = render(
                staleWorkbook(true),
                options(FormulaRecalculation.NEVER)
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(text(result)).contains(STORED)
                .doesNotContain(RECALCULATED);
    }

    /**
     * Excel writes a formula without a result when it expects the reader to
     * compute one, so the cell is computed even though the workbook does not
     * ask for a full recalculation.
     */
    @Test
    void computesAFormulaCellThatHasNoStoredResult() throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Tinh");
            sheet.createRow(0).createCell(0).setCellValue("Tổng");

            XSSFCell missing = sheet.getRow(0).createCell(1);
            missing.setCellFormula("40+2");
            clearStoredResult(missing);
        });

        RenderResult computed = render(source);

        assertThat(computed.warnings()).isEmpty();
        assertThat(text(computed)).contains("Tổng", "42");

        RenderResult asStored = render(
                source,
                options(FormulaRecalculation.NEVER)
        );

        assertThat(asStored.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(XlsxRenderer.FORMULA_CACHE_WARNING_CODE);
        assertThat(asStored.warnings().get(0).message()).contains("Tinh!B1");
        assertThat(text(asStored)).contains("Tổng").doesNotContain("42");
    }

    /**
     * POI does not implement every Excel function. Rendering the results the
     * workbook already holds beats losing the page, so the failure is a
     * warning.
     */
    @Test
    void warnsAndKeepsStoredResultsWhenAFormulaCannotBeComputed()
            throws Exception {
        byte[] source = workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Tinh");
            XSSFCell unsupported = sheet.createRow(0).createCell(0);
            unsupported.setCellFormula("BAHTTEXT(1)");
            unsupported.getCTCell().setT(STCellType.STR);
            unsupported.getCTCell().setV("mot bat chan");

            XSSFCell stale = sheet.createRow(1).createCell(0);
            stale.setCellFormula("2*10");
            stale.getCTCell().setV(STORED);

            workbook.setForceFormulaRecalculation(true);
        });

        RenderResult result = render(source);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        XlsxRenderer.RECALCULATION_FAILED_WARNING_CODE
                );
        assertThat(text(result)).contains(STORED);

        assertThatThrownBy(() -> render(
                source,
                RenderOptions.builder().failOnWarnings(true).build()
        ))
                .isInstanceOf(RenderException.class)
                .hasMessageContaining(
                        XlsxRenderer.RECALCULATION_FAILED_WARNING_CODE
                );
    }

    /**
     * Builds the workbook a template renderer leaves behind: {@code A1} was
     * overwritten with 5 while {@code B1} still stores the product of the
     * value before it.
     */
    private static byte[] staleWorkbook(boolean recalculateOnLoad)
            throws IOException {
        return workbook(workbook -> {
            XSSFSheet sheet = workbook.createSheet("Tinh");
            XSSFCell source = sheet.createRow(0).createCell(0);
            source.setCellValue(2);

            XSSFCell product = sheet.getRow(0).createCell(1);
            product.setCellFormula("A1*10");
            product.getCTCell().setV(STORED);

            source.setCellValue(5);

            if (recalculateOnLoad) {
                workbook.setForceFormulaRecalculation(true);
            }
        });
    }

    private static void clearStoredResult(XSSFCell cell) {
        if (cell.getCTCell().isSetV()) {
            cell.getCTCell().unsetV();
        }
    }

    private static RenderOptions options(FormulaRecalculation mode) {
        return RenderOptions.builder().formulaRecalculation(mode).build();
    }

    private static byte[] workbook(Consumer<XSSFWorkbook> author)
            throws IOException {
        try (XSSFWorkbook workbook = new XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            author.accept(workbook);
            workbook.write(bytes);
            return bytes.toByteArray();
        }
    }

    private static RenderResult render(byte[] source) throws Exception {
        return render(source, RenderOptions.defaults());
    }

    private static RenderResult render(byte[] source, RenderOptions options)
            throws Exception {
        return new DefaultDocumentRenderer(
                NotoSansFontSet.fromDirectory(CORPUS.resolve("fonts"))
        ).render(RenderRequest.builder(
                        InputDocument.of(source, "input.xlsx")
                )
                .options(options)
                .build());
    }

    private static String text(RenderResult result) throws IOException {
        try (PDDocument pdf = Loader.loadPDF(result.output())) {
            return new PDFTextStripper().getText(pdf).replaceAll("\\s+", " ");
        }
    }
}
