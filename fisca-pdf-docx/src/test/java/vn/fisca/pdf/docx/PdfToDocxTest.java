package vn.fisca.pdf.docx;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xwpf.usermodel.BodyElementType;
import org.apache.poi.xwpf.usermodel.IBodyElement;
import org.apache.poi.xwpf.usermodel.ParagraphAlignment;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.apache.poi.xwpf.usermodel.XWPFParagraph;
import org.apache.poi.xwpf.usermodel.XWPFRun;
import org.apache.poi.xwpf.usermodel.XWPFTable;
import org.junit.jupiter.api.Test;
import vn.fisca.pdf.backend.PdfBackendType;
import vn.fisca.pdfmaker.api.InputDocument;
import vn.fisca.pdfmaker.api.RenderRequest;
import vn.fisca.pdfmaker.core.FiscaPdfMaker;

import javax.xml.parsers.DocumentBuilderFactory;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;

class PdfToDocxTest {

    private static final Path CORPUS = Path.of("..", "fixtures", "corpus");
    private static final Path FONTS = CORPUS.resolve("fonts");

    static final String BODY = "Chu ky so la thong tin di kem du lieu nham xac dinh nguoi ky va bao dam tinh "
            + "toan ven cua tai lieu. Khi tai lieu bi thay doi sau khi ky, viec xac thuc se phat hien ngay. "
            + "Dich vu nay cho phep kiem tra chu ky tren tep PDF hoan toan mien phi va khong luu tru tep cua "
            + "nguoi dung tren may chu sau khi xu ly xong.";

    // -- building test PDFs -------------------------------------------------------------------------------------

    /** Lays out {@code text} justified in [x, x + width]; returns the baseline below the last line. */
    static float justified(PDPageContentStream content, PDFont font, float size, String text, float x, float y,
                           float width, float leading, float firstIndent) throws IOException {
        String[] words = text.split(" ");
        List<List<String>> lines = new ArrayList<>();
        List<String> line = new ArrayList<>();
        float lineWidth = 0;
        float space = font.getStringWidth(" ") / 1000 * size;
        for (String word : words) {
            float w = font.getStringWidth(word) / 1000 * size;
            float available = width - (lines.isEmpty() ? firstIndent : 0);
            if (!line.isEmpty() && lineWidth + space + w > available) {
                lines.add(line);
                line = new ArrayList<>();
                lineWidth = 0;
            }
            lineWidth += (line.isEmpty() ? 0 : space) + w;
            line.add(word);
        }
        lines.add(line);
        for (int i = 0; i < lines.size(); i++) {
            List<String> words1 = lines.get(i);
            float start = x + (i == 0 ? firstIndent : 0);
            float available = width - (i == 0 ? firstIndent : 0);
            float natural = 0;
            for (String w : words1) {
                natural += font.getStringWidth(w) / 1000 * size;
            }
            boolean last = i == lines.size() - 1;
            float gap = last || words1.size() < 2 ? space : (available - natural) / (words1.size() - 1);
            float cursor = start;
            content.beginText();
            content.setFont(font, size);
            for (String w : words1) {
                content.setTextMatrix(new org.apache.pdfbox.util.Matrix(1, 0, 0, 1, cursor, y));
                content.showText(w);
                cursor += font.getStringWidth(w) / 1000 * size + gap;
            }
            content.endText();
            y -= leading;
        }
        return y;
    }

    static void text(PDPageContentStream content, PDFont font, float size, float x, float y, String text)
            throws IOException {
        content.beginText();
        content.setFont(font, size);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    static BufferedImage picture() {
        BufferedImage image = new BufferedImage(300, 200, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < 200; y++) {
            for (int x = 0; x < 300; x++) {
                image.setRGB(x, y, new Color(x * 255 / 300, y * 255 / 200, 128).getRGB());
            }
        }
        return image;
    }

    /** One A4 page: centered bold title, two justified paragraphs, a table, a picture and Vietnamese text. */
    static byte[] reportPdf() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDFont regular = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            PDFont bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDFont italic = new PDType1Font(Standard14Fonts.FontName.TIMES_ITALIC);
            PDFont vietnamese = PDType0Font.load(document, FONTS.resolve("NotoSans-Regular.ttf").toFile());
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                String title = "BAO CAO KIEM TRA CHU KY";
                float titleWidth = bold.getStringWidth(title) / 1000 * 20;
                text(content, bold, 20, (595.28f - titleWidth) / 2, 770, title);
                float y = justified(content, regular, 11, BODY, 72, 730, 451, 14, 0);
                y = justified(content, regular, 11, "Doan thu hai bat dau bang mot khoang thut dong dau tien. " + BODY,
                        72, y - 8, 451, 14, 24);
                // A table: header plus two rows, three columns.
                String[][] cells = {
                        {"Nguoi ky", "Ngay ky", "Trang thai"},
                        {"Nguyen Van A", "12/12/2026", "Hop le"},
                        {"Tran Thi B", "13/12/2026", "Khong hop le"}};
                float rowY = y - 20;
                for (String[] row : cells) {
                    text(content, row == cells[0] ? bold : regular, 11, 72, rowY, row[0]);
                    text(content, row == cells[0] ? bold : regular, 11, 250, rowY, row[1]);
                    text(content, row == cells[0] ? bold : regular, 11, 400, rowY, row[2]);
                    rowY -= 18;
                }
                text(content, italic, 11, 72, rowY - 10, "Ghi chu: bang tren chi la vi du.");
                content.drawImage(LosslessFactory.createFromImage(document, picture()), 72, rowY - 180, 150, 100);
                content.setNonStrokingColor(new Color(0x1F, 0x4E, 0x79));
                text(content, vietnamese, 12, 72, rowY - 210, "Cộng hòa xã hội chủ nghĩa Việt Nam");
            }
            return save(document);
        }
    }

    // -- reading the DOCX ---------------------------------------------------------------------------------------

    static XWPFDocument open(byte[] docx) throws IOException {
        return new XWPFDocument(new ByteArrayInputStream(docx));
    }

    static String norm(String text) {
        return Normalizer.normalize(text, Normalizer.Form.NFC).replaceAll("\\s+", " ").trim();
    }

    static List<XWPFParagraph> nonEmpty(XWPFDocument document) {
        return document.getParagraphs().stream().filter(p -> !p.getText().isBlank()).toList();
    }

    /** Every XML part must parse; returns part names. */
    static List<String> parts(byte[] docx) throws Exception {
        List<String> names = new ArrayList<>();
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx))) {
            ZipEntry entry;
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            while ((entry = zip.getNextEntry()) != null) {
                names.add(entry.getName());
                byte[] data = zip.readAllBytes();
                if (entry.getName().endsWith(".xml") || entry.getName().endsWith(".rels")) {
                    factory.newDocumentBuilder().parse(new ByteArrayInputStream(data));
                }
            }
        }
        return names;
    }

    // -- tests --------------------------------------------------------------------------------------------------

    @Test
    void rebuildsParagraphsHeadingTableAndPicture() throws Exception {
        DocxConversion result = PdfToDocx.convert(reportPdf());
        assertThat(result.pages()).isEqualTo(1);
        assertThat(result.tables()).isEqualTo(1);
        assertThat(result.images()).isEqualTo(1);
        assertThat(result.scannedPages()).isZero();
        assertThat(parts(result.docx())).contains("word/document.xml", "word/styles.xml", "word/media/image1.jpeg",
                "[Content_Types].xml");

        try (XWPFDocument document = open(result.docx())) {
            List<XWPFParagraph> paragraphs = nonEmpty(document);
            XWPFParagraph title = paragraphs.get(0);
            assertThat(title.getText()).isEqualTo("BAO CAO KIEM TRA CHU KY");
            assertThat(title.getAlignment()).isEqualTo(ParagraphAlignment.CENTER);
            assertThat(title.getStyle()).isEqualTo("Heading1");
            XWPFRun titleRun = title.getRuns().get(0);
            assertThat(titleRun.isBold()).isTrue();
            assertThat(titleRun.getFontFamily()).isEqualTo("Arial");
            assertThat(titleRun.getFontSizeAsDouble()).isEqualTo(20.0);

            XWPFParagraph first = paragraphs.get(1);
            assertThat(norm(first.getText())).isEqualTo(BODY);
            assertThat(first.getAlignment()).isEqualTo(ParagraphAlignment.BOTH);
            assertThat(first.getRuns().get(0).getFontFamily()).isEqualTo("Times New Roman");
            XWPFParagraph second = paragraphs.get(2);
            assertThat(norm(second.getText())).startsWith("Doan thu hai").endsWith("xu ly xong.");
            assertThat(second.getFirstLineIndent()).isEqualTo(480); // 24 pt

            XWPFTable table = document.getTables().get(0);
            assertThat(table.getNumberOfRows()).isEqualTo(3);
            assertThat(table.getRow(0).getTableCells()).hasSize(3);
            assertThat(table.getRow(2).getCell(2).getText()).isEqualTo("Khong hop le");
            assertThat(table.getRow(1).getCell(0).getText()).isEqualTo("Nguyen Van A");
            assertThat(table.getRow(0).getCell(1).getParagraphs().get(0).getRuns().get(0).isBold()).isTrue();

            String all = document.getParagraphs().stream().map(XWPFParagraph::getText)
                    .reduce("", (a, b) -> a + "\n" + b);
            assertThat(all).contains("Ghi chu: bang tren chi la vi du.");
            XWPFParagraph note = paragraphs.stream().filter(p -> p.getText().startsWith("Ghi chu")).findFirst().orElseThrow();
            assertThat(note.getRuns().get(0).isItalic()).isTrue();
            XWPFParagraph vn = paragraphs.stream().filter(p -> p.getText().startsWith("Cộng")).findFirst().orElseThrow();
            assertThat(vn.getText()).isEqualTo("Cộng hòa xã hội chủ nghĩa Việt Nam");
            assertThat(vn.getRuns().get(0).getColor()).isEqualTo("1F4E79");
            assertThat(document.getAllPictures()).hasSize(1);

            // Order: table, note, picture, Vietnamese line.
            List<BodyElementType> order = new ArrayList<>();
            for (IBodyElement element : document.getBodyElements()) {
                if (element instanceof XWPFParagraph p && p.getText().isBlank() && p.getRuns().stream()
                        .allMatch(r -> r.getEmbeddedPictures().isEmpty())) {
                    continue;
                }
                order.add(element.getElementType());
            }
            assertThat(order).containsSubsequence(BodyElementType.TABLE, BodyElementType.PARAGRAPH,
                    BodyElementType.PARAGRAPH, BodyElementType.PARAGRAPH);
        }
    }

    @Test
    void undoesHyphenationAndKeepsPageBreaks() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDFont font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int pageIndex = 0; pageIndex < 3; pageIndex++) {
                PDPage page = new PDPage(PDRectangle.LETTER);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    text(content, font, 12, 72, 700, "Trang " + (pageIndex + 1) + " noi dung kiem tra viec ngat dong co gach noi o cuoi dong nay de-");
                    text(content, font, 12, 72, 686, "mo mot tu dai va tiep tuc cau van tren dong thu hai cua doan van.");
                }
            }
            pdf = save(document);
        }
        DocxConversion result = PdfToDocx.convert(pdf);
        assertThat(result.pages()).isEqualTo(3);
        try (XWPFDocument document = open(result.docx())) {
            List<XWPFParagraph> paragraphs = nonEmpty(document);
            assertThat(paragraphs).hasSize(3);
            assertThat(norm(paragraphs.get(1).getText())).isEqualTo(
                    "Trang 2 noi dung kiem tra viec ngat dong co gach noi o cuoi dong nay demo mot tu dai va tiep tuc cau van tren dong thu hai cua doan van.");
            assertThat(breakBefore(paragraphs.get(0))).isFalse();
            assertThat(breakBefore(paragraphs.get(1))).isTrue();
            assertThat(breakBefore(paragraphs.get(2))).isTrue();
            assertThat(document.getDocument().getBody().getSectPr().getPgSz().getW().toString()).isEqualTo("12240");
        }
    }

    @Test
    void decodesPreUnicodeVietnameseFonts() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType1Font tcvn3 = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            tcvn3.getCOSObject().setName(org.apache.pdfbox.cos.COSName.BASE_FONT, "VnTime");
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                text(content, tcvn3, 14, 72, 760, "Céng hoµ x· héi chñ nghÜa ViÖt Nam");
            }
            pdf = save(document);
        }
        DocxConversion result = PdfToDocx.convert(pdf);
        try (XWPFDocument document = open(result.docx())) {
            XWPFParagraph paragraph = nonEmpty(document).get(0);
            assertThat(norm(paragraph.getText())).isEqualTo(norm("Cộng hoà xã hội chủ nghĩa Việt Nam"));
            assertThat(paragraph.getRuns()).extracting(XWPFRun::getFontFamily).containsOnly("Times New Roman");
        }
    }

    @Test
    void keepsScansAsPicturesAndCountsThem() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            BufferedImage scan = new BufferedImage(1240, 1754, BufferedImage.TYPE_INT_RGB);
            java.awt.Graphics2D g = scan.createGraphics();
            g.setColor(Color.WHITE);
            g.fillRect(0, 0, 1240, 1754);
            g.setColor(Color.BLACK);
            g.drawString("scanned", 200, 200);
            g.dispose();
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(JPEGFactory.createFromImage(document, scan, 0.8f), 0, 0, 595.28f, 841.89f);
            }
            pdf = save(document);
        }
        DocxConversion result = PdfToDocx.convert(pdf);
        assertThat(result.scannedPages()).isEqualTo(1);
        assertThat(result.images()).isEqualTo(1);
        try (XWPFDocument document = open(result.docx())) {
            assertThat(document.getAllPictures()).hasSize(1);
            assertThat(document.getAllPictures().get(0).getPictureType()).isEqualTo(org.apache.poi.xwpf.usermodel.Document.PICTURE_TYPE_JPEG);
        }
    }

    @Test
    void ocrTextLayerReplacesTheScan() throws Exception {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            BufferedImage scan = new BufferedImage(600, 850, BufferedImage.TYPE_INT_RGB);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(LosslessFactory.createFromImage(document, scan), 0, 0, 595.28f, 841.89f);
                content.beginText();
                content.setRenderingMode(org.apache.pdfbox.pdmodel.graphics.state.RenderingMode.NEITHER);
                content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                content.newLineAtOffset(72, 700);
                content.showText("Van ban nhan dang tu ban quet");
                content.endText();
            }
            pdf = save(document);
        }
        DocxConversion result = PdfToDocx.convert(pdf);
        assertThat(result.scannedPages()).isZero();
        assertThat(result.images()).isZero();
        try (XWPFDocument document = open(result.docx())) {
            assertThat(nonEmpty(document).get(0).getText()).isEqualTo("Van ban nhan dang tu ban quet");
        }
    }

    /** Office documents: Word → PDF (Fisca) → Word keeps the words, in order. */
    @Test
    void officeRoundTripKeepsTheWords() throws Exception {
        for (String name : List.of("docx/DOCX-BASE-001", "docx/DOCX-JUSTIFY-001", "docx/DOCX-TPL-001",
                "xlsx/XLSX-TPL-001", "pptx/PPTX-BASE-001")) {
            Path reference = CORPUS.resolve(name).resolve("reference.pdf");
            byte[] pdf = Files.readAllBytes(reference);
            DocxConversion result = PdfToDocx.convert(pdf);
            parts(result.docx());
            String expected;
            try (PDDocument document = Loader.loadPDF(pdf)) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setSortByPosition(true);
                expected = stripper.getText(document);
            }
            String actual;
            try (XWPFDocument document = open(result.docx())) {
                StringBuilder text = new StringBuilder();
                for (IBodyElement element : document.getBodyElements()) {
                    if (element instanceof XWPFParagraph p) {
                        text.append(p.getText()).append('\n');
                    } else if (element instanceof XWPFTable t) {
                        text.append(t.getText()).append('\n');
                    }
                }
                actual = text.toString();
            }
            assertThat(wordRecall(expected, actual)).as(name).isGreaterThan(0.97);
            assertThat(result.pages()).isEqualTo(pageCount(pdf));
        }
    }

    @Test
    void outputRendersBackToPdf() throws Exception {
        DocxConversion result = PdfToDocx.convert(reportPdf());
        byte[] again = FiscaPdfMaker.builder().backend(PdfBackendType.FISCA).systemFonts(false).downloadFonts(false)
                .build().render(RenderRequest.builder(InputDocument.of(result.docx(), "out.docx")).build()).output();
        try (PDDocument document = Loader.loadPDF(again)) {
            String text = new PDFTextStripper().getText(document);
            assertThat(norm(text)).contains("BAO CAO KIEM TRA CHU KY").contains("Nguyen Van A").contains("Khong hop le");
        }
    }

    // -- helpers ------------------------------------------------------------------------------------------------

    /** {@code <w:pageBreakBefore/>} with no value means on (ECMA-376 17.17.4); POI's isPageBreak reads it as off. */
    static boolean breakBefore(XWPFParagraph paragraph) {
        return paragraph.getCTP().getPPr() != null && paragraph.getCTP().getPPr().isSetPageBreakBefore();
    }

    static int pageCount(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return document.getNumberOfPages();
        }
    }

    /** Share of the words in {@code expected} (as a multiset) that also occur in {@code actual}. */
    static double wordRecall(String expected, String actual) {
        Map<String, Integer> have = new HashMap<>();
        for (String word : words(actual)) {
            have.merge(word, 1, Integer::sum);
        }
        int total = 0;
        int found = 0;
        for (String word : words(expected)) {
            total++;
            Integer count = have.get(word);
            if (count != null && count > 0) {
                found++;
                have.put(word, count - 1);
            }
        }
        return total == 0 ? 1 : (double) found / total;
    }

    static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        for (String word : Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT).split("[\\s\\u00A0]+")) {
            if (!word.isBlank()) {
                words.add(word);
            }
        }
        return words;
    }
}
