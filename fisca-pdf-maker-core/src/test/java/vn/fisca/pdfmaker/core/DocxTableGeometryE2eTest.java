package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxTableGeometryE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    @Test
    void drawsCellRectanglesAndKeepsCellTextSearchable()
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
                                "table-geometry.bin"
                        )
                ).build()
        );

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(1);

            String extracted =
                    new PDFTextStripper()
                            .getText(pdf)
                            .replaceAll("\\s+", " ")
                            .trim();

            assertThat(extracted).contains(
                    "CELL A1",
                    "CELL B1",
                    "CELL A2",
                    "CELL B2"
            );

            String contentStream;

            try (InputStream input =
                         pdf.getPage(0)
                                 .getContents()) {
                contentStream = new String(
                        input.readAllBytes(),
                        StandardCharsets.ISO_8859_1
                );
            }

            long rectangleOperators =
                    contentStream.lines()
                            .map(String::trim)
                            .filter(line ->
                                    line.endsWith(" re"))
                            .count();

            assertThat(rectangleOperators)
                    .isGreaterThanOrEqualTo(4);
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
                    .setText("BEFORE GRID");

            XWPFTable table =
                    document.createTable(2, 2);

            table.getRow(0)
                    .getCell(0)
                    .setText("CELL A1");

            table.getRow(0)
                    .getCell(1)
                    .setText("CELL B1");

            table.getRow(1)
                    .getCell(0)
                    .setText("CELL A2");

            table.getRow(1)
                    .getCell(1)
                    .setText("CELL B2");

            document.createParagraph()
                    .createRun()
                    .setText("AFTER GRID");

            document.write(output);
            return output.toByteArray();
        }
    }
}