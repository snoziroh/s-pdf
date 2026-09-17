package vn.fisca.pdfmaker.core.tools;

import org.apache.poi.common.usermodel.PictureType;
import org.apache.poi.util.Units;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFPictureData;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.junit.jupiter.api.Test;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigInteger;

import static org.assertj.core.api.Assertions.assertThat;

class OoxmlAnonymizerTest {

    @Test
    void scramblesContentButKeepsPlaceholdersBookmarksAndImageSizes() throws Exception {
        byte[] source = sample();
        byte[] anonymized = OoxmlAnonymizer.anonymize(source);

        try (XWPFDocument document = new XWPFDocument(new ByteArrayInputStream(anonymized))) {
            String text = document.getParagraphs().stream().map(XWPFParagraph::getText)
                    .reduce("", (left, right) -> left + "\n" + right);

            assertThat(text).contains("{{customer_name}}", "{{contract.no}}")
                    .doesNotContain("Nguyễn", "Công ty", "0912345678", "Bình Tân");
            // Same length and same spaces/punctuation, so lines stay comparable.
            assertThat(document.getParagraphs().get(0).getText())
                    .hasSize("Ông Nguyễn Văn An, SĐT 0912345678: {{customer_name}}".length())
                    .matches("\\S{3} \\S{6} \\S{3} \\S{2}, \\S{3} \\d{10}: \\{\\{customer_name}}");
            assertThat(document.getParagraphs().get(1).getCTP().getBookmarkStartArray(0).getName())
                    .isEqualTo("_RefParty");
            assertThat(document.getProperties().getCoreProperties().getCreator()).isNotEqualTo("Trần Thị Bình");

            XWPFPictureData picture = document.getAllPictures().get(0);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(picture.getData()));
            assertThat(image.getWidth()).isEqualTo(40);
            assertThat(image.getHeight()).isEqualTo(20);
            assertThat(new Color(image.getRGB(5, 5))).isEqualTo(new Color(0xD9, 0xD9, 0xD9));
        }

        assertThat(OoxmlAnonymizer.anonymize(source)).isEqualTo(anonymized);
    }

    @Test
    void scramblesWorkbookNumbersAndStringsButKeepsFormulasAndPlaceholders() throws Exception {
        byte[] source;

        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            var row = workbook.createSheet("Báo giá").createRow(0);
            row.createCell(0).setCellValue("Kính gửi: {{ten_khach_hang}}");
            row.createCell(1).setCellValue(1_234_567.5);
            row.createCell(2).setCellFormula("B1*2");
            row.createCell(3).setCellValue(true);
            workbook.getCreationHelper().createFormulaEvaluator().evaluateAll();
            workbook.write(bytes);
            source = bytes.toByteArray();
        }

        try (var workbook = new org.apache.poi.xssf.usermodel.XSSFWorkbook(
                new ByteArrayInputStream(OoxmlAnonymizer.anonymize(source)))) {
            var row = workbook.getSheetAt(0).getRow(0);

            assertThat(row.getCell(0).getStringCellValue()).endsWith(": {{ten_khach_hang}}")
                    .doesNotStartWith("Kính gửi");
            assertThat(row.getCell(1).getNumericCellValue()).isNotEqualTo(1_234_567.5)
                    .isBetween(1_000_000.0, 9_999_999.9);
            assertThat(row.getCell(2).getCellFormula()).isEqualTo("B1*2");
            assertThat(row.getCell(2).getNumericCellValue()).isNotEqualTo(2_469_135.0);
            assertThat(row.getCell(3).getBooleanCellValue()).isTrue();
        }
    }

    @Test
    void keepsWhitespaceAndPunctuation() {
        OoxmlAnonymizer anonymizer = new OoxmlAnonymizer(7);

        assertThat(anonymizer.scramble(' ')).isEqualTo(' ');
        assertThat(anonymizer.scramble(',')).isEqualTo(',');
        assertThat(anonymizer.scramble('Đ')).matches(Character::isUpperCase).isGreaterThan((char) 127);
        assertThat(anonymizer.scramble('a')).isBetween('a', 'z');
        assertThat(anonymizer.scramble('7')).isBetween('0', '9');
    }

    private static byte[] sample() throws Exception {
        try (XWPFDocument document = new XWPFDocument();
             ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            document.getProperties().getCoreProperties().setCreator("Trần Thị Bình");

            XWPFParagraph first = document.createParagraph();
            first.createRun().setText("Ông Nguyễn Văn An, SĐT 0912345678: {{cust");
            first.createRun().setText("omer_na");
            first.createRun().setText("me}}");

            XWPFParagraph second = document.createParagraph();
            second.getCTP().addNewBookmarkStart().setName("_RefParty");
            second.getCTP().getBookmarkStartArray(0).setId(BigInteger.ONE);
            XWPFRun run = second.createRun();
            run.setText("Công ty ở Bình Tân, số {{contract.no}} & <điều khoản>");
            second.getCTP().addNewBookmarkEnd().setId(BigInteger.ONE);

            BufferedImage logo = new BufferedImage(40, 20, BufferedImage.TYPE_INT_RGB);
            logo.setRGB(5, 5, 0xFF0000);
            ByteArrayOutputStream png = new ByteArrayOutputStream();
            ImageIO.write(logo, "png", png);
            document.createParagraph().createRun().addPicture(new ByteArrayInputStream(png.toByteArray()),
                    PictureType.PNG, "logo.png", Units.toEMU(40), Units.toEMU(20));

            document.write(bytes);
            return bytes.toByteArray();
        }
    }
}
