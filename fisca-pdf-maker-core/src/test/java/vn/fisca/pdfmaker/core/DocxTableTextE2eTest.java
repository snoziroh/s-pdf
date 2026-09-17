package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxTableTextE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    @Test
    void preservesTableOrderAndSkipsMergeContinuations()
            throws Exception {
        byte[] source = createDocument();

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(
                        NotoSansFontSet.fromDirectory(
                                FONTS
                        )
                );

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                source,
                                "table-text.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isGreaterThanOrEqualTo(1);

            String extracted =
                    new PDFTextStripper()
                            .getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(extracted).contains(
                    "BEFORE TABLE",
                    "HORIZONTAL MERGE",
                    "ROW ONE VALUE",
                    "VERTICAL MERGE",
                    "ROW TWO VALUE",
                    "AFTER TABLE"
            );

            assertThat(extracted).doesNotContain(
                    "HORIZONTAL DUPLICATE",
                    "VERTICAL DUPLICATE"
            );

            assertThat(extracted.indexOf(
                    "BEFORE TABLE"
            )).isLessThan(
                    extracted.indexOf(
                            "HORIZONTAL MERGE"
                    )
            );

            assertThat(extracted.indexOf(
                    "HORIZONTAL MERGE"
            )).isLessThan(
                    extracted.indexOf(
                            "ROW ONE VALUE"
                    )
            );

            assertThat(extracted.indexOf(
                    "ROW ONE VALUE"
            )).isLessThan(
                    extracted.indexOf(
                            "VERTICAL MERGE"
                    )
            );

            assertThat(extracted.indexOf(
                    "VERTICAL MERGE"
            )).isLessThan(
                    extracted.indexOf(
                            "ROW TWO VALUE"
                    )
            );

            assertThat(extracted.indexOf(
                    "ROW TWO VALUE"
            )).isLessThan(
                    extracted.indexOf(
                            "AFTER TABLE"
                    )
            );
        }
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {

            document.createParagraph()
                    .createRun()
                    .setText("BEFORE TABLE");

            XWPFTable table =
                    document.createTable(3, 3);

            XWPFTableRow firstRow =
                    table.getRow(0);

            setCellText(
                    firstRow.getCell(0),
                    "HORIZONTAL MERGE"
            );

            setHorizontalMerge(
                    firstRow.getCell(0),
                    STMerge.RESTART
            );

            setCellText(
                    firstRow.getCell(1),
                    "HORIZONTAL DUPLICATE"
            );

            setHorizontalMerge(
                    firstRow.getCell(1),
                    STMerge.CONTINUE
            );

            setCellText(
                    firstRow.getCell(2),
                    "ROW ONE VALUE"
            );

            XWPFTableRow secondRow =
                    table.getRow(1);

            setCellText(
                    secondRow.getCell(0),
                    "VERTICAL MERGE"
            );

            setVerticalMerge(
                    secondRow.getCell(0),
                    STMerge.RESTART
            );

            setCellText(
                    secondRow.getCell(1),
                    "ROW TWO VALUE"
            );

            setCellText(
                    secondRow.getCell(2),
                    "ROW TWO EXTRA"
            );

            XWPFTableRow thirdRow =
                    table.getRow(2);

            setCellText(
                    thirdRow.getCell(0),
                    "VERTICAL DUPLICATE"
            );

            setVerticalMerge(
                    thirdRow.getCell(0),
                    STMerge.CONTINUE
            );

            setCellText(
                    thirdRow.getCell(1),
                    "ROW THREE VALUE"
            );

            setCellText(
                    thirdRow.getCell(2),
                    "ROW THREE EXTRA"
            );

            document.createParagraph()
                    .createRun()
                    .setText("AFTER TABLE");

            document.write(output);
            return output.toByteArray();
        }
    }

    private void setCellText(
            XWPFTableCell cell,
            String text
    ) {
        XWPFTableRow row = cell.getTableRow();

        cell.removeParagraph(0);
        cell.addParagraph()
                .createRun()
                .setText(text);

        /*
         * Keep a reference to the row alive for POI implementations
         * that lazily connect cell body objects.
         */
        assertThat(row).isNotNull();
    }

    private void setHorizontalMerge(
            XWPFTableCell cell,
            STMerge.Enum value
    ) {
        var properties =
                cell.getCTTc().isSetTcPr()
                        ? cell.getCTTc().getTcPr()
                        : cell.getCTTc().addNewTcPr();

        var merge = properties.isSetHMerge()
                ? properties.getHMerge()
                : properties.addNewHMerge();

        merge.setVal(value);
    }

    private void setVerticalMerge(
            XWPFTableCell cell,
            STMerge.Enum value
    ) {
        var properties =
                cell.getCTTc().isSetTcPr()
                        ? cell.getCTTc().getTcPr()
                        : cell.getCTTc().addNewTcPr();

        var merge = properties.isSetVMerge()
                ? properties.getVMerge()
                : properties.addNewVMerge();

        merge.setVal(value);
    }
}