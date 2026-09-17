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
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTPageNumber;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STHdrFtr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;
import vn.fisca.pdfmaker.api.RenderWarning;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class DocxPageNumberStartE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void sectionRestartsPageNumbering()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Mục lục trang một", "Mục lục trang hai"},
                                {"Chương một", "Chương một tiếp"}
                        },
                        (document, sections) -> {
                            addFooter(
                                    policy(document, sections.get(0)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Mục lục - trang "
                            );

                            addFooter(
                                    policy(document, sections.get(1)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Nội dung - trang "
                            );

                            setPageNumberStart(sections.get(1), 1);
                        }
                ),
                "restart-page-number.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(4);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pdf.getNumberOfPages()).isEqualTo(4);

            assertThat(pageText(pdf, 1))
                    .contains(
                            "Mục lục - trang 1",
                            "Mục lục trang một"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Mục lục - trang 2",
                            "Mục lục trang hai"
                    );

            assertThat(pageText(pdf, 3))
                    .contains(
                            "Nội dung - trang 1",
                            "Chương một"
                    )
                    .doesNotContain("trang 3");

            assertThat(pageText(pdf, 4))
                    .contains(
                            "Nội dung - trang 2",
                            "Chương một tiếp"
                    )
                    .doesNotContain("trang 4");
        }
    }

    @Test
    void sectionWithoutStartContinuesFromPreviousSection()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Phần mở đầu"},
                                {"Phần sau một", "Phần sau hai"}
                        },
                        (document, sections) -> {
                            addFooter(
                                    policy(document, sections.get(0)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Mở đầu - trang "
                            );

                            addFooter(
                                    policy(document, sections.get(1)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Phần sau - trang "
                            );

                            setPageNumberStart(sections.get(0), 5);
                        }
                ),
                "continue-page-number.docx"
        );

        assertThat(result.warnings()).isEmpty();
        assertThat(result.metadata().pageCount()).isEqualTo(3);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains("Mở đầu - trang 5");

            assertThat(pageText(pdf, 2))
                    .contains("Phần sau - trang 6");

            assertThat(pageText(pdf, 3))
                    .contains("Phần sau - trang 7");
        }
    }

    @Test
    void evenAndOddHeadersFollowDisplayedPageNumber()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Trang nội dung đầu", "Trang nội dung sau"}
                        },
                        (document, sections) -> {
                            XWPFHeaderFooterPolicy policy =
                                    policy(document, sections.get(0));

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

                            setPageNumberStart(sections.get(0), 2);

                            document.setEvenAndOddHeadings(true);
                        }
                ),
                "even-odd-page-number-start.docx"
        );

        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains(
                            "Đầu trang chẵn",
                            "Trang nội dung đầu"
                    )
                    .doesNotContain("Đầu trang lẻ");

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Đầu trang lẻ",
                            "Trang nội dung sau"
                    )
                    .doesNotContain("Đầu trang chẵn");
        }
    }

    @Test
    void nonDecimalPageNumberFormatProducesWarning()
            throws Exception {
        RenderResult result = render(
                createDocument(
                        new String[][]{
                                {"Lời nói đầu"},
                                {"Nội dung chính"}
                        },
                        (document, sections) -> {
                            addFooter(
                                    policy(document, sections.get(0)),
                                    XWPFHeaderFooterPolicy.DEFAULT,
                                    "Trang "
                            );

                            sections.get(0)
                                    .addNewPgNumType()
                                    .setFmt(STNumberFormat.LOWER_ROMAN);
                        }
                ),
                "roman-page-number.docx"
        );

        assertThat(result.warnings())
                .extracting(RenderWarning::code)
                .containsExactly(
                        DocxUnsupportedFeatureDetector
                                .PAGE_NUMBER_FORMAT_WARNING_CODE
                );

        assertThat(result.warnings().get(0).message())
                .contains(
                        "DOCX section 1",
                        "lowerRoman"
                );

        assertThat(result.metadata().pageCount()).isEqualTo(2);

        try (PDDocument pdf =
                     Loader.loadPDF(result.output())) {
            assertThat(pageText(pdf, 1))
                    .contains(
                            "Trang 1",
                            "Lời nói đầu"
                    );

            assertThat(pageText(pdf, 2))
                    .contains(
                            "Trang 2",
                            "Nội dung chính"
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

    private void setPageNumberStart(
            CTSectPr section,
            int start
    ) {
        CTPageNumber pageNumbering =
                section.isSetPgNumType()
                        ? section.getPgNumType()
                        : section.addNewPgNumType();

        pageNumbering.setStart(BigInteger.valueOf(start));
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

    /**
     * Adds a footer containing the text followed by a PAGE field.
     */
    private void addFooter(
            XWPFHeaderFooterPolicy policy,
            STHdrFtr.Enum type,
            String text
    ) {
        XWPFFooter footer =
                policy.createFooter(type);

        XWPFParagraph paragraph =
                footer.createParagraph();

        paragraph.createRun().setText(text);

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
