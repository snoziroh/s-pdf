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
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocxHeaderFooterInheritanceE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void sectionWithoutReferencesInheritsHeaderAndFooter()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Nội dung phần một"},
                                {"Nội dung phần hai"},
                                {"Nội dung phần ba"}
                        },
                        (document, sections) -> {
                            XWPFHeaderFooterPolicy first =
                                    policy(document, sections.get(0));

                            addHeader(
                                    first,
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Đầu trang chung"
                            );

                            addFooter(
                                    first,
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Chân trang chung - trang ",
                                    true
                            );

                            /*
                             * Section three replaces only the header, so its
                             * footer is still inherited from section one.
                             */
                            addHeader(
                                    policy(document, sections.get(2)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Đầu trang phần ba"
                            );
                        }
                ),
                "inherit-default.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(3);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(3);

            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu trang chung",
                            "Chân trang chung - trang 1",
                            "Nội dung phần một"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang chung",
                            "Chân trang chung - trang 2",
                            "Nội dung phần hai"
                    );

            assertThat(pageText(pdf, 3))
                    .contains(
                            "Đầu trang phần ba",
                            "Chân trang chung - trang 3",
                            "Nội dung phần ba"
                    )
                    .doesNotContain(
                            "Đầu trang chung"
                    );
        }
    }

    @Test
    void firstPageHeaderIsInheritedIndependentlyOfDefault()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Bìa phần một"},
                                {"Bìa phần hai", "Tiếp phần hai"}
                        },
                        (document, sections) -> {
                            XWPFHeaderFooterPolicy first =
                                    policy(document, sections.get(0));

                            addHeader(
                                    first,
                                    XWPFHeaderFooterPolicy.FIRST,
                                    "Đầu trang bìa chung"
                            );

                            addHeader(
                                    first,
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Đầu phần một"
                            );

                            /*
                             * Section two defines only a default header; its
                             * first page must reuse section one's first header.
                             */
                            addHeader(
                                    policy(document, sections.get(1)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Đầu phần hai"
                            );

                            setTitlePage(sections.get(0));
                            setTitlePage(sections.get(1));
                        }
                ),
                "inherit-first-page.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(3);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu trang bìa chung",
                            "Bìa phần một"
                    )
                    .doesNotContain(
                            "Đầu phần một",
                            "Đầu phần hai"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang bìa chung",
                            "Bìa phần hai"
                    )
                    .doesNotContain(
                            "Đầu phần một",
                            "Đầu phần hai"
                    );

            assertThat(pageText(pdf, 3))
                    .contains(
                            "Đầu phần hai",
                            "Tiếp phần hai"
                    )
                    .doesNotContain(
                            "Đầu trang bìa chung",
                            "Đầu phần một"
                    );
        }
    }

    @Test
    void laterSectionHeadersAreNotAppliedToEarlierSections()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Nội dung không đầu trang"},
                                {"Nội dung có đầu trang"}
                        },
                        (document, sections) -> addHeader(
                                policy(document, sections.get(1)),
                                XWPFHeaderFooterPolicy.DEFAULT,
                                "Đầu trang phần sau"
                        )
                ),
                "no-backward-inheritance.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(2);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains("Nội dung không đầu trang")
                    .doesNotContain("Đầu trang phần sau");

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang phần sau",
                            "Nội dung có đầu trang"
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

    /**
     * Creates one section per entry. Each section holds a single paragraph
     * whose pages are separated by page breaks. All sections except the last
     * end with a paragraph-level w:sectPr; the last uses the body w:sectPr.
     */
    private byte[] createDocument(
            String[][] sectionPages,
            SectionCustomizer customizer
    ) throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            List<CTSectPr> sections =
                    new ArrayList<>();

            for (int index = 0;
                 index < sectionPages.length;
                 index++) {
                XWPFParagraph paragraph =
                        document.createParagraph();

                XWPFRun run = paragraph.createRun();

                String[] pages = sectionPages[index];

                for (int page = 0;
                     page < pages.length;
                     page++) {
                    if (page > 0) {
                        run.addBreak(BreakType.PAGE);
                    }

                    run.setText(pages[page]);
                }

                if (index + 1 < sectionPages.length) {
                    CTPPr properties =
                            paragraph.getCTP().isSetPPr()
                                    ? paragraph.getCTP().getPPr()
                                    : paragraph.getCTP().addNewPPr();

                    sections.add(properties.addNewSectPr());
                }
            }

            sections.add(
                    document.getDocument()
                            .getBody()
                            .isSetSectPr()
                            ? document.getDocument()
                            .getBody()
                            .getSectPr()
                            : document.getDocument()
                            .getBody()
                            .addNewSectPr()
            );

            customizer.customize(document, sections);

            document.write(output);

            return output.toByteArray();
        }
    }

    private XWPFHeaderFooterPolicy policy(
            XWPFDocument document,
            CTSectPr section
    ) {
        return new XWPFHeaderFooterPolicy(
                document,
                section
        );
    }

    private void setTitlePage(CTSectPr section) {
        if (!section.isSetTitlePg()) {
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

    @FunctionalInterface
    private interface SectionCustomizer {
        void customize(
                XWPFDocument document,
                List<CTSectPr> sections
        ) throws Exception;
    }
}
