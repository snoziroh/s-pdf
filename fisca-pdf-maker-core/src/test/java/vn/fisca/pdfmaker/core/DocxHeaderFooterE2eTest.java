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
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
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

class DocxHeaderFooterE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersSectionHeadersFootersAndCurrentPageNumber()
            throws Exception {
        byte[] source = createTwoSectionDocument();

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
                                source,
                                "section-header-footer.docx"
                        )
                ).build()
        );

        assertThat(result.metadata().pageCount())
                .isEqualTo(3);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages())
                    .isEqualTo(3);

            String firstPage = pageText(pdf, 1);
            String secondPage = pageText(pdf, 2);
            String thirdPage = pageText(pdf, 3);

            assertThat(firstPage)
                    .contains(
                            "Đầu trang phần một",
                            "Trang 1",
                            "Nội dung trang một"
                    )
                    .doesNotContain(
                            "Đầu trang phần hai"
                    );

            assertThat(secondPage)
                    .contains(
                            "Đầu trang phần một",
                            "Trang 2",
                            "Nội dung trang hai"
                    )
                    .doesNotContain(
                            "Đầu trang phần hai"
                    );

            assertThat(thirdPage)
                    .contains(
                            "Đầu trang phần hai",
                            "Trang 3",
                            "Nội dung phần hai"
                    )
                    .doesNotContain(
                            "Đầu trang phần một"
                    );
        }
    }

    private byte[] createTwoSectionDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFParagraph sectionOneParagraph =
                    document.createParagraph();

            XWPFRun sectionOneRun =
                    sectionOneParagraph.createRun();

            sectionOneRun.setText(
                    "Nội dung trang một"
            );

            sectionOneRun.addBreak(BreakType.PAGE);

            sectionOneRun.setText(
                    "Nội dung trang hai"
            );

            XWPFParagraph sectionTwoParagraph =
                    document.createParagraph();

            sectionTwoParagraph.createRun()
                    .setText("Nội dung phần hai");

            CTPPr sectionOneProperties =
                    sectionOneParagraph
                            .getCTP()
                            .isSetPPr()
                            ? sectionOneParagraph
                            .getCTP()
                            .getPPr()
                            : sectionOneParagraph
                            .getCTP()
                            .addNewPPr();

            CTSectPr sectionOne =
                    sectionOneProperties
                            .addNewSectPr();

            CTSectPr sectionTwo =
                    document.getDocument()
                            .getBody()
                            .isSetSectPr()
                            ? document.getDocument()
                            .getBody()
                            .getSectPr()
                            : document.getDocument()
                            .getBody()
                            .addNewSectPr();

            addHeaderAndFooter(
                    document,
                    sectionOne,
                    "Đầu trang phần một"
            );

            addHeaderAndFooter(
                    document,
                    sectionTwo,
                    "Đầu trang phần hai"
            );

            document.write(output);

            return output.toByteArray();
        }
    }

    private void addHeaderAndFooter(
            XWPFDocument document,
            CTSectPr section,
            String headerText
    ) {
        XWPFHeaderFooterPolicy policy =
                new XWPFHeaderFooterPolicy(
                        document,
                        section
                );

        XWPFHeader header = policy.createHeader(
                XWPFHeaderFooterPolicy.DEFAULT
        );

        XWPFParagraph headerParagraph =
                header.createParagraph();

        headerParagraph.setAlignment(
                ParagraphAlignment.CENTER
        );

        headerParagraph.createRun()
                .setText(headerText);

        XWPFFooter footer = policy.createFooter(
                XWPFHeaderFooterPolicy.DEFAULT
        );

        XWPFParagraph footerParagraph =
                footer.createParagraph();

        footerParagraph.setAlignment(
                ParagraphAlignment.CENTER
        );

        footerParagraph.createRun()
                .setText("Trang ");

        CTSimpleField pageField =
                footerParagraph
                        .getCTP()
                        .addNewFldSimple();

        pageField.setInstr(" PAGE ");

        pageField.addNewR()
                .addNewT()
                .setStringValue("1");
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