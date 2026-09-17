package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFFooter;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHdrFtr;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxFirstAndEvenPageHeaderFooterE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    private static final String[] PAGE_WORDS = {
            "một", "hai", "ba", "bốn"
    };

    @Test
    void usesFirstEvenAndDefaultHeadersWhenEnabled()
            throws Exception {
        RenderResult result = render(
                createSingleSectionDocument(
                        4,
                        true,
                        true
                ),
                "first-even-enabled.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(4);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(4);

            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu trang bìa",
                            "Chân trang bìa",
                            "Nội dung trang một"
                    )
                    .doesNotContain(
                            "Đầu trang lẻ",
                            "Đầu trang chẵn"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang chẵn",
                            "Chẵn - trang 2",
                            "Nội dung trang hai"
                    )
                    .doesNotContain(
                            "Đầu trang bìa",
                            "Đầu trang lẻ"
                    );

            assertThat(pageText(pdf, 3))
                    .contains(
                            "Đầu trang lẻ",
                            "Lẻ - trang 3",
                            "Nội dung trang ba"
                    )
                    .doesNotContain(
                            "Đầu trang bìa",
                            "Đầu trang chẵn"
                    );

            assertThat(pageText(pdf, 4))
                    .contains(
                            "Đầu trang chẵn",
                            "Chẵn - trang 4",
                            "Nội dung trang bốn"
                    )
                    .doesNotContain(
                            "Đầu trang bìa",
                            "Đầu trang lẻ"
                    );
        }
    }

    @Test
    void ignoresFirstAndEvenHeadersWhenFlagsAreOff()
            throws Exception {
        RenderResult result = render(
                createSingleSectionDocument(
                        2,
                        false,
                        false
                ),
                "first-even-disabled.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(2);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu trang lẻ",
                            "Lẻ - trang 1"
                    )
                    .doesNotContain(
                            "Đầu trang bìa",
                            "Chân trang bìa"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang lẻ",
                            "Lẻ - trang 2"
                    )
                    .doesNotContain(
                            "Đầu trang chẵn",
                            "Chẵn - trang"
                    );
        }
    }

    @Test
    void titlePageAppliesToFirstPageOfEachSection()
            throws Exception {
        RenderResult result = render(
                createTwoSectionDocument(),
                "title-page-second-section.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(3);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu phần một",
                            "Nội dung phần một"
                    )
                    .doesNotContain(
                            "Mở đầu phần hai",
                            "Đầu phần hai"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Mở đầu phần hai",
                            "Trang đầu phần hai"
                    )
                    .doesNotContain(
                            "Đầu phần một",
                            "Đầu phần hai"
                    );

            assertThat(pageText(pdf, 3))
                    .contains(
                            "Đầu phần hai",
                            "Trang sau phần hai"
                    )
                    .doesNotContain(
                            "Mở đầu phần hai",
                            "Đầu phần một"
                    );
        }
    }

    private RenderResult render(
            byte[] source,
            String fileName
    ) throws Exception {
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
                                fileName
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

        return result;
    }

    private byte[] createSingleSectionDocument(
            int pageCount,
            boolean titlePage,
            boolean evenAndOddHeaders
    ) throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFRun run =
                    document.createParagraph()
                            .createRun();

            for (int page = 0;
                 page < pageCount;
                 page++) {
                if (page > 0) {
                    run.addBreak(BreakType.PAGE);
                }

                run.setText(
                        "Nội dung trang "
                                + PAGE_WORDS[page]
                );
            }

            CTSectPr section = bodySection(document);

            XWPFHeaderFooterPolicy policy =
                    new XWPFHeaderFooterPolicy(
                            document,
                            section
                    );

            addHeader(
                    policy,
                    XWPFHeaderFooterPolicy.FIRST,
                    "Đầu trang bìa"
            );

            addHeader(
                    policy,
                    XWPFHeaderFooterPolicy.EVEN,
                    "Đầu trang chẵn"
            );

            addHeader(
                    policy,
                    XWPFHeaderFooterPolicy.DEFAULT,
                    "Đầu trang lẻ"
            );

            addFooter(
                    policy,
                    XWPFHeaderFooterPolicy.FIRST,
                    "Chân trang bìa",
                    false
            );

            addFooter(
                    policy,
                    XWPFHeaderFooterPolicy.EVEN,
                    "Chẵn - trang ",
                    true
            );

            addFooter(
                    policy,
                    XWPFHeaderFooterPolicy.DEFAULT,
                    "Lẻ - trang ",
                    true
            );

            setTitlePage(section, titlePage);

            document.setEvenAndOddHeadings(
                    evenAndOddHeaders
            );

            document.write(output);

            return output.toByteArray();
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

            sectionOneParagraph.createRun()
                    .setText("Nội dung phần một");

            XWPFRun sectionTwoRun =
                    document.createParagraph()
                            .createRun();

            sectionTwoRun.setText("Trang đầu phần hai");
            sectionTwoRun.addBreak(BreakType.PAGE);
            sectionTwoRun.setText("Trang sau phần hai");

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
                    bodySection(document);

            XWPFHeaderFooterPolicy sectionOnePolicy =
                    new XWPFHeaderFooterPolicy(
                            document,
                            sectionOne
                    );

            addHeader(
                    sectionOnePolicy,
                    XWPFHeaderFooterPolicy.DEFAULT,
                    "Đầu phần một"
            );

            XWPFHeaderFooterPolicy sectionTwoPolicy =
                    new XWPFHeaderFooterPolicy(
                            document,
                            sectionTwo
                    );

            addHeader(
                    sectionTwoPolicy,
                    XWPFHeaderFooterPolicy.FIRST,
                    "Mở đầu phần hai"
            );

            addHeader(
                    sectionTwoPolicy,
                    XWPFHeaderFooterPolicy.DEFAULT,
                    "Đầu phần hai"
            );

            setTitlePage(sectionOne, false);
            setTitlePage(sectionTwo, true);

            document.write(output);

            return output.toByteArray();
        }
    }

    private CTSectPr bodySection(
            XWPFDocument document
    ) {
        return document.getDocument()
                .getBody()
                .isSetSectPr()
                ? document.getDocument()
                .getBody()
                .getSectPr()
                : document.getDocument()
                .getBody()
                .addNewSectPr();
    }

    private void setTitlePage(
            CTSectPr section,
            boolean enabled
    ) {
        if (section.isSetTitlePg()) {
            section.unsetTitlePg();
        }

        if (enabled) {
            /*
             * An on/off element without w:val means "on".
             */
            section.addNewTitlePg();
        }
    }

    private void addHeader(
            XWPFHeaderFooterPolicy policy,
            STHdrFtr.Enum type,
            String text
    ) {
        policy.createHeader(type)
                .createParagraph()
                .createRun()
                .setText(text);
    }

    private void addFooter(
            XWPFHeaderFooterPolicy policy,
            STHdrFtr.Enum type,
            String text,
            boolean withPageNumber
    ) {
        XWPFFooter footer =
                policy.createFooter(type);

        XWPFParagraph paragraph =
                footer.createParagraph();

        paragraph.createRun().setText(text);

        if (!withPageNumber) {
            return;
        }

        CTSimpleField pageField =
                paragraph.getCTP()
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