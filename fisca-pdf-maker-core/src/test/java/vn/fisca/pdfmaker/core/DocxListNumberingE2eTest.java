package vn.fisca.pdfmaker.core;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.XWPFAbstractNum;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFNumbering;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.junit.jupiter.api.Test;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTAbstractNum;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.CTLvl;
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STNumberFormat;
import vn.fisca.pdfmaker.api.DocumentRenderer;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.api.RenderResult;

import java.io.ByteArrayOutputStream;
import java.math.BigInteger;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class DocxListNumberingE2eTest {

    private static final Path CORPUS = Path.of(
            "..", "fixtures", "corpus"
    );

    @Test
    void rendersDecimalAndBulletListLabelsThroughPublicApi()
            throws Exception {
        byte[] source = createListDocument();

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
                                "lists.docx"
                        )
                ).build()
        );

        assertThat(result.output())
                .startsWith("%PDF-".getBytes());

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
                    "1. Mục đánh số thứ nhất",
                    "2. Mục đánh số thứ hai",
                    "• Mục gạch đầu dòng thứ nhất",
                    "• Mục gạch đầu dòng thứ hai",
                    "Đoạn văn bình thường"
            );
        }
    }

    private byte[] createListDocument()
            throws Exception {
        try (XWPFDocument document =
                     new XWPFDocument();
             ByteArrayOutputStream output =
                     new ByteArrayOutputStream()) {
            XWPFNumbering numbering =
                    document.createNumbering();

            BigInteger decimalNumberingId =
                    addNumbering(
                            numbering,
                            STNumberFormat.DECIMAL,
                            "%1."
                    );

            BigInteger bulletNumberingId =
                    addNumbering(
                            numbering,
                            STNumberFormat.BULLET,
                            "\u2022"
                    );

            addListParagraph(
                    document,
                    decimalNumberingId,
                    "Mục đánh số thứ nhất"
            );

            addListParagraph(
                    document,
                    decimalNumberingId,
                    "Mục đánh số thứ hai"
            );

            addListParagraph(
                    document,
                    bulletNumberingId,
                    "Mục gạch đầu dòng thứ nhất"
            );

            addListParagraph(
                    document,
                    bulletNumberingId,
                    "Mục gạch đầu dòng thứ hai"
            );

            document.createParagraph()
                    .createRun()
                    .setText("Đoạn văn bình thường");

            document.write(output);

            return output.toByteArray();
        }
    }

    private BigInteger addNumbering(
            XWPFNumbering numbering,
            STNumberFormat.Enum format,
            String levelText
    ) {
        BigInteger abstractNumberingId =
                BigInteger.valueOf(
                        numbering.getAbstractNums()
                                .size()
                );

        CTAbstractNum abstractNumbering =
                CTAbstractNum.Factory.newInstance();

        abstractNumbering.setAbstractNumId(
                abstractNumberingId
        );

        CTLvl level =
                abstractNumbering.addNewLvl();

        level.setIlvl(BigInteger.ZERO);
        level.addNewStart()
                .setVal(BigInteger.ONE);
        level.addNewNumFmt()
                .setVal(format);
        level.addNewLvlText()
                .setVal(levelText);

        BigInteger storedAbstractId =
                numbering.addAbstractNum(
                        new XWPFAbstractNum(
                                abstractNumbering
                        )
                );

        return numbering.addNum(
                storedAbstractId
        );
    }

    private void addListParagraph(
            XWPFDocument document,
            BigInteger numberingId,
            String text
    ) {
        XWPFParagraph paragraph =
                document.createParagraph();

        paragraph.setNumID(numberingId);
        paragraph.setNumILvl(BigInteger.ZERO);
        paragraph.createRun().setText(text);
    }
}