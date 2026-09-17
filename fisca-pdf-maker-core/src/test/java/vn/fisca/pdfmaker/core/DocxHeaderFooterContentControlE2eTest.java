package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFHeader;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSdtContentBlock;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxHeaderFooterContentControlE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersHeaderAndFooterContentControlsWithPageNumbers()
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
                                "header-footer-content-control.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        assertThat(result.warnings())
                .isEmpty();

        assertThat(result.metadata().pageCount())
                .isEqualTo(2);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(2);

            String firstPage = pageText(pdf, 1);
            String secondPage = pageText(pdf, 2);

            assertThat(firstPage)
                    .containsSubsequence(
                            "Công ty Fisca",
                            "Hồ sơ nội bộ"
                    )
                    .contains(
                            "Trang 1",
                            "Nội dung trang một"
                    );

            assertThat(secondPage)
                    .containsSubsequence(
                            "Công ty Fisca",
                            "Hồ sơ nội bộ"
                    )
                    .contains(
                            "Trang 2",
                            "Nội dung trang hai"
                    );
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

            header.createParagraph()
                    .createRun()
                    .setText("Công ty Fisca");

            CTSdtContentBlock headerContent =
                    header._getHdrFtr()
                            .addNewSdt()
                            .addNewSdtContent();

            new XWPFParagraph(
                    headerContent.addNewP(),
                    header
            ).createRun().setText("Hồ sơ nội bộ");

            XWPFFooter footer = policy.createFooter(
                    XWPFHeaderFooterPolicy.DEFAULT
            );

            CTSdtContentBlock footerContent =
                    footer._getHdrFtr()
                            .addNewSdt()
                            .addNewSdtContent();

            XWPFParagraph pageParagraph =
                    new XWPFParagraph(
                            footerContent.addNewP(),
                            footer
                    );

            pageParagraph.setAlignment(
                    ParagraphAlignment.CENTER
            );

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