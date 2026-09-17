package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.model.XWPFHeaderFooterPolicy;
import org.apache.poi.xwpf.usermodel.BreakType;
import org.apache.poi.xwpf.usermodel.Document;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.apache.poi.xwpf.usermodel.XWPFTableCell;
import org.apache.poi.xwpf.usermodel.XWPFTableRow;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSectPr;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTSimpleField;
import vn.fisca.pdfmaker.api.DocumentFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/**
 * CODE-02 Done gate: one synthetic DOCX combining paragraphs, a formatted
 * table, an inline image, header/footer with page numbers and several pages.
 */
class DocxUsableDocumentE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    private static final String HEADER = "Báo cáo tổng hợp quý III";
    private static final int FILLER_PARAGRAPHS = 45;

    @Test
    void rendersCompositeDocumentAcrossSeveralPages()
            throws Exception {
        byte[] source = createDocument();

        byte[] notoSans = Files.readAllBytes(
                CORPUS.resolve("fonts/NotoSans-Regular.ttf")
        );

        DocumentRenderer renderer =
                new DefaultDocumentRenderer(notoSans);

        RenderResult result = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(source, "bao-cao-tong-hop.docx")
                ).build()
        );

        byte[] second = renderer.render(
                RenderRequest.builder(
                        InputDocument.of(source, "bao-cao-tong-hop.docx")
                ).build()
        ).output();

        assertThat(result.output()).startsWith("%PDF-".getBytes());
        assertThat(result.metadata().inputFormat())
                .isEqualTo(DocumentFormat.DOCX);
        assertThat(result.warnings()).isEmpty();

        try (PDDocument pdf = Loader.loadPDF(result.output());
             PDDocument repeated = Loader.loadPDF(second)) {
            int pages = pdf.getNumberOfPages();

            assertThat(pages)
                    .isGreaterThanOrEqualTo(3)
                    .isEqualTo(result.metadata().pageCount())
                    .isEqualTo(repeated.getNumberOfPages());

            assertThat(pdf.getPage(0).getMediaBox().getWidth())
                    .isCloseTo(595.35f, within(0.01f));

            int images = 0;

            for (int page = 1; page <= pages; page++) {
                assertThat(pageText(pdf, page))
                        .as("page %d decoration", page)
                        .contains(HEADER, "Trang " + page);

                images += imageCount(pdf.getPage(page - 1));
            }

            assertThat(images).isEqualTo(1);

            String all = allText(pdf);

            assertThat(all).containsSubsequence(
                    "Tổng quan hoạt động kinh doanh",
                    "Hạng mục",
                    "Số tiền",
                    "Doanh thu dịch vụ",
                    "2.500.000 VND",
                    "Chi phí vận hành",
                    "1.250.000 VND",
                    "Tổng cộng: 3.750.000 VND",
                    "Biểu đồ minh họa phía trên.",
                    "Đoạn nội dung số 1:",
                    "Đoạn nội dung số " + FILLER_PARAGRAPHS + ":",
                    "Phụ lục"
            );

            assertThat(all).contains(
                    "ăn, ắt, ầm, ẫu, ợ, ự, ỹ"
            );

            assertThat(pageText(pdf, pages))
                    .contains("Phụ lục", "Nội dung phụ lục cuối báo cáo.")
                    .doesNotContain(
                            "Đoạn nội dung số " + FILLER_PARAGRAPHS + ":"
                    );
        }
    }

    private byte[] createDocument() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFParagraph title = document.createParagraph();
            title.setAlignment(ParagraphAlignment.CENTER);

            XWPFRun titleRun = title.createRun();
            titleRun.setBold(true);
            titleRun.setFontSize(16);
            titleRun.setText("Tổng quan hoạt động kinh doanh");

            document.createParagraph()
                    .createRun()
                    .setText(
                            "Kiểm tra dấu tiếng Việt: "
                                    + "ăn, ắt, ầm, ẫu, ợ, ự, ỹ."
                    );

            addTable(document);

            try (ByteArrayInputStream image =
                         new ByteArrayInputStream(createPng())) {
                document.createParagraph()
                        .createRun()
                        .addPicture(
                                image,
                                Document.PICTURE_TYPE_PNG,
                                "bieu-do.png",
                                Units.toEMU(160.0),
                                Units.toEMU(80.0)
                        );
            }

            document.createParagraph()
                    .createRun()
                    .setText("Biểu đồ minh họa phía trên.");

            for (int index = 1;
                 index <= FILLER_PARAGRAPHS;
                 index++) {
                document.createParagraph()
                        .createRun()
                        .setText(
                                "Đoạn nội dung số "
                                        + index
                                        + ": số liệu được tổng hợp từ "
                                        + "các chi nhánh và đối chiếu "
                                        + "với kế hoạch đã duyệt."
                        );
            }

            XWPFRun appendixRun =
                    document.createParagraph().createRun();

            appendixRun.addBreak(BreakType.PAGE);
            appendixRun.setText("Phụ lục");

            document.createParagraph()
                    .createRun()
                    .setText("Nội dung phụ lục cuối báo cáo.");

            addHeaderAndFooter(document);

            document.write(output);
            return output.toByteArray();
        }
    }

    private void addTable(XWPFDocument document) {
        XWPFTable table = document.createTable(4, 2);

        String[][] values = {
                {"Hạng mục", "Số tiền"},
                {"Doanh thu dịch vụ", "2.500.000 VND"},
                {"Chi phí vận hành", "1.250.000 VND"}
        };

        for (int row = 0; row < values.length; row++) {
            for (int column = 0; column < 2; column++) {
                XWPFTableCell cell =
                        table.getRow(row).getCell(column);

                cell.setText(values[row][column]);

                if (row == 0) {
                    cell.setColor("D9E2F3");
                }
            }
        }

        XWPFTableRow totalRow = table.getRow(3);
        XWPFTableCell total = totalRow.getCell(0);

        total.setText("Tổng cộng: 3.750.000 VND");

        (total.getCTTc().isSetTcPr()
                ? total.getCTTc().getTcPr()
                : total.getCTTc().addNewTcPr())
                .addNewGridSpan()
                .setVal(BigInteger.valueOf(2));

        totalRow.removeCell(1);
    }

    private void addHeaderAndFooter(XWPFDocument document) {
        CTSectPr section =
                document.getDocument().getBody().isSetSectPr()
                        ? document.getDocument().getBody().getSectPr()
                        : document.getDocument().getBody().addNewSectPr();

        XWPFHeaderFooterPolicy policy =
                new XWPFHeaderFooterPolicy(document, section);

        XWPFParagraph header =
                policy.createHeader(XWPFHeaderFooterPolicy.DEFAULT)
                        .createParagraph();

        header.setAlignment(ParagraphAlignment.CENTER);
        header.createRun().setText(HEADER);

        XWPFParagraph footer =
                policy.createFooter(XWPFHeaderFooterPolicy.DEFAULT)
                        .createParagraph();

        footer.setAlignment(ParagraphAlignment.RIGHT);
        footer.createRun().setText("Trang ");

        CTSimpleField pageField =
                footer.getCTP().addNewFldSimple();

        pageField.setInstr(" PAGE ");
        pageField.addNewR().addNewT().setStringValue("1");
    }

    private byte[] createPng() throws IOException {
        BufferedImage image = new BufferedImage(
                4,
                2,
                BufferedImage.TYPE_INT_RGB
        );

        for (int x = 0; x < 4; x++) {
            image.setRGB(x, 0, 0x1976D2);
            image.setRGB(x, 1, 0x388E3C);
        }

        try (ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            assertThat(ImageIO.write(image, "png", output)).isTrue();
            return output.toByteArray();
        }
    }

    private String allText(PDDocument pdf) throws IOException {
        return new PDFTextStripper()
                .getText(pdf)
                .replaceAll("\\s+", " ")
                .trim();
    }

    private String pageText(
            PDDocument pdf,
            int pageNumber
    ) throws IOException {
        PDFTextStripper stripper = new PDFTextStripper();

        stripper.setStartPage(pageNumber);
        stripper.setEndPage(pageNumber);

        return stripper.getText(pdf)
                .replaceAll("\\s+", " ")
                .trim();
    }

    private int imageCount(PDPage page) throws IOException {
        PDResources resources = page.getResources();
        int count = 0;

        for (COSName name : resources.getXObjectNames()) {
            if (resources.getXObject(name)
                    instanceof PDImageXObject) {
                count++;
            }
        }

        return count;
    }
}
