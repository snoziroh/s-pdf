package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxHeaderFooterTableE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void flattensHeaderAndFooterTablesWithPageNumbersAndWarns()
            throws Exception {
        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve(
                        "fonts/NotoSans-Regular.ttf"
                )
        );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(
                                createDocument(),
                                "header-footer-table.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.metadata().pageCount())
                .isEqualTo(2);

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .HEADER_FOOTER_TABLE_WARNING_CODE,
                        DocxUnsupportedFeatureDetector
                                .HEADER_FOOTER_TABLE_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains("header part")
                .contains("1 table(s)");

        assertThat(result.warnings().get(1).message())
                .contains("footer part")
                .contains("1 table(s)");

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(2);

            String firstPage = pageText(pdf, 1);
            String secondPage = pageText(pdf, 2);

            assertThat(firstPage)
                    .containsSubsequence(
                            "Công ty Fisca",
                            "Số: 12/QĐ-FS"
                    )
                    .containsSubsequence(
                            "Bảo mật nội bộ",
                            "Trang 1"
                    )
                    .contains("Nội dung trang một");

            assertThat(secondPage)
                    .containsSubsequence(
                            "Công ty Fisca",
                            "Số: 12/QĐ-FS"
                    )
                    .containsSubsequence(
                            "Bảo mật nội bộ",
                            "Trang 2"
                    )
                    .contains("Nội dung trang hai");
        }
    }

    private byte[] createDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFRun bodyRun =
                    document.createParagraph()
                            .createRun();

            bodyRun.setText("Nội dung trang một");
            bodyRun.addBreak(BreakType.PAGE);
            bodyRun.setText("Nội dung trang hai");

            CTSectPr section =
                    document.getDocument()
                            .getBody()
                            .isSetSectPr()
                            ? document.getDocument()
                            .getBody()
                            .getSectPr()
                            : document.getDocument()
                            .getBody()
                            .addNewSectPr();

            XWPFHeaderFooterPolicy policy =
                    new XWPFHeaderFooterPolicy(
                            document,
                            section
                    );

            XWPFHeader header = policy.createHeader(
                    XWPFHeaderFooterPolicy.DEFAULT
            );

            XWPFTable headerTable =
                    header.createTable(1, 2);

            headerTable.getRow(0)
                    .getCell(0)
                    .setText("Công ty Fisca");

            headerTable.getRow(0)
                    .getCell(1)
                    .setText("Số: 12/QĐ-FS");

            XWPFFooter footer = policy.createFooter(
                    XWPFHeaderFooterPolicy.DEFAULT
            );

            XWPFTable footerTable =
                    footer.createTable(1, 2);

            footerTable.getRow(0)
                    .getCell(0)
                    .setText("Bảo mật nội bộ");

            XWPFParagraph pageParagraph =
                    footerTable.getRow(0)
                            .getCell(1)
                            .getParagraphArray(0);

            pageParagraph.createRun()
                    .setText("Trang ");

            CTSimpleField pageField =
                    pageParagraph
                            .getCTP()
                            .addNewFldSimple();

            pageField.setInstr(" PAGE ");

            pageField.addNewR()
                    .addNewT()
                    .setStringValue("1");

            document.write(output);

            return output.toByteArray();
        }
    }

    private String pageText(
            PDDocument pdf,
            int pageNumber
    ) throws Exception {
        PDFTextStripper stripper =
                new PDFTextStripper();

        stripper.setStartPage(pageNumber);
        stripper.setEndPage(pageNumber);

        return stripper.getText(pdf)
                .replaceAll("\\s+", " ")
                .trim();
    }
}