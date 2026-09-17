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
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxTableWrappingE2eTest {

    private static final Path FONTS = Path.of(
            "..",
            "fixtures",
            "corpus",
            "fonts"
    );

    private static final String LONG_TEXT =
            "Nội dung dài trong ô phải được xuống dòng "
                    + "mà không làm mất bất kỳ từ tiếng Việt nào "
                    + "và phần kết thúc WRAP END";

    @Test
    void wrapsCellTextWithoutTruncatingContent()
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
                                "table-wrapping.bin"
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
                    "BEFORE WRAPPING TABLE",
                    "SHORT CELL",
                    "SECOND CELL",
                    "AFTER WRAPPING TABLE"
            );

            assertThat(extracted).contains(
                    "Nội dung dài trong ô phải được xuống dòng"
            );

            assertThat(extracted).contains(
                    "không làm mất bất kỳ từ tiếng Việt nào"
            );

            assertThat(extracted).contains(
                    "phần kết thúc WRAP END"
            );

            assertThat(extracted.indexOf(
                    "BEFORE WRAPPING TABLE"
            )).isLessThan(
                    extracted.indexOf(
                            "Nội dung dài trong ô"
                    )
            );

            assertThat(extracted.indexOf(
                    "WRAP END"
            )).isLessThan(
                    extracted.indexOf(
                            "AFTER WRAPPING TABLE"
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
                    .setText(
                            "BEFORE WRAPPING TABLE"
                    );

            XWPFTable table =
                    document.createTable(1, 3);

            table.getRow(0)
                    .getCell(0)
                    .setText(LONG_TEXT);

            table.getRow(0)
                    .getCell(1)
                    .setText("SHORT CELL");

            table.getRow(0)
                    .getCell(2)
                    .setText("SECOND CELL");

            document.createParagraph()
                    .createRun()
                    .setText(
                            "AFTER WRAPPING TABLE"
                    );

            document.write(output);
            return output.toByteArray();
        }
    }
}